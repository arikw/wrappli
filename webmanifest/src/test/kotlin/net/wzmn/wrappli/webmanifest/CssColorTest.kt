package net.wzmn.wrappli.webmanifest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CssColorTest {
    @Test fun hexForms() {
        assertEquals(0xff112233.toInt(), CssColor.parse("#112233"))
        assertEquals(0xff112233.toInt(), CssColor.parse("#123"))
        assertEquals(0x80112233.toInt(), CssColor.parse("#11223380"))
        assertEquals(0xff112233.toInt(), CssColor.parse("  #112233 "))
    }

    @Test fun functionsAndNames() {
        assertEquals(0xff0a141e.toInt(), CssColor.parse("rgb(10, 20, 30)"))
        assertEquals(0x800a141e.toInt(), CssColor.parse("rgba(10,20,30,0.5)"))
        assertEquals(0xffffffff.toInt(), CssColor.parse("White"))
    }

    @Test fun transparent() {
        assertEquals(CssColor.TRANSPARENT, CssColor.parse("transparent"))
        assertEquals("transparent", CssColor.toHex(CssColor.parse("transparent")!!))
        assertEquals("#112233", CssColor.toHex(0xff112233.toInt()))
    }

    @Test fun invalid() {
        assertNull(CssColor.parse(null))
        assertNull(CssColor.parse(""))
        assertNull(CssColor.parse("#12"))
        assertNull(CssColor.parse("#gggggg"))
        assertNull(CssColor.parse("hsl(1,2,3)"))
    }
}
