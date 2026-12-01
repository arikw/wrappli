package net.wzmn.wrappli.webmanifest

import java.net.URLEncoder

/**
 * A kind of link the app opens: links with [scheme] (`tg:`, `web+music:`…) are sent to the site at
 * [url], where `%s` stands for the whole link, encoded. From the manifest's `protocol_handlers`,
 * or added by the user.
 */
data class LinkHandler(val scheme: String, val url: String) {
    /** The site address to open for [link]. */
    fun target(link: String): String = url.replace(PLACEHOLDER, URLEncoder.encode(link, "UTF-8").replace("+", "%20"))

    companion object {
        const val PLACEHOLDER = "%s"
        /** At most this many per app: the app template reserves this many places for them. */
        const val MAX = 8
        /** Schemes that are never handed to a site. */
        private val RESERVED = setOf(
            "http", "https", "file", "content", "intent", "javascript", "data", "about", "blob",
            "android-app", "package", "market", "chrome", "wrappli",
        )

        /** A scheme a site may take: letters first, then letters, digits, `+ - .`; not a reserved one. */
        fun validScheme(scheme: String): Boolean =
            Regex("[a-z][a-z0-9+.-]{0,31}").matches(scheme) && scheme !in RESERVED && !scheme.startsWith("wrappli")

        /** An https address on the site, with exactly one place for the link. */
        fun validUrl(url: String, siteOrigin: String?): Boolean =
            url.startsWith("https://") && url.split(PLACEHOLDER).size == 2 &&
                (siteOrigin == null || Urls.origin(url.replace(PLACEHOLDER, "x")) == siteOrigin)

        /**
         * The same link written with `//` after the scheme: `tg:resolve?domain=x` →
         * `tg://resolve?domain=x`. Both mean the same to the site's own Android app, but its web
         * version may read only the second (Telegram Web; t.me's button sends the first). Only
         * when what follows looks like a name (letters first, no `:` before any `?`), so
         * `spotify:track:1` or `magnet:?xt=…` stay as they are.
         */
        fun withSlashes(link: String): String {
            val scheme = link.substringBefore(':', "")
            val rest = link.substringAfter(':', "")
            if (scheme.isEmpty() || rest.startsWith("/")) return link
            val name = rest.substringBefore('?').substringBefore('#')
            if (!Regex("[A-Za-z][A-Za-z0-9._~-]*(/[^:]*)?").matches(name)) return link
            return "$scheme://$rest"
        }

        fun toJson(list: List<LinkHandler>): List<Map<String, String>> = list.map { mapOf("scheme" to it.scheme, "url" to it.url) }

        fun fromJson(v: Any?): List<LinkHandler> = (v as? List<*>).orEmpty().mapNotNull { i ->
            val o = i as? Map<*, *> ?: return@mapNotNull null
            LinkHandler(o["scheme"] as? String ?: return@mapNotNull null, o["url"] as? String ?: return@mapNotNull null)
        }
    }
}
