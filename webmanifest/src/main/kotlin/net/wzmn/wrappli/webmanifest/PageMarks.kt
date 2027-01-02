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
        // Cloudflare's older check: its form posts to a "__cf_chl" address. The id alone is not
        // enough: Yahoo's sign-in form is "challenge-form" too.
        "form#challenge-form[action*=\"__cf_chl\"]",
        "#cf-challenge-running",
        "script[src*=\"ddos-guard\"]",
        "script[src*=\"perfdrive.com\"]",
    )

    /**
     * A sign-in form (a password, or a username field as on the first step of many sign-ins): a
     * page the site sent us to because we are not signed in. Used only for a page on another site
     * than the one asked for, so a newsletter's email field elsewhere does not matter. A browser engine without the user's
     * sign-in would land there too.
     */
    val SIGN_IN_SELECTORS = listOf(
        "input[type=\"password\"]",
        "input[autocomplete*=\"username\"]",
        "input[autocomplete*=\"current-password\"]",
        // Without autocomplete hints (Yahoo's first step): the usual names of a sign-in field.
        "input[name=\"username\"]", "input[id=\"username\"]", "input[name=\"login\"]",
        "input[type=\"email\"]", "input[name=\"email\"]",
    )

    /** Titles of bot-check pages (lowercase, the start of the title): checked too, as some have no other mark. */
    val BOT_CHECK_TITLES = listOf("just a moment", "attention required", "radware bot manager", "ddos-guard")

    /** The `media` of a `<meta name="theme-color">` meant for dark mode; "not …dark" is the opposite. Also run by the page's own engine. */
    const val DARK_MEDIA = "^(?!.*\\bnot\\b).*prefers-color-scheme\\s*:\\s*dark"
    private val darkMedia = Regex(DARK_MEDIA, RegexOption.IGNORE_CASE)

    fun isForDark(media: String): Boolean = darkMedia.containsMatchIn(media)

    fun isBotCheckTitle(title: String?): Boolean =
        title != null && title.trim().lowercase().let { t -> BOT_CHECK_TITLES.any { t.startsWith(it) } }

}
