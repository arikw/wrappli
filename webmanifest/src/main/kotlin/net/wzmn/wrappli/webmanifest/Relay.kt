package net.wzmn.wrappli.webmanifest

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import java.util.concurrent.ThreadPoolExecutor
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * The way out to the internet of an app with a proxy or a DNS server of its own: a small HTTP proxy inside the
 * app, which the app's pages and its own connections all go through. It looks the sites' names up at [dns] when one is
 * set, and passes the connections on to the user's [proxy], or without one opens them itself.
 *
 * Why not give the WebView the user's proxy itself: it takes no user name and password for one, says
 * only that "the tunnel failed" whatever went wrong, and the app's own connections (downloads, the
 * push service worker…) would need the same done again. And a WebView cannot be given a DNS server at all: but behind
 * a proxy it looks no name up, and leaves that to the proxy.
 *
 * It never goes around what is set: with a proxy that does not answer nothing connects, with a DNS server that
 * does not answer the phone's own is not asked, and [problemOf] says why.
 * Encrypted pages stay encrypted end to end; the relay only carries their bytes.
 *
 * Other apps on the phone must not use it (it may hold the proxy's password). It listens only inside the
 * phone, at an address picked at random out of the 16 million of `127.0.0.0/8` and a random port, which
 * Android shows to no other app since Android 10; before that, [mine] tells whose a connection is.
 */
class Relay(
    private val proxy: ProxyAddress?,
    private val user: String = "",
    private val password: String = "",
    private val dns: DnsServer? = null,
    private val mine: (Socket) -> Boolean = { true },
    private val tls: SSLSocketFactory = SSLSocketFactory.getDefault() as SSLSocketFactory,
) : Closeable {
    /** What went wrong on the way to a site, as far as the user can do something about it. */
    enum class Problem {
        /** The proxy does not answer, or is no proxy of the kind it was said to be. */
        PROXY,
        /** The proxy wants a user name and password, or refused the ones it got. */
        PROXY_LOGIN,
        /** The DNS server does not answer. */
        DNS,
        /** The DNS server knows no such name, or blocks it. */
        NO_NAME,
        /** The site does not answer; or the proxy does, but could not reach the site or does not let the app. */
        SITE,
    }

    class Failure(val problem: Problem, detail: String, cause: Throwable? = null) : IOException(detail, cause) {
        internal val at = System.nanoTime()
    }

    /** A connection: the input is buffered, and all reading goes through it. */
    private class Line(val socket: Socket) {
        val input: InputStream = BufferedInputStream(socket.getInputStream(), BUFFER)
        val output: OutputStream = socket.getOutputStream()
    }

    private val server: ServerSocket = listen()
    private val open: MutableSet<Socket> = ConcurrentHashMap.newKeySet()
    private val problems = ConcurrentHashMap<String, Failure>()
    @Volatile private var last: Failure? = null
    @Volatile private var closed = false

    /** Waiting threads cost no battery: each sleeps in a read until something comes. */
    private val pool = (Executors.newCachedThreadPool(ThreadFactory { r ->
        Thread(null, r, "wrappli-relay", STACK).apply { isDaemon = true }
    }) as ThreadPoolExecutor).apply { setKeepAliveTime(20, TimeUnit.SECONDS) }

    /** Where it listens, for the WebView and for [java.net.Proxy]. */
    val address: InetSocketAddress = server.localSocketAddress as InetSocketAddress

    private val names = dns?.let { DnsLookup(it, address, tls) }

    init {
        pool.execute {
            while (!closed) {
                val client = try { server.accept() } catch (_: IOException) { if (closed) break else continue }
                try { pool.execute { serve(client) } } catch (_: Throwable) { shut(client) }
            }
        }
    }

    /** Why the last connection to [host] failed; null when it did not. */
    fun problemOf(host: String): Failure? = problems[key(host)]

    /** The last failure of all, if it was just now. */
    fun latest(): Failure? = last?.takeIf { System.nanoTime() - it.at < 10_000_000_000L }

    private fun failed(host: String, f: Failure) {
        if (problems.size > 200) problems.clear()
        problems[key(host)] = f
        last = f
    }

    /** Ends every connection that goes through it, too: nothing stays on a proxy no longer wanted. */
    override fun close() {
        closed = true
        runCatching { server.close() }
        names?.close()
        open.toList().forEach(::shut)
        pool.shutdown()
    }

    private fun serve(client: Socket) {
        open += client
        try {
            if (closed || !mine(client)) return
            client.tcpNoDelay = true
            client.soTimeout = HEAD_WAIT
            val line = Line(client)
            val head = readHead(line.input) ?: return
            client.soTimeout = 0
            val (method, target) = head.first().split(' ').takeIf { it.size == 3 } ?: return
            if (method == "CONNECT") tunnel(line, target) else plain(line, method, target, head.drop(1))
        } catch (_: Throwable) {
            // The page left, or the way broke while in use: both ends see it closed. Whatever else it may be, one
            // connection fails; left to go on, Android would end the whole app.
        } finally {
            shut(client)
        }
    }

    /** https, wss, ws: a way to the site that carries whatever is sent. */
    private fun tunnel(client: Line, target: String) {
        val host = target.substringBeforeLast(':').removeSurrounding("[", "]")
        val port = target.substringAfterLast(':').toIntOrNull()?.takeIf { it in 1..65535 } ?: return
        val site = try { reach(host) { connect(host, port) } } catch (e: Failure) {
            // Only the engine reads it, and shows nothing of it: the screen in the app asks problemOf.
            client.output.write("HTTP/1.1 502 ${e.problem}\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            return
        }
        try {
            client.output.write("HTTP/1.1 200 OK\r\n\r\n".toByteArray())
            carry(client, site)
        } finally { shut(site.socket) }
    }

    /**
     * http: the request itself is for the relay, with the whole address in it. One request to a
     * connection: a second one could be for another site, and would reach this one.
     */
    private fun plain(client: Line, method: String, target: String, headers: List<String>) {
        // Not java.net.URI: it refuses what the engine leaves as it is, a | in a path or a _ in a host.
        val (authority, rest) = WHOLE.find(target)?.destructured ?: return
        val host = authority.replace(Regex(":\\d*$"), "").removeSurrounding("[", "]")
        val port = Regex(":(\\d+)$").find(authority)?.groupValues?.get(1)?.toInt() ?: 80
        // To an HTTP proxy the request goes as it came; any other way there is a tunnel to the site. Also when the
        // app looked the name up itself: in a whole request the proxy would read the name, and ask its own DNS.
        val whole = proxy != null && proxy.scheme != ProxyAddress.SOCKS5 && !looksUp(host)
        val kept = headers.filter { h -> h.substringBefore(':').trim().lowercase() !in HOP }
        // http://host?query has no slash of its own.
        val address = if (whole) target else if (rest.startsWith("/")) rest else "/$rest"
        // A failure closes the connection with no answer: an answer would be shown as the site's own page.
        val site = reach(host) { if (whole) dial(proxy!!).also { it.socket.soTimeout = 0 } else connect(host, port) }
        try {
            val request = buildList {
                add("$method $address HTTP/1.1"); addAll(kept); add("Connection: close")
                if (whole) login()?.let { add("Proxy-Authorization: $it") }
            }
            site.output.write(text(request))
            pool.execute { pour(client, site) }
            var answer = readHead(site.input) ?: return
            while (answer.first().split(' ').getOrNull(1).let { it != null && it.startsWith("1") && it != "101" }) {
                client.output.write(text(answer))
                answer = readHead(site.input) ?: return
            }
            if (whole && answer.first().split(' ').getOrNull(1) == "407") {
                // Not for the page: it would ask the user for the site's password.
                failed(host, refused())
                return
            }
            client.output.write(text(answer.filterIndexed { i, h -> i == 0 || h.substringBefore(':').trim().lowercase() !in HOP } + "Connection: close"))
            pour(site, client)
        } finally { shut(site.socket) }
    }

    private fun reach(host: String, way: () -> Line): Line = try {
        way().also { problems.remove(key(host)) }
    } catch (e: Failure) {
        failed(host, e)
        throw e
    }

    // ---- To a site, or to the proxy and through it to a site ----

    /** Names of the home network are for the phone (or the proxy), and the DNS server cannot be asked where it is itself. */
    private fun looksUp(host: String) = dns != null && host != dns.host && literal(host) == null && !DnsLookup.isHomeName(host)

    /** The address of [host] from the app's own DNS server; null when it is not for that one to say. */
    private fun lookUp(host: String): List<InetAddress>? {
        if (!looksUp(host)) return null
        val found = try { names!!.addresses(host) } catch (e: IOException) {
            // On the way to the server it may have been the proxy that failed.
            throw problemOf(dns!!.host)?.takeIf { it.problem == Problem.PROXY || it.problem == Problem.PROXY_LOGIN } ?: Failure(Problem.DNS, if (e.message.orEmpty().startsWith("$dns")) e.message!! else "$dns: ${why(e)}", e)
        }
        return found.ifEmpty { throw Failure(Problem.NO_NAME, "$dns: $host") }
    }

    private fun connect(host: String, port: Int): Line {
        val found = lookUp(host)
        if (proxy != null) return through(proxy, found?.first()?.hostAddress ?: host, port)
        val socket = Socket()
        open += socket
        try {
            val line = Line(firstOf((found ?: InetAddress.getAllByName(host).toList()).take(4), port, socket))
            line.socket.soTimeout = 0
            return line
        } catch (e: java.net.UnknownHostException) {
            shut(socket)
            throw Failure(Problem.NO_NAME, "$host: ${why(e)}", e)
        } catch (e: IOException) {
            shut(socket)
            throw Failure(Problem.SITE, "$host: ${why(e)}", e)
        }
    }

    private fun dial(proxy: ProxyAddress): Line {
        val socket = Socket()
        open += socket
        try {
            val all = InetAddress.getAllByName(proxy.host)
            // IPv4 first, and one try for each kind: a proxy has one address, hardly ever more.
            val tries = listOfNotNull(all.firstOrNull { it is Inet4Address }, all.firstOrNull { it !is Inet4Address })
            return secured(firstOf(tries, proxy.port, socket), proxy.host, proxy.port, proxy.scheme == ProxyAddress.HTTPS)
        } catch (e: IOException) {
            shut(socket)
            throw Failure(Problem.PROXY, "$proxy: ${why(e)}", e)
        }
    }

    private fun firstOf(addresses: List<InetAddress>, port: Int, first: Socket): Socket {
        var last: IOException? = null
        for ((i, a) in addresses.withIndex()) {
            val s = if (i == 0) first else Socket().also { open += it }
            try {
                if (closed) throw IOException("closed")
                s.connect(InetSocketAddress(a, port), CONNECT_WAIT)
                s.tcpNoDelay = true
                s.soTimeout = ANSWER_WAIT
                return s
            } catch (e: IOException) { last = e; shut(s) }
        }
        throw last ?: IOException("no address")
    }

    /** With TLS over it when [wanted], its certificate checked for [host]. */
    private fun secured(socket: Socket, host: String, port: Int, wanted: Boolean): Line {
        if (!wanted) return Line(socket)
        val s = tls.createSocket(socket, host, port, true) as SSLSocket
        s.sslParameters = s.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
        s.startHandshake()
        open += s
        return Line(s)
    }

    private fun through(proxy: ProxyAddress, host: String, port: Int): Line {
        val line = dial(proxy)
        try {
            if (proxy.scheme == ProxyAddress.SOCKS5) socks(line, host, port) else viaHttp(line, host, port)
            line.socket.soTimeout = 0
            return line
        } catch (e: Failure) { shut(line.socket); throw e } catch (e: IOException) {
            shut(line.socket)
            throw Failure(Problem.PROXY, "$proxy: ${why(e)}", e)
        }
    }

    private fun login() = if (user.isEmpty() && password.isEmpty()) null else "Basic " + Base64.getEncoder().encodeToString("$user:$password".toByteArray())

    private fun refused() = Failure(Problem.PROXY_LOGIN, "$proxy: user name and password")

    private fun viaHttp(line: Line, host: String, port: Int) {
        val to = "${if (':' in host) "[$host]" else host}:$port"
        line.output.write(text(listOfNotNull("CONNECT $to HTTP/1.1", "Host: $to", login()?.let { "Proxy-Authorization: $it" })))
        val answer = readHead(line.input)?.first() ?: throw IOException("no answer")
        if (!answer.startsWith("HTTP/")) throw IOException("not an HTTP proxy")
        val status = answer.split(' ').getOrNull(1)?.toIntOrNull() ?: throw IOException("not an HTTP proxy")
        if (status == 407) throw refused()
        if (status !in 200..299) throw Failure(Problem.SITE, "$proxy: $host: $status")
    }

    /** RFC 1928, and RFC 1929 for the login. The site's name goes to the proxy, which looks it up, unless the app did. */
    private fun socks(line: Line, host: String, port: Int) {
        val withLogin = user.isNotEmpty() || password.isNotEmpty()
        line.output.write(if (withLogin) byteArrayOf(5, 2, 0, 2) else byteArrayOf(5, 1, 0))
        fun next() = line.input.read().also { if (it < 0) throw IOException("no answer") }
        fun five() { if (next() != 5) throw IOException("not a SOCKS5 proxy") }
        five()
        when (next()) {
            0 -> {}
            2 -> {
                val u = user.toByteArray(); val p = password.toByteArray()
                if (!withLogin || u.size > 255 || p.size > 255) throw refused()
                line.output.write(byteArrayOf(1, u.size.toByte()) + u + p.size.toByte() + p)
                next()
                if (next() != 0) throw refused()
            }
            else -> throw refused()
        }
        val literal = literal(host)
        val target = when {
            literal == null -> host.toByteArray().let { n -> if (n.size > 255) throw Failure(Problem.SITE, host); byteArrayOf(3, n.size.toByte()) + n }
            literal is Inet4Address -> byteArrayOf(1) + literal.address
            else -> byteArrayOf(4) + literal.address
        }
        line.output.write(byteArrayOf(5, 1, 0) + target + byteArrayOf((port shr 8).toByte(), port.toByte()))
        five()
        val answer = next()
        next()
        // The address it connected from: of no use here, but it stands before the site's own bytes.
        val rest = when (next()) { 1 -> 4; 3 -> next(); 4 -> 16; else -> throw IOException("not a SOCKS5 proxy") } + 2
        repeat(rest) { next() }
        if (answer != 0) throw Failure(Problem.SITE, "$proxy: $host: SOCKS $answer")
    }

    // ---- Carrying ----

    /** Both ways, until both are done: one side may finish sending and still wait for the answer. */
    private fun carry(a: Line, b: Line) {
        val back = pool.submit { pour(b, a) }
        pour(a, b)
        runCatching { back.get() }
    }

    private fun pour(from: Line, to: Line) {
        val buffer = ByteArray(BUFFER)
        try {
            while (true) {
                val n = from.input.read(buffer)
                if (n < 0) break
                to.output.write(buffer, 0, n)
            }
            to.socket.shutdownOutput()
        } catch (_: Exception) {
            // Broken, or a TLS connection, which older Androids cannot close one way only: the other way ends with it.
            shut(from.socket); shut(to.socket)
        }
    }

    private fun shut(s: Socket) { open -= s; runCatching { s.close() } }

    companion object {
        private const val BUFFER = 16 * 1024
        /** Asked for, not promised; the default is a megabyte, and a page may open dozens. */
        private const val STACK = 256L * 1024
        private const val MAX_HEAD = 256 * 1024
        private const val CONNECT_WAIT = 15_000
        private const val ANSWER_WAIT = 40_000
        private const val HEAD_WAIT = 60_000

        private val WHOLE = Regex("^http://([^/?#]+)(.*)$", RegexOption.IGNORE_CASE)

        /** Headers that are about one connection, not the request. */
        private val HOP = setOf("connection", "keep-alive", "proxy-connection", "proxy-authorization", "proxy-authenticate")

        private fun key(host: String) = host.lowercase().removeSurrounding("[", "]").trimEnd('.')

        private fun listen(): ServerSocket {
            val random = SecureRandom()
            var last: IOException? = null
            repeat(5) {
                val a = ByteArray(4).also(random::nextBytes)
                a[0] = 127
                // Neither the network's own address, nor the one everything else listens at.
                if (a[1].toInt() == 0 || a[3].toInt() == 0 || a[3].toInt() == -1) a[1] = 77.also { a[3] = 7 }.toByte()
                try { return ServerSocket(0, 128, InetAddress.getByAddress(a)) } catch (e: IOException) { last = e }
            }
            throw last!!
        }

        /** [host] when it is an address already, without asking anyone. */
        internal fun literal(host: String): InetAddress? =
            if (':' in host || Regex("\\d{1,3}(\\.\\d{1,3}){3}").matches(host)) runCatching { InetAddress.getByName(host) }.getOrNull() else null

        private fun why(e: IOException): String = when (e) {
            is SocketTimeoutException -> "timed out"
            is java.net.UnknownHostException -> "address not found"
            else -> e.message ?: e.javaClass.simpleName
        }

        private fun text(lines: List<String>) = (lines.joinToString("\r\n") + "\r\n\r\n").toByteArray(Charsets.ISO_8859_1)

        /** The lines up to the empty one, and not a byte more; null when the other side left first. */
        private fun readHead(input: InputStream): List<String>? {
            val lines = ArrayList<String>()
            val line = StringBuilder()
            var size = 0
            while (true) {
                val b = input.read()
                if (b < 0) return null
                if (++size > MAX_HEAD) throw IOException("too long")
                if (b == '\n'.code) {
                    val s = line.toString().removeSuffix("\r")
                    line.setLength(0)
                    if (s.isNotEmpty()) lines += s else if (lines.isNotEmpty()) return lines
                } else line.append(b.toChar())
            }
        }
    }
}
