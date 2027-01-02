package net.wzmn.wrappli.webmanifest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProxyAddressTest {
    private fun read(s: String) = ProxyAddress.parse(s)?.toString()

    @Test fun theWaysToWriteOne() {
        assertEquals("http://192.168.1.5:8080", read("192.168.1.5:8080"))
        assertEquals("http://proxy.example.com:80", read(" HTTP://Proxy.Example.com/ "))
        assertEquals("https://proxy.example.com:443", read("https://proxy.example.com"))
        assertEquals("socks5://proxy.example.com:1080", read("socks5://proxy.example.com"))
        assertEquals("socks5://10.0.0.1:9050", read("socks5h://10.0.0.1:9050"))
        assertEquals("http://[2001:db8::1]:3128", read("http://[2001:DB8::1]:3128"))
        assertEquals("http://localhost:8118", read("localhost:8118"))
        assertEquals("http://xn--bcher-kva.example:80", read("bücher.example"))
    }

    @Test fun whatIsNone() {
        for (s in listOf("", " ", "ftp://a.example:21", "socks4://a.example:1", "a.example:0", "a.example:70000", "a b.example:80", "http://a.example:80/path", "http://:80", "[1]:80", "a.example:80:90", "-a.example", "a..example")) assertNull(s, ProxyAddress.parse(s))
    }

    @Test fun aLoginWrittenInItIsKeptApart() {
        val t = ProxyAddress.typed("socks5://me:p%40ss@proxy.example.com:1080")!!
        assertEquals("socks5://proxy.example.com:1080", t.address.toString())
        assertEquals("me", t.user)
        assertEquals("p@ss", t.password)
        assertEquals("", ProxyAddress.typed("proxy.example.com:8080")!!.user)
    }
}
