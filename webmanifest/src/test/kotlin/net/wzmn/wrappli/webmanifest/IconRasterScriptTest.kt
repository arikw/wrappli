package net.wzmn.wrappli.webmanifest

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IconRasterScriptTest {
    @Test fun urlIsQuotedAsJsString() {
        val js = IconRasterScript.start("https://x.example/a\"b.svg")
        assertTrue(js, js.endsWith("""})("https://x.example/a\"b.svg")"""))
        assertTrue(js, js.contains("""/\.svg(\?|$)/i"""))
    }

    @Test fun results() {
        assertEquals(IconRasterScript.Result.Pending, IconRasterScript.result("null"))
        assertEquals(IconRasterScript.Result.Pending, IconRasterScript.result(null))
        assertEquals(IconRasterScript.Result.Failed, IconRasterScript.result("\"error\""))
        val png = IconRasterScript.result("\"data:image/png;base64,AQID\"") as IconRasterScript.Result.Png
        assertArrayEquals(byteArrayOf(1, 2, 3), png.bytes)
    }
}
