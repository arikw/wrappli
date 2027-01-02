package net.wzmn.wrappli.webmanifest

import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The relay against a proxy of each kind, all inside this computer. The "sites" are names only the proxy knows. */
class RelayTest {
    private val closing = ArrayList<AutoCloseable>()

    @After fun end() = closing.forEach { runCatching { it.close() } }

    private fun server(serve: (Socket) -> Unit): Int {
        val s = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1")).also { closing += it }
        thread(isDaemon = true) {
            while (!s.isClosed) { val c = try { s.accept() } catch (_: IOException) { break }; thread(isDaemon = true) { c.use { runCatching { serve(it) } } } }
        }
        return s.localPort
    }

    private fun head(input: InputStream): List<String> {
        val out = StringBuilder()
        while (!out.endsWith("\r\n\r\n")) { val b = input.read(); if (b < 0) return emptyList(); out.append(b.toChar()) }
        return out.toString().removeSuffix("\r\n\r\n").split("\r\n")
    }

    private val siteHeads = CopyOnWriteArrayList<List<String>>()

    /** Answers any request with its path and body, and says it would keep the connection. */
    private val site = server { c ->
        while (true) {
            val h = head(c.getInputStream()).ifEmpty { return@server }
            siteHeads += h
            val n = h.firstOrNull { it.startsWith("Content-Length:", true) }?.substringAfter(':')?.trim()?.toInt() ?: 0
            val body = String(c.getInputStream().readNBytes(n))
            val answer = "${h.first().split(' ')[1]} $body"
            c.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: ${answer.length}\r\nConnection: keep-alive\r\nX-Kept: yes\r\n\r\n$answer".toByteArray())
        }
    }

    private val proxyHeads = CopyOnWriteArrayList<List<String>>()
    private val asked = CopyOnWriteArrayList<String>()

    private fun join(a: Socket, b: Socket) {
        val t = thread(isDaemon = true) { runCatching { b.getInputStream().copyTo(a.getOutputStream()); a.shutdownOutput() } }
        runCatching { a.getInputStream().copyTo(b.getOutputStream()); b.shutdownOutput() }
        t.join()
    }

    private fun httpProxy(login: String? = null, status: Int = 200) = server { c ->
        val h = head(c.getInputStream()).ifEmpty { return@server }
        proxyHeads += h
        val given = h.firstOrNull { it.startsWith("Proxy-Authorization: Basic ") }?.substringAfterLast(' ')?.let { String(Base64.getDecoder().decode(it)) }
        val out = c.getOutputStream()
        if (given != login) { out.write("HTTP/1.1 407 No\r\nProxy-Authenticate: Basic realm=\"x\"\r\nContent-Length: 0\r\n\r\n".toByteArray()); return@server }
        val (method, target) = h.first().split(' ')
        if (method == "CONNECT") {
            asked += target
            if (status != 200) { out.write("HTTP/1.1 $status No\r\n\r\n".toByteArray()); return@server }
            Socket("127.0.0.1", site).use { s -> out.write("HTTP/1.1 200 Connection established\r\nVia: x\r\n\r\n".toByteArray()); join(c, s) }
        } else {
            asked += target
            Socket("127.0.0.1", site).use { s ->
                s.getOutputStream().write(((listOf("$method ${URL(target).file} HTTP/1.1") + h.drop(1).filter { !it.startsWith("Proxy-") }).joinToString("\r\n") + "\r\n\r\n").toByteArray())
                join(c, s)
            }
        }
    }

