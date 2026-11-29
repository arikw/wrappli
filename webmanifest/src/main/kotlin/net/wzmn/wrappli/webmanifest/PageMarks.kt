package net.wzmn.wrappli.webmanifest

/** CSS selectors read from pages, by the manager (jsoup) and inside the apps (the live DOM). */
object PageMarks {
    // Attribute values are quoted: browsers reject `og:site_name` or `/cdn-cgi/…` unquoted in a
    // selector (jsoup does not), and one bad selector stops the whole page script.
    /** Where pages name their site, best first. */
    val SITE_NAME_SELECTORS = listOf(
        "meta[name=\"application-name\"][content]",
        "meta[name=\"apple-mobile-web-app-title\"][content]",
        "meta[property=\"og:site_name\"][content]",
    )

    /**
     * Marks of a bot-check page in front of a site: Cloudflare's challenge, DDoS-Guard. Such a
     * page's title and icon are not the site's.
     */
    val BOT_CHECK_SELECTORS = listOf(
        "script[src*=\"/cdn-cgi/challenge-platform/\"]",
        "#challenge-form",
        "#cf-challenge-running",
        "script[src*=\"ddos-guard\"]",
        "script[src*=\"perfdrive.com\"]",
    )

    /** Titles of bot-check pages (lowercase, the start of the title): checked too, as some have no other mark. */
    val BOT_CHECK_TITLES = listOf("just a moment", "attention required", "radware bot manager", "ddos-guard")

    fun isBotCheckTitle(title: String?): Boolean =
        title != null && title.trim().lowercase().let { t -> BOT_CHECK_TITLES.any { t.startsWith(it) } }

}
