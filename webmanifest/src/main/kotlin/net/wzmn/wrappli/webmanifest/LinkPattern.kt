package net.wzmn.wrappli.webmanifest

import java.net.URI
import java.net.URLEncoder

/**
 * A kind of app link turned back into the web address it stands for, learned from one example a
 * site declares: a page at `https://t.me/durov` says its app link is `tg://resolve?domain=durov`
 * (App Links, `al:android:url`), so `tg://resolve?domain={}` ↔ `https://t.me/{}`. Nothing in it
 * names a site; any site that declares such pairs is learned the same way.
 *
 * Safe by construction: the app link's scheme is a site's own kind (never http, intent, file,
 * mailto…); the web address is https on a fixed host, with the place only in its path or query;
 * what fills the place is a plain word (letters, digits, `_ - . +`), so a link can never steer the
 * address elsewhere. Learned only from pages of addresses the user approved.
 */
data class LinkPattern(val app: String, val web: String) {
    val scheme: String get() = app.substringBefore(':').lowercase()
    val host: String get() = runCatching { URI(web.replace(PLACE, "x")).host?.lowercase() }.getOrNull().orEmpty()

    /** The web address for [link], or null when it is not this kind of link. */
    fun webFor(link: String): String? {
        // Both written with slashes: a pattern learned before from tg:resolve… still matches.
        val (before, after) = LinkHandler.withSlashes(app).split(PLACE).let { it[0] to it[1] }
        val link = LinkHandler.withSlashes(link)
        if (!link.startsWith(before, ignoreCase = true) || !link.endsWith(after)) return null
        if (link.length < before.length + after.length) return null
        val value = link.substring(before.length, link.length - after.length)
        if (!WORD.matches(value)) return null
        return web.replace(PLACE, URLEncoder.encode(value, "UTF-8"))
    }

    fun valid(): Boolean = valid(app, web)

    companion object {
        const val PLACE = "{}"
        private val WORD = Regex("[A-Za-z0-9_.+-]{1,200}")
        /** Never learned: the phone's own kinds of links (calls, messages, mail, maps). */
        private val RESERVED = setOf("mailto", "tel", "sms", "smsto", "mms", "geo", "sip", "sips", "callto")

        /**
         * The pattern in [pageUrl] ↔ [appUrl], or null: a part of the page's path (or a query
         * value) that appears in the app link exactly once, of plain word characters.
         */
        fun learn(pageUrl: String, appUrl: String): LinkPattern? {
            val page = runCatching { URI(pageUrl) }.getOrNull() ?: return null
            if (!page.scheme.equals("https", true) || page.host == null || page.rawFragment != null) return null
            val parts = page.rawPath.orEmpty().split('/').filter { it.isNotEmpty() }.reversed() +
                page.rawQuery.orEmpty().split('&').mapNotNull { it.substringAfter('=', "").takeIf(String::isNotEmpty) }
            for (part in parts) {
                if (!WORD.matches(part) || part.length < 2) continue
                if (appUrl.split(part).size != 2 || pageUrl.split(part).size != 2) continue
                val p = LinkPattern(appUrl.replace(part, PLACE), pageUrl.replace(part, PLACE))
                if (p.valid()) return p
            }
            return null
        }

        fun valid(app: String, web: String): Boolean {
            val scheme = app.substringBefore(':', "").lowercase()
            if (!LinkHandler.validScheme(scheme) || scheme in RESERVED) return false
            if (app.split(PLACE).size != 2 || web.split(PLACE).size != 2) return false
            if (app.any { it.isWhitespace() } || app.length > 300 || web.length > 300) return false
            val u = runCatching { URI(web.replace(PLACE, "x")) }.getOrNull() ?: return false
            if (!u.scheme.equals("https", true) || u.host.isNullOrEmpty() || u.rawFragment != null || u.rawUserInfo != null || u.port != -1) return false
            // The place is after the host: in the path or the query, never in the host itself.
            return web.indexOf(PLACE) > "https://${u.rawAuthority}".length
        }

        fun toJson(list: List<LinkPattern>): List<Map<String, String>> = list.map { mapOf("app" to it.app, "web" to it.web) }

        fun fromJson(v: Any?): List<LinkPattern> = (v as? List<*>).orEmpty().mapNotNull { i ->
            val o = i as? Map<*, *> ?: return@mapNotNull null
            LinkPattern(o["app"] as? String ?: return@mapNotNull null, o["web"] as? String ?: return@mapNotNull null).takeIf { it.valid() }
        }
    }
}