    private fun socksProxy(login: String? = null, answer: Int = 0) = server { c ->
        val i = c.getInputStream(); val o = c.getOutputStream()
        i.read()
        val ways = i.readNBytes(i.read())
        val want = if (login == null) 0 else 2
        if (ways.none { it.toInt() == want }) { o.write(byteArrayOf(5, -1)); return@server }
        o.write(byteArrayOf(5, want.toByte()))
        if (login != null) {
            i.read()
            val u = String(i.readNBytes(i.read())); val p = String(i.readNBytes(i.read()))
            o.write(byteArrayOf(1, if ("$u:$p" == login) 0 else 1))
            if ("$u:$p" != login) return@server
        }
        i.readNBytes(3)
        val host = when (i.read()) { 1 -> InetAddress.getByAddress(i.readNBytes(4)).hostAddress; 3 -> String(i.readNBytes(i.read())); else -> "[" + InetAddress.getByAddress(i.readNBytes(16)).hostAddress + "]" }
        asked += "$host:${i.read() * 256 + i.read()}"
        o.write(byteArrayOf(5, answer.toByte(), 0, 1, 0, 0, 0, 0, 0, 0))
        if (answer == 0) Socket("127.0.0.1", site).use { join(c, it) }
    }

    private fun relay(proxy: String, user: String = "", password: String = "", mine: (Socket) -> Boolean = { true }) =
        Relay(ProxyAddress.parse(proxy)!!, user, password, mine).also { closing += it }

    private fun get(r: Relay, url: String, body: String? = null): String {
        val c = URL(url).openConnection(Proxy(Proxy.Type.HTTP, r.address)) as HttpURLConnection
        c.connectTimeout = 5000; c.readTimeout = 5000
        if (body != null) { c.doOutput = true; c.outputStream.use { it.write(body.toByteArray()) } }
        return c.inputStream.use { String(it.readBytes()) }
    }

    /** As the engine opens an encrypted page or a WebSocket; what follows is the site's. */
    private fun connect(r: Relay, target: String): Pair<Socket, String> {
        val s = Socket(r.address.address, r.address.port).also { closing += it }
        s.soTimeout = 5000
        s.getOutputStream().write("CONNECT $target HTTP/1.1\r\nHost: $target\r\nProxy-Connection: keep-alive\r\n\r\n".toByteArray())
        return s to head(s.getInputStream()).first()
    }

    private fun throughTunnel(r: Relay, target: String): String {
        val (s, status) = connect(r, target)
        assertEquals("HTTP/1.1 200 OK", status)
        s.getOutputStream().write("GET /in HTTP/1.1\r\n\r\n".toByteArray())
        s.shutdownOutput()
        return String(s.getInputStream().readBytes()).substringAfter("\r\n\r\n")
    }

    @Test fun aTunnelThroughAnHttpProxy() {
        val r = relay("http://127.0.0.1:${httpProxy()}")
        assertEquals("/in ", throughTunnel(r, "site.invalid:443"))
        // The name goes to the proxy: nothing on this side looks it up.
        assertEquals(listOf("site.invalid:443"), asked)
        assertNull(r.problemOf("site.invalid"))
    }

    @Test fun aPlainPageThroughAnHttpProxy() {
        val r = relay("http://127.0.0.1:${httpProxy("me:secret")}", "me", "secret")
        assertEquals("/a?b=c d=e", get(r, "http://site.invalid/a?b=c", "d=e"))
        assertEquals(listOf("http://site.invalid/a?b=c"), asked)
        // The login is for the proxy alone.
        assertTrue(siteHeads.single().none { it.contains("Proxy", true) })
        assertTrue(siteHeads.single().contains("Connection: close"))
    }

    @Test fun oneRequestToAConnection() {
        val r = relay("http://127.0.0.1:${httpProxy()}")
        Socket(r.address.address, r.address.port).use { s ->
            s.soTimeout = 5000
            s.getOutputStream().write("GET http://site.invalid/ HTTP/1.1\r\nHost: site.invalid\r\nProxy-Connection: keep-alive\r\n\r\n".toByteArray())
            val h = head(s.getInputStream())
            assertTrue(h.contains("X-Kept: yes"))
            assertTrue(h.contains("Connection: close"))
            assertFalse(h.contains("Connection: keep-alive"))
        }
    }

