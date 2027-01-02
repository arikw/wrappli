package net.wzmn.wrappli.webmanifest

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Looks names up at a [DnsServer]: DNS over HTTPS (RFC 8484, over HTTP/1.1) or over TLS (RFC 7858).
 *
 * It reaches the server through [via], the app's own [Relay], and so through the app's proxy when it has one.
 */
internal class DnsLookup(private val server: DnsServer, private val via: InetSocketAddress, private val tls: SSLSocketFactory) : Closeable {
    private class Link(val socket: Socket) {
        val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
        val output = socket.getOutputStream()!!
        var usedAt = System.nanoTime()
    }

    private class Found(val addresses: List<InetAddress>, val until: Long)
    private class Reply(val code: Int, val addresses: List<InetAddress>, val ttl: Long)

    private val random = SecureRandom()
    /** Open connections nobody uses now, the latest last: a new one takes three trips to the server before the first question. */
    private val idle = ArrayDeque<Link>()
    private val known = ConcurrentHashMap<String, Found>()
    private val asking = ConcurrentHashMap<String, Any>()
    @Volatile private var closed = false

    /** The addresses of [host]; empty when it has none, or the server blocks it. @throws IOException when the server does not answer. */
    fun addresses(host: String): List<InetAddress> {
        val name = host.trimEnd('.').lowercase()
        fun fresh() = known[name]?.takeIf { it.until > System.nanoTime() }?.addresses
        fresh()?.let { return it }
        // A page opens many connections at once: one question for all of them.
        synchronized(asking.computeIfAbsent(name) { Any() }) {
            fresh()?.let { return it }
            var r = ask(name, A)
            // Only for sites that have no IPv4 address: every network Android knows can reach the others.
            if (r.addresses.isEmpty() && r.code == 0) r = ask(name, AAAA)
            if (r.code != 0 && r.code != NO_SUCH_NAME) throw IOException("$server: DNS ${r.code}")
            if (known.size > 500) { known.clear(); asking.clear() }
            if (r.addresses.isNotEmpty()) known[name] = Found(r.addresses, System.nanoTime() + r.ttl.coerceIn(30, 3600) * 1_000_000_000L)
            return r.addresses
        }
    }

    override fun close() {
        closed = true
        synchronized(idle) { idle.toList().also { idle.clear() } }.forEach { runCatching { it.socket.close() } }
    }

    private fun ask(name: String, type: Int): Reply {
        // Over HTTPS always 0, as the standard asks; the connection itself pairs question and answer.
        val id = if (server.path != null) 0 else random.nextInt(0x10000)
        val q = question(id, name, type)
        val used = synchronized(idle) {
            while (idle.isNotEmpty() && System.nanoTime() - idle.first().usedAt > IDLE_NS) runCatching { idle.removeFirst().socket.close() }
            idle.removeLastOrNull()
        }
        // The server may have left meanwhile, which shows only now: once more, on a new connection.
        if (used != null) try { return read(exchange(used, q), id) } catch (_: IOException) { runCatching { used.socket.close() } }
        val link = connect()
        return try { read(exchange(link, q), id) } catch (e: IOException) { runCatching { link.socket.close() }; throw e }
    }

    private fun connect(): Link {
        val to = "${if (':' in server.host) "[${server.host}]" else server.host}:${server.port}"
        val plain = Socket()
        try {
            plain.soTimeout = CONNECT_WAIT
            plain.connect(via, CONNECT_WAIT)
            plain.tcpNoDelay = true
            plain.getOutputStream().write("CONNECT $to HTTP/1.1\r\n\r\n".toByteArray())
            // Byte by byte: what follows the empty line is the server's, for TLS to read.
            val head = StringBuilder()
            while (!head.endsWith("\r\n\r\n")) head.append(plain.getInputStream().read().also { if (it < 0) throw EOFException() }.toChar())
            if (!head.startsWith("HTTP/1.1 200")) throw IOException("not reached")
            val s = tls.createSocket(plain, server.host, server.port, true) as SSLSocket
            s.sslParameters = s.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
            s.startHandshake()
            s.soTimeout = ANSWER_WAIT
            return Link(s)
        } catch (e: IOException) { runCatching { plain.close() }; throw e }
    }

