package net.wzmn.wrappli.apkengine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PackageNamesTest {
    private val valid = Regex("""^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$""")

    @Test fun deterministic() {
        assertEquals(PackageNames.forHost("example.org"), PackageNames.forHost("example.org"))
    }

    @Test fun normalizesCaseAndTrailingDot() {
        assertEquals(PackageNames.forHost("example.org"), PackageNames.forHost("Example.ORG."))
    }

    @Test fun differentHostsDiffer() {
        assertNotEquals(PackageNames.forHost("example.org"), PackageNames.forHost("www.example.org"))
    }

    @Test fun shapeIsValidPackageName() {
        val name = PackageNames.forHost("x.y.example.com")
        assertTrue(name, Regex("""^net\.wzmn\.wrappli\.com\.example\.y\.x\.h[a-z2-7]{6}$""").matches(name))
        assertTrue(name, valid.matches(name))
    }

    @Test fun oddHostsStayValid() {
        for (host in listOf("my-site.co.il", "192.168.1.5", "1password.com", "localhost", "[fd00::1]")) {
            val name = PackageNames.forHost(host)
            assertTrue("$host → $name", valid.matches(name))
            assertTrue(name, PackageNames.isApp(name))
        }
        assertTrue(PackageNames.forHost("192.168.1.5").startsWith("net.wzmn.wrappli.n5.n1.n168.n192.h"))
        assertTrue(PackageNames.forHost("my-site.co.il").startsWith("net.wzmn.wrappli.il.co.my_site.h"))
    }

    @Test fun longHostsFit() {
        val host = (1..4).joinToString(".") { "a".repeat(60) } + ".example.com"
        val name = PackageNames.forHost(host, 99)
        assertTrue("${name.length}", name.length <= 223)
        assertTrue(name, valid.matches(name) && PackageNames.isApp(name))
        assertTrue(name, name.startsWith("net.wzmn.wrappli.com.example."))
    }

    @Test fun recognizesApps() {
        assertTrue(PackageNames.isApp(PackageNames.forHost("example.org", 3)))
        assertTrue(PackageNames.isApp("net.wzmn.wrappli.w.habcdefghij"))
        assertTrue(PackageNames.isApp("net.wzmn.wrappli.w.habcdefghij.c2"))
        for (other in listOf("net.wzmn.wrappli", "net.wzmn.wrappli.smoke", "net.wzmn.wrappli.demo", "net.wzmn.wrappli.debug", "com.example.app"))
            assertTrue(other, !PackageNames.isApp(other))
    }

    @Test fun clones() {
        val base = PackageNames.forHost("example.org")
        assertEquals(base, PackageNames.forHost("example.org", 1))
        assertEquals("$base.c2", PackageNames.forHost("example.org", 2))
        assertTrue(valid.matches("$base.c2"))
    }

    @Test fun internationalHost() {
        assertEquals(PackageNames.forHost("xn--bcher-kva.example"), PackageNames.forHost("bücher.example"))
    }
}
