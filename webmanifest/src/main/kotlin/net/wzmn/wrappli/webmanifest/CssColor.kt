package net.wzmn.wrappli.webmanifest

/** Parses the CSS colors that appear in manifests and `<meta name="theme-color">` into ARGB. */
object CssColor {
    private val NAMED = mapOf(
        "black" to 0x000000, "white" to 0xffffff, "red" to 0xff0000, "green" to 0x008000,
        "blue" to 0x0000ff, "yellow" to 0xffff00, "orange" to 0xffa500, "purple" to 0x800080,
        "gray" to 0x808080, "grey" to 0x808080, "silver" to 0xc0c0c0, "navy" to 0x000080,
        "teal" to 0x008080, "maroon" to 0x800000, "olive" to 0x808000, "lime" to 0x00ff00,
        "aqua" to 0x00ffff, "cyan" to 0x00ffff, "fuchsia" to 0xff00ff, "magenta" to 0xff00ff,
        "whitesmoke" to 0xf5f5f5, "darkgray" to 0xa9a9a9, "darkgrey" to 0xa9a9a9,
        "lightgray" to 0xd3d3d3, "lightgrey" to 0xd3d3d3,
    )
    private val FUNC = Regex("""^rgba?\(\s*([\d.]+%?)[\s,]+([\d.]+%?)[\s,]+([\d.]+%?)(?:\s*[,/]\s*([\d.]+%?))?\s*\)$""")

    fun parse(value: String?): Int? {
        val v = value?.trim()?.lowercase() ?: return null
        if (v.isEmpty()) return null
        if (v == "transparent") return TRANSPARENT
        NAMED[v]?.let { return (0xff shl 24) or it }
        if (v.startsWith("#")) return hex(v.substring(1))
        FUNC.matchEntire(v)?.let { m ->
            val (r, g, b) = (1..3).map { channel(m.groupValues[it]) ?: return null }
            val a = m.groupValues[4].takeIf { it.isNotEmpty() }?.let { alpha(it) ?: return null } ?: 255
            return (a shl 24) or (r shl 16) or (g shl 8) or b
        }
        return null
    }

    private fun hex(h: String): Int? {
        if (!h.all { it in '0'..'9' || it in 'a'..'f' }) return null
        val full = when (h.length) {
            3, 4 -> h.map { "$it$it" }.joinToString("")
            6, 8 -> h
            else -> return null
        }
        val rgb = full.substring(0, 6).toInt(16)
        val a = if (full.length == 8) full.substring(6, 8).toInt(16) else 255
        return (a shl 24) or rgb
    }

    private fun channel(s: String): Int? {
        val d = if (s.endsWith("%")) s.dropLast(1).toDoubleOrNull()?.times(2.55) else s.toDoubleOrNull()
        return d?.let { Math.round(it).toInt().coerceIn(0, 255) }
    }

    private fun alpha(s: String): Int? {
        val d = if (s.endsWith("%")) s.dropLast(1).toDoubleOrNull()?.div(100) else s.toDoubleOrNull()
        return d?.let { Math.round(it.coerceIn(0.0, 1.0) * 255).toInt() }
    }

    /** Fully transparent: CSS `transparent`. */
    const val TRANSPARENT = 0

    fun isTransparent(argb: Int) = argb ushr 24 == 0

    /** `#rrggbb`, or `transparent` for a fully transparent color (other alpha is dropped). */
    fun toHex(argb: Int): String = if (isTransparent(argb)) "transparent" else "#%06x".format(argb and 0xffffff)
}
