package net.wzmn.wrappli.webmanifest

/**
 * A DNS server asked over an encrypted connection, as written in an app's settings: `https://dns.example.com/dns-query`
 * (DNS over HTTPS) or, like Android's own "Private DNS", just its name (DNS over TLS).
 */
data class DnsServer(val host: String, val port: Int, /** Null: DNS over TLS. */ val path: String?) {
    override fun toString(): String {
        val h = if (':' in host) "[$host]" else host
        return if (path != null) "https://$h${if (port == HTTPS_PORT) "" else ":$port"}$path" else if (port == TLS_PORT) h else "tls://$h:$port"
    }

    companion object {
        private const val HTTPS_PORT = 443
        private const val TLS_PORT = 853

        /** Offered by name. Quad9 over TLS: over HTTPS it only speaks HTTP/2, which [DnsLookup] does not. */
        val KNOWN = listOf(
            "Cloudflare" to "https://cloudflare-dns.com/dns-query",
            "Google" to "https://dns.google/dns-query",
            "Quad9" to "dns.quad9.net",
            "AdGuard" to "https://dns.adguard-dns.com/dns-query",
        )

        private val FORM = Regex("^(?:(https|tls)://)?(\\[[0-9a-f:.]+]|[^/:@\\[\\]\\s?#]+)(?::(\\d{1,5}))?(/[^\\s#?]*)?(?:\\{\\?dns\\})?$", RegexOption.IGNORE_CASE)

        /** Null when it is none of the two kinds; a plain address in numbers is one over TLS too. */
        fun parse(text: String?): DnsServer? {
            val m = FORM.find(text?.trim() ?: return null) ?: return null
            val web = m.groupValues[1].equals("https", true)
            val host = ProxyAddress.hostName(m.groupValues[2])?.takeIf { '.' in it || ':' in it } ?: return null
            val port = m.groupValues[3].ifEmpty { if (web) "$HTTPS_PORT" else "$TLS_PORT" }.toInt().takeIf { it in 1..65535 } ?: return null
            val path = m.groupValues[4].substringBefore("{?")
            if (!web) return if (path.length > 1) null else DnsServer(host, port, null)
            return DnsServer(host, port, path.takeIf { it.length > 1 } ?: "/dns-query")
        }
    }
}
