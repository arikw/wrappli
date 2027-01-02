package net.wzmn.wrappli.webmanifest

import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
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

    private fun server(tls: Boolean = false, serve: (Socket) -> Unit): Int {
        val here = InetAddress.getByName("127.0.0.1")
        val s = (if (tls) TestTls.context.serverSocketFactory.createServerSocket(0, 50, here) else ServerSocket(0, 50, here)).also { closing += it }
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

    private fun httpProxy(login: String? = null, status: Int = 200, tls: Boolean = false, dnsPort: Int = 0) = server(tls) { c ->
        val h = head(c.getInputStream()).ifEmpty { return@server }
        proxyHeads += h
        val given = h.firstOrNull { it.startsWith("Proxy-Authorization: Basic ") }?.substringAfterLast(' ')?.let { String(Base64.getDecoder().decode(it)) }
        val out = c.getOutputStream()
        if (given != login) { out.write("HTTP/1.1 407 No\r\nProxy-Authenticate: Basic realm=\"x\"\r\nContent-Length: 0\r\n\r\n".toByteArray()); return@server }
        val (method, target) = h.first().split(' ')
        if (method == "CONNECT") {
            asked += target
            if (status != 200) { out.write("HTTP/1.1 $status No\r\n\r\n".toByteArray()); return@server }
            Socket("127.0.0.1", if (target.startsWith("dns.test:")) dnsPort else site).use { s -> out.write("HTTP/1.1 200 Connection established\r\nVia: x\r\n\r\n".toByteArray()); join(c, s) }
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

    private fun relay(proxy: String, user: String = "", password: String = "", dns: String = "", mine: (Socket) -> Boolean = { true }) =
        Relay(proxy.ifEmpty { null }?.let { ProxyAddress.parse(it)!! }, user, password, dns.ifEmpty { null }?.let { DnsServer.parse(it)!! }, mine, TestTls.context.socketFactory).also { closing += it }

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

    /** What was asked, and over how many connections. */
    private val questions = CopyOnWriteArrayList<String>()
    private val dnsLinks = java.util.concurrent.atomic.AtomicInteger()

    /** Knows site.example (127.0.0.1, through another name), six.example (::1) and blocked.example (0.0.0.0). */
    private fun dnsAnswer(q: ByteArray): ByteArray {
        val labels = ArrayList<String>(); var at = 12
        while (q[at].toInt() != 0) { labels += String(q, at + 1, q[at].toInt()); at += q[at] + 1 }
        val type = q[at + 2].toInt()
        val name = labels.joinToString(".")
        questions += "$name ${if (type == 1) "A" else "AAAA"}"
        fun record(type: Int, data: ByteArray) = byteArrayOf(0xC0.toByte(), 12, 0, type.toByte(), 0, 1, 0, 0, 0, 60, 0, data.size.toByte()) + data
        val answers = when {
            name == "site.example" && type == 1 -> listOf(record(5, byteArrayOf(1, 'x'.code.toByte(), 0)), record(1, byteArrayOf(127, 0, 0, 1)))
            name == "six.example" && type == 28 -> listOf(record(28, ByteArray(16).also { it[15] = 1 }))
            name == "blocked.example" && type == 1 -> listOf(record(1, ByteArray(4)))
            else -> emptyList()
        }
        val code = if (name.endsWith(".example")) 0 else if (name == "broken.test") 2 else 3
        return byteArrayOf(q[0], q[1], 0x81.toByte(), (0x80 + code).toByte(), 0, 1, 0, answers.size.toByte(), 0, 0, 0, 0) + q.copyOfRange(12, at + 5) + answers.fold(ByteArray(0)) { a, b -> a + b }
    }

    private fun dnsOverTls() = server(tls = true) { c ->
        dnsLinks.incrementAndGet()
        val i = java.io.DataInputStream(c.getInputStream())
        while (true) {
            val a = dnsAnswer(ByteArray(i.readUnsignedShort()).also(i::readFully))
            c.getOutputStream().write(byteArrayOf(0, a.size.toByte()) + a)
        }
    }

    private fun dnsOverHttps(chunked: Boolean = false, status: Int = 200) = server(tls = true) { c ->
        dnsLinks.incrementAndGet()
        while (true) {
            val h = head(c.getInputStream()).ifEmpty { return@server }
            assertEquals("POST /dns-query HTTP/1.1", h.first())
            assertTrue(h.contains("Content-Type: application/dns-message"))
            val a = dnsAnswer(c.getInputStream().readNBytes(h.first { it.startsWith("Content-Length:") }.substringAfter(": ").toInt()))
            c.getOutputStream().write("HTTP/1.1 $status X\r\n".toByteArray() + if (!chunked) "content-length: ${a.size}\r\n\r\n".toByteArray() + a
                else "Transfer-Encoding: chunked\r\n\r\n5\r\n".toByteArray() + a.copyOf(5) + "\r\n${(a.size - 5).toString(16)}\r\n".toByteArray() + a.copyOfRange(5, a.size) + "\r\n0\r\n\r\n".toByteArray())
        }
    }

    @Test fun namesFromTheDnsServerAndNoProxy() {
        for (server in listOf("tls://127.0.0.1:${dnsOverTls()}", "https://127.0.0.1:${dnsOverHttps()}", "https://127.0.0.1:${dnsOverHttps(chunked = true)}")) {
            questions.clear(); dnsLinks.set(0)
            val r = relay("", dns = server)
            assertEquals("/in ", throughTunnel(r, "site.example:$site"))
            assertEquals("/a?b c", get(r, "http://site.example:$site/a?b", "c"))
            // Asked once, and kept.
            assertEquals(listOf("site.example A"), questions)
            connect(r, "nowhere.test:443")
            assertEquals(Relay.Problem.NO_NAME, r.problemOf("nowhere.test")?.problem)
            connect(r, "blocked.example:443")
            assertEquals(Relay.Problem.NO_NAME, r.problemOf("blocked.example")?.problem)
            // IPv6 for a site that has nothing else: found (here nothing listens there).
            connect(r, "six.example:1")
            assertEquals(Relay.Problem.SITE, r.problemOf("six.example")?.problem)
            assertEquals(listOf("site.example A", "nowhere.test A", "blocked.example A", "blocked.example AAAA", "six.example A", "six.example AAAA"), questions)
            assertEquals(1, dnsLinks.get())
        }
    }

    @Test fun whatTheDnsServerIsNotAsked() {
        val r = relay("", dns = "tls://127.0.0.1:${dnsOverTls()}")
        assertEquals("/in ", throughTunnel(r, "127.0.0.1:$site"))
        assertEquals("/in ", throughTunnel(r, "localhost:$site"))
        assertTrue(questions.isEmpty())
    }

    @Test fun aDnsServerThatDoesNotAnswerIsNoReasonToAskAnother() {
        val dead = ServerSocket(0).use { it.localPort }
        val notDns = server { c -> c.getOutputStream().write("SSH-2.0-x\r\n".toByteArray()) }
        for (server in listOf("tls://127.0.0.1:$dead", "https://127.0.0.1:${dnsOverHttps(status = 503)}", "tls://127.0.0.1:$notDns")) {
            val r = relay("", dns = server)
            assertTrue(connect(r, "site.example:$site").second.startsWith("HTTP/1.1 502"))
            assertEquals(server, Relay.Problem.DNS, r.problemOf("site.example")?.problem)
        }
        val r = relay("", dns = "tls://127.0.0.1:${dnsOverTls()}")
        connect(r, "broken.test:443")
        assertEquals(Relay.Problem.DNS, r.problemOf("broken.test")?.problem)
        assertTrue(siteHeads.isEmpty())
    }

    @Test fun aDnsServerWithAnothersCertificate() {
        // Its certificate is for dns.test and 127.0.0.1.
        val r = relay("http://127.0.0.1:${httpProxy(dnsPort = dnsOverTls())}", dns = "tls://dns.test:853")
        assertEquals("/in ", throughTunnel(r, "site.example:443"))
        val other = relay("", dns = "tls://127.0.0.2:${dnsOverTls()}")
        connect(other, "site.example:443")
        assertEquals(Relay.Problem.DNS, other.problemOf("site.example")?.problem)
    }

    @Test fun aProxyAndADnsServer() {
        for (tls in listOf(false, true)) {
            asked.clear(); proxyHeads.clear()
            val r = relay("${if (tls) "https" else "http"}://127.0.0.1:${httpProxy("me:secret", tls = tls, dnsPort = dnsOverTls())}", "me", "secret", dns = "dns.test")
            assertEquals("/in ", throughTunnel(r, "site.example:443"))
            assertEquals("/b ", get(r, "http://site.example/b"))
            assertEquals("/c ", get(r, "http://printer/c"))
            // The DNS server too through the proxy, which gets addresses in place of names, but for those of the home network.
            assertEquals(listOf("dns.test:853", "127.0.0.1:443", "127.0.0.1:80", "http://printer/c"), asked)
        }
        val wrong = relay("http://127.0.0.1:${httpProxy("me:secret", dnsPort = dnsOverTls())}", dns = "dns.test")
        connect(wrong, "site.example:443")
        assertEquals(Relay.Problem.PROXY_LOGIN, wrong.problemOf("site.example")?.problem)
    }

    /** Only when asked for (WRAPPLI_LIVE_DNS): the servers offered by name, as they are today. */
    @Test fun theServersOfferedAnswer() {
        org.junit.Assume.assumeTrue(System.getenv("WRAPPLI_LIVE_DNS") != null)
        val bad = DnsServer.KNOWN.mapNotNull { (name, address) ->
            val r = Relay(null, dns = DnsServer.parse(address)).also { closing += it }
            runCatching { connect(r, "example.com:443") }.fold({ (_, s) -> if (s.contains(" 200 ")) null else "$name: ${r.problemOf("example.com")}" }, { "$name: $it" })
        }
        assertTrue(bad.toString(), bad.isEmpty())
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

/** A certificate for dns.test, proxy.test and 127.0.0.1, made for these tests alone, and trusted only by them. */
private object TestTls {
    private const val STORE = "MIIEBgIBAzCCA7AGCSqGSIb3DQEHAaCCA6EEggOdMIIDmTCCASAGCSqGSIb3DQEHAaCCAREEggENMIIBCTCCAQUGCyqGSIb3DQEMCgECoIG9MIG6MGYGCSqGSIb3DQEFDTBZMDgGCSqGSIb3DQEFDDArBBT1N+EY" +
            "UUAGCb9PaVmIINiGh+0s4gICJxACASAwDAYIKoZIhvcNAgkFADAdBglghkgBZQMEASoEEKr236g6IEz1jUk5OWPsemEEUBiFpmr1xRwG1ilY/CMxrM2acNej9V/1PPi6r3mFNv1+VunSQAQ1JxhFIAzKT0ndyqeE" +
            "UUkZD/NzzAm+kiYUv0oFCgtSFXDI//7irodrZFcvMTYwEQYJKoZIhvcNAQkUMQQeAgB0MCEGCSqGSIb3DQEJFTEUBBJUaW1lIDE3OTg4NTg4ODk2NjYwggJxBgkqhkiG9w0BBwagggJiMIICXgIBADCCAlcGCSqG" +
            "SIb3DQEHATBmBgkqhkiG9w0BBQ0wWTA4BgkqhkiG9w0BBQwwKwQUoeQ/pvWczJ+e/qX+iXlMcIS6qcICAicQAgEgMAwGCCqGSIb3DQIJBQAwHQYJYIZIAWUDBAEqBBD38+Ux6NqtapXiO07UfbzTgIIB4K0CG8Az" +
            "xxfFnO3JiIgqiIaD44Wru9KUUTNLxGyol6ryyrqqikHHA+y5Obma7N8UXhTF3tEjhbEZQf2UfALVonX6SayHtW+v0HBf5OaGxU/OLBv/P9fmkMz9buiBXnHCLDuGBKbhb5ryzi2ch/HrJUVbX2SbOieNaqt9Ibgn" +
            "ehvSsdu2UnLlRH5KYgGeC0jJLZDN7kYPgSny7k6Vn4r85h0cibjGs7hSKLMJpQV4LyOgtpXxKNapfbdvzA6MI7eL0GbAg2MiqWrKWxuifhzL6FqCm89UeyFhyyafila5Q/kygnJvKbx/w+7cBYzephZjHPQEP78K" +
            "RHODyQN/V4VDLupFX39aXtKdRL++DsKc8sj15xBHvKH4xhmpFjk2jHCFmJAQD8nwiGWgLj32fCmYXwZJ6ilNmeP5atWMj6hLMri7F4bS7IqVRuo07ooIQFYTF8QElvBBNpi1AyWSM8kz4XhmPsn8/AKWcufg1sZ5" +
            "aSxlZa5ziXuK04ub6RdmwDSxztLrBOgwutiZRFsC0Sa5wgFHZSrOi/tU7QVTlJ8Vv2xqh9f3YpUgJxyboCJ0WQtAZtCpsAxNRcPSye4UIn0iTmHn/EoZKrP9EwbFzhZaIQbCIfaOxXEtcz4dC9XrhW24nDBNMDEw" +
            "DQYJYIZIAWUDBAIBBQAEIMp2z1Ca3fOM3N8gTbxH/AWQoEWeBg5QFYusckzSzrKoBBQZfzw7WMmXR3TnSlkFKCDGiIP8swICJxA="

    val context: SSLContext by lazy {
        val keys = KeyStore.getInstance("PKCS12").apply { load(Base64.getDecoder().decode(STORE).inputStream(), "testtest".toCharArray()) }
        val own = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keys, "testtest".toCharArray()) }
        val trusted = KeyStore.getInstance("PKCS12").apply { load(null, null); setCertificateEntry("t", keys.getCertificate("t")) }
        val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(trusted) }
        SSLContext.getInstance("TLS").apply { init(own.keyManagers, trust.trustManagers, null) }
    }
}
