package net.wzmn.wrappli.webmanifest

/**
 * How much unencrypted (plain http) traffic an app's pages may use, besides their https pages:
 * none, only to addresses on the local network (a media server at home), or any.
 */
object PlainHttp {
    const val OFF = "off"
    const val LOCAL = "local"
    const val ALL = "all"

    /** From a config or record: `plainHttp`, or the earlier on/off `localHttp`. */
    fun fromJson(json: Map<*, *>): String = when (json["plainHttp"]) {
        LOCAL -> LOCAL
        ALL -> ALL
        OFF -> OFF
        else -> if (json["localHttp"] == true) LOCAL else OFF
    }

    /** Plain http to [host] is allowed by [mode]. */
    fun allows(mode: String, host: String?): Boolean = when (mode) {
        ALL -> true
        LOCAL -> isLocal(host)
        else -> false
    }

    /**
     * Private and link-local addresses written as numbers, and names that only exist on a home
     * network. Other names are not looked up: a public name could point anywhere.
     */
    fun isLocal(host: String?): Boolean {
        val h = host?.lowercase()?.removePrefix("[")?.removeSuffix("]") ?: return false
        if (h == "localhost" || h.endsWith(".local") || h.endsWith(".lan") || h.endsWith(".home.arpa") || h.endsWith(".internal")) return true
        val v4 = h.split('.').takeIf { it.size == 4 }?.map { it.toIntOrNull()?.takeIf { n -> n in 0..255 } ?: return false }
        if (v4 != null) {
            val (a, b) = v4
            return a == 10 || a == 127 || (a == 172 && b in 16..31) || (a == 192 && b == 168) || (a == 169 && b == 254)
        }
        if (':' in h) {
            return h == "::1" || h.startsWith("fe8") || h.startsWith("fe9") || h.startsWith("fea") || h.startsWith("feb") ||
                h.startsWith("fc") || h.startsWith("fd")
        }
        return false
    }
}
