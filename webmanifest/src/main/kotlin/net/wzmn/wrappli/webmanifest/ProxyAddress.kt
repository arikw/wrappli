package net.wzmn.wrappli.webmanifest

/** The proxy server an app connects through, as written in its settings: `http://`, `https://` or `socks5://`, a host and a port. */
data class ProxyAddress(val scheme: String, val host: String, val port: Int) {
    override fun toString() = "$scheme://${if (':' in host) "[$host]" else host}:$port"

    /** What the user typed: the address, and the login when it was written in it (kept apart: [ProxyAddress] is no secret). */
    class Typed(val address: ProxyAddress, val user: String, val password: String)

    companion object {
        const val HTTP = "http"
        const val HTTPS = "https"
        const val SOCKS5 = "socks5"

        private val FORM = Regex("^(?:([a-z][a-z0-9]*)://)?(?:([^/@]*)@)?(\\[[0-9a-f:.]+]|[^/:@\\[\\]\\s]+)(?::(\\d{1,5}))?/?$", RegexOption.IGNORE_CASE)
        private val NAME = Regex("[a-z0-9_]([a-z0-9_-]*[a-z0-9_])?(\\.[a-z0-9_]([a-z0-9_-]*[a-z0-9_])?)*\\.?")

        /** [text] as an address, or null when it is not one. Without a scheme it is an HTTP proxy; without a port, the scheme's usual one. */
        fun typed(text: String): Typed? {
            val m = FORM.find(text.trim()) ?: return null
            val scheme = when (m.groupValues[1].lowercase()) {
                "", HTTP -> HTTP
                HTTPS -> HTTPS
                SOCKS5, "socks5h", "socks" -> SOCKS5
                else -> return null
            }
            val host = hostName(m.groupValues[3]) ?: return null
            val port = if (m.groupValues[4].isEmpty()) when (scheme) { HTTP -> 80; HTTPS -> 443; else -> 1080 } else m.groupValues[4].toInt()
            if (port !in 1..65535) return null
            val login = m.groupValues[2]
            return Typed(ProxyAddress(scheme, host, port), decode(login.substringBefore(':')), decode(login.substringAfter(':', "")))
        }

        fun parse(text: String?): ProxyAddress? = text?.takeIf { it.isNotBlank() }?.let(::typed)?.address

        /** A host as connections take it: ASCII, in small letters, an IPv6 address without its brackets; null when it is none. */
        internal fun hostName(text: String): String? {
            if (text.startsWith("[")) return text.lowercase().removeSurrounding("[", "]").takeIf { it.count { c -> c == ':' } >= 2 }
            val ascii = runCatching { java.net.IDN.toASCII(text) }.getOrNull()?.lowercase() ?: return null
            return ascii.takeIf { it.length <= 253 && NAME.matches(it) }
        }

        private fun decode(s: String): String =
            runCatching { java.net.URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)
    }
}