    private fun exchange(link: Link, question: ByteArray): ByteArray {
        val answer: ByteArray
        var stays = true
        if (server.path == null) {
            link.output.write(byteArrayOf((question.size shr 8).toByte(), question.size.toByte()) + question)
            answer = ByteArray(link.input.readUnsignedShort()).also(link.input::readFully)
        } else {
            val host = (if (':' in server.host) "[${server.host}]" else server.host) + if (server.port == 443) "" else ":${server.port}"
            val head = "POST ${server.path} HTTP/1.1\r\nHost: $host\r\nAccept: $TYPE\r\nContent-Type: $TYPE\r\nContent-Length: ${question.size}\r\n\r\n"
            link.output.write(head.toByteArray() + question)
            val status = line(link).split(' ').getOrNull(1)
            var length = -1
            var chunked = false
            while (true) {
                val h = line(link).ifEmpty { null } ?: break
                val value = h.substringAfter(':').trim().lowercase()
                when (h.substringBefore(':').lowercase()) {
                    "content-length" -> length = value.toIntOrNull() ?: -1
                    "transfer-encoding" -> chunked = value.endsWith("chunked")
                    "connection" -> if (value == "close") stays = false
                }
            }
            if (status != "200") throw IOException("$server: HTTP $status")
            answer = if (chunked) chunks(link) else {
                if (length !in 0..MAX) throw IOException("$server: length $length")
                ByteArray(length).also(link.input::readFully)
            }
        }
        link.usedAt = System.nanoTime()
        synchronized(idle) { if (stays && !closed && idle.size < 4) idle.addLast(link) else runCatching { link.socket.close() } }
        return answer
    }

    private fun chunks(link: Link): ByteArray {
        val out = ByteArrayOutputStream()
        while (true) {
            val n = line(link).substringBefore(';').trim().toIntOrNull(16)?.takeIf { it >= 0 && out.size() + it <= MAX } ?: throw IOException("$server: chunk")
            if (n == 0) break
            out.write(ByteArray(n).also(link.input::readFully))
            line(link)
        }
        while (line(link).isNotEmpty()) Unit
        return out.toByteArray()
    }

    private fun line(link: Link): String {
        val s = StringBuilder()
        while (true) {
            val b = link.input.read()
            if (b < 0) throw EOFException()
            if (b == '\n'.code) return s.toString().removeSuffix("\r")
            if (s.length > 8192) throw IOException("too long")
            s.append(b.toChar())
        }
    }

    companion object {
        private const val A = 1
        private const val AAAA = 28
        private const val NO_SUCH_NAME = 3
        private const val TYPE = "application/dns-message"
        private const val MAX = 65535
        private const val CONNECT_WAIT = 12_000
        private const val ANSWER_WAIT = 8_000
        private const val IDLE_NS = 20_000_000_000L

        private val HOME = setOf("local", "lan", "home", "internal", "intranet", "localdomain", "private", "corp", "localhost")

        /** A name that only the phone's own network knows: a public server would say that there is none. */
        fun isHomeName(host: String): Boolean = host.trimEnd('.').lowercase().let { '.' !in it || it.substringAfterLast('.') in HOME || it.endsWith(".home.arpa") }

        internal fun question(id: Int, name: String, type: Int): ByteArray {
            val out = ByteArrayOutputStream()
            fun two(v: Int) { out.write(v shr 8); out.write(v) }
            two(id); two(0x0100); two(1); two(0); two(0); two(0)
            for (label in name.split('.')) {
                val b = label.toByteArray()
                if (b.size !in 1..63) throw IOException("not a name: $name")
                out.write(b.size); out.write(b)
            }
            out.write(0); two(type); two(1)
            return out.toByteArray()
        }

        private fun read(b: ByteArray, id: Int): Reply {
            var at = 0
            fun one() = if (at < b.size) b[at++].toInt() and 255 else throw IOException("DNS answer cut short")
            fun two() = one() * 256 + one()
            // A name: labels, or a pointer to one that stands elsewhere, which ends it.
            fun skipName() { while (true) { val n = one(); if (n == 0) return; if (n >= 0xC0) { one(); return }; at += n } }
            if (two() != id) throw IOException("DNS answer to another question")
            val flags = two()
            if (flags and 0x8000 == 0) throw IOException("not a DNS answer")
            val questions = two(); val answers = two(); two(); two()
            repeat(questions) { skipName(); two(); two() }
            val found = ArrayList<InetAddress>()
            var ttl = 3600L
            repeat(answers) {
                skipName()
                val type = two(); two()
                val t = two() * 65536L + two()
                val size = two()
                if (at + size > b.size) throw IOException("DNS answer cut short")
                // Other kinds stand between: a name that is another name's, and then that one's addresses.
                if ((type == A && size == 4) || (type == AAAA && size == 16)) {
                    val a = InetAddress.getByAddress(b.copyOfRange(at, at + size))
                    // 0.0.0.0: how a server that blocks a name says so.
                    if (!a.isAnyLocalAddress) { found += a; ttl = minOf(ttl, t) }
                }
                at += size
            }
            return Reply(flags and 15, found, ttl)
        }
    }
}
