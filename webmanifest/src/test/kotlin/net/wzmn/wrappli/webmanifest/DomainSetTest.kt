package net.wzmn.wrappli.webmanifest

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainSetTest {
    @Test fun formats() {
        assertEquals("ads.example.com", DomainSet.domainOf("0.0.0.0 ads.example.com # tracker", "hosts"))
        assertEquals("ads.example.com", DomainSet.domainOf("127.0.0.1\tADS.example.com", "hosts"))
        assertNull(DomainSet.domainOf("127.0.0.1 localhost", "hosts"))
        assertNull(DomainSet.domainOf("# comment", "domains"))
        assertEquals("t.example.org", DomainSet.domainOf("*.t.example.org", "wildcard"))
        assertEquals("t.example.org", DomainSet.domainOf("||t.example.org^", "abp"))
        assertNull(DomainSet.domainOf("||t.example.org^\$third-party", "abp"))
        assertNull(DomainSet.domainOf("1.2.3.4", "domains"))
        assertNull(DomainSet.domainOf("com", "domains"))
    }

    @Test fun lookup() {
        val b = DomainSet.Builder()
        listOf("ads.example.com", "tracker.co.il", "ads.example.com").forEach(b::add)
        val out = ByteArrayOutputStream()
        assertEquals(2, b.write(out))
        val set = DomainSet.read(ByteBuffer.wrap(out.toByteArray()))!!
        assertTrue(set.contains("ads.example.com"))
        assertTrue(set.contains("x.y.ADS.example.com"))
        assertTrue(set.contains("cdn.tracker.co.il"))
        assertFalse(set.contains("example.com"))
        assertFalse(set.contains("notads.example.com"))
        assertFalse(set.contains("co.il"))
    }
}