    @Test fun throughASocksProxy() {
        val r = relay("socks5://127.0.0.1:${socksProxy("me:secret")}", "me", "secret")
        assertEquals("/in ", throughTunnel(r, "site.invalid:443"))
        assertEquals("/a?b d", get(r, "http://site.invalid:81/a?b", "d"))
        assertEquals("/?q ", get(r, "http://site.invalid?q"))
        assertEquals("/a|b[c] ", get(r, "http://my_site.invalid/a|b[c]"))
        assertEquals("/v ", get(r, "http://[2001:db8::1]:81/v"))
        assertEquals("/in ", throughTunnel(r, "192.0.2.1:443"))
        assertEquals("/in ", throughTunnel(r, "[2001:db8::1]:443"))
        assertEquals(listOf("site.invalid:443", "site.invalid:81", "site.invalid:80", "my_site.invalid:80", "[2001:db8:0:0:0:0:0:1]:81", "192.0.2.1:443", "[2001:db8:0:0:0:0:0:1]:443"), asked)
    }

    @Test fun aWrongLogin() {
        for ((kind, port) in listOf("http" to httpProxy("me:secret"), "socks5" to socksProxy("me:secret"))) for (password in listOf("", "wrong")) {
            val r = relay("$kind://127.0.0.1:$port", if (password.isEmpty()) "" else "me", password)
            assertTrue(connect(r, "site.invalid:443").second.startsWith("HTTP/1.1 502"))
            assertEquals(Relay.Problem.PROXY_LOGIN, r.problemOf("site.invalid")?.problem)
            // Not handed to the page as a question for a login.
            val plain = runCatching { get(r, "http://other.invalid/") }
            assertTrue(plain.exceptionOrNull() is IOException)
            assertEquals(Relay.Problem.PROXY_LOGIN, r.problemOf("other.invalid")?.problem)
        }
    }

    @Test fun aProxyThatIsNotThereIsNoReasonToGoWithoutIt() {
        // A site that would answer if it were reached directly.
        val r = relay("http://127.0.0.1:${ServerSocket(0).use { it.localPort }}")
        assertTrue(connect(r, "127.0.0.1:$site").second.startsWith("HTTP/1.1 502"))
        assertTrue(runCatching { get(r, "http://127.0.0.1:$site/") }.isFailure)
        assertTrue(siteHeads.isEmpty())
        assertEquals(Relay.Problem.PROXY, r.problemOf("127.0.0.1")?.problem)
    }

    @Test fun somethingElseInPlaceOfTheProxy() {
        val talks = server { c -> c.getOutputStream().write("SSH-2.0-x\r\n\r\n".toByteArray()); c.getInputStream().read() }
        for (kind in listOf("http", "socks5")) {
            val r = relay("$kind://127.0.0.1:$talks")
            assertTrue(connect(r, "site.invalid:443").second.startsWith("HTTP/1.1 502"))
            assertEquals(Relay.Problem.PROXY, r.problemOf("SITE.invalid")?.problem)
        }
    }

    @Test fun aSiteTheProxyCannotReach() {
        for (r in listOf(relay("http://127.0.0.1:${httpProxy(status = 503)}"), relay("socks5://127.0.0.1:${socksProxy(answer = 4)}"))) {
            connect(r, "site.invalid:443")
            assertEquals(Relay.Problem.SITE, r.problemOf("site.invalid")?.problem)
        }
    }

    @Test fun onlyTheAppItselfMayUseIt() {
        val r = relay("http://127.0.0.1:${httpProxy()}", mine = { false })
        assertTrue(runCatching { get(r, "http://site.invalid/") }.isFailure)
        assertTrue(proxyHeads.isEmpty())
        // Each at an address of its own, never the one everything listens at.
        val other = relay("http://127.0.0.1:1")
        assertNotEquals(r.address, other.address)
        assertTrue(r.address.address.isLoopbackAddress)
        assertNotEquals("127.0.0.1", r.address.address.hostAddress)
    }

    @Test fun closingItEndsWhatGoesThroughIt() {
        val r = relay("http://127.0.0.1:${httpProxy()}")
        val (s, _) = connect(r, "site.invalid:443")
        r.close()
        assertTrue(runCatching { s.getInputStream().read() }.getOrDefault(-1) < 0)
        assertTrue(runCatching { connect(r, "site.invalid:443") }.isFailure)
    }
}
