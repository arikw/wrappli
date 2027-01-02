package net.wzmn.wrappli.webmanifest

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DnsServerTest {
    private fun read(s: String) = DnsServer.parse(s)?.toString()

    @Test fun overHttps() {
        assertEquals("https://dns.example.com/dns-query", read(" https://DNS.example.com/dns-query "))
        assertEquals("https://dns.example.com/dns-query", read("https://dns.example.com"))
        assertEquals("https://dns.example.com/dns-query", read("https://dns.example.com/dns-query{?dns}"))
        assertEquals("https://dns.example.com:8443/abc12/x", read("https://dns.example.com:8443/abc12/x"))
        assertEquals("https://[2001:db8::1]/dns-query", read("https://[2001:db8::1]/"))
    }

    @Test fun overTls() {
        assertEquals("dns.example.com", read("dns.example.com"))
        assertEquals("dns.example.com", read("tls://dns.example.com:853"))
        assertEquals("tls://dns.example.com:8853", read("dns.example.com:8853"))
        assertEquals("9.9.9.9", read("9.9.9.9"))
        assertEquals(853, DnsServer.parse("9.9.9.9")!!.port)
    }

    @Test fun whatIsNone() {
        // Not encrypted, or not an address at all.
        for (s in listOf("", "http://dns.example.com/dns-query", "udp://9.9.9.9", "dns", "dns.example.com/dns-query", "dns.example.com:0", "a b.example", "https:///x")) assertNull(s, DnsServer.parse(s))
    }

    @Test fun theOnesOfferedAreReadAsWritten() {
        for ((_, a) in DnsServer.KNOWN) assertEquals(a, read(a))
    }

    @Test fun namesOnlyTheHomeNetworkKnows() {
        for (n in listOf("printer", "nas.local", "router.lan.", "x.home.arpa", "Y.INTERNAL", "localhost")) assertTrue(n, DnsLookup.isHomeName(n))
        for (n in listOf("example.com", "local.example", "home.arpa.example")) assertFalse(n, DnsLookup.isHomeName(n))
    }

    @Test fun theQuestionOfTheStandard() {
        // RFC 8484, 4.1.1: the question for www.example.com.
        val rfc = java.util.Base64.getUrlDecoder().decode("AAABAAABAAAAAAAAA3d3dwdleGFtcGxlA2NvbQAAAQAB")
        assertArrayEquals(rfc, DnsLookup.question(0, "www.example.com", 1))
    }
}
