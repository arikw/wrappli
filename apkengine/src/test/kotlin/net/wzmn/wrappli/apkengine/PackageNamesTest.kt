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
        val name = PackageNames.forHost("mail.example.com")
        assertTrue(name, name.startsWith("net.wzmn.wrappli.w.h"))
        assertEquals("net.wzmn.wrappli.w.h".length + 10, name.length)
        assertTrue(name, valid.matches(name))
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
