package net.wzmn.wrappli.shell

import android.net.Uri
import net.wzmn.wrappli.webmanifest.LinkHandler

/**
 * Links of other kinds (`tg:`, `spotify:`, `whatsapp:`…) go to the app on the phone that takes
 * them, as in Chromium browsers, but only when the user tapped them: a page cannot start apps on
 * its own. Android hands them only to apps that accept links from browsers (BROWSABLE).
 * Until 2026-12-01 they were all refused: t.me's "VIEW IN TELEGRAM" did nothing.
 * Never: what reaches files or runs code, and the browser's own kinds.
 */
object AppLinks {
    private val NEVER = setOf(
        "file", "content", "javascript", "data", "blob", "about", "filesystem", "chrome", "view-source",
        "ws", "wss", "ftp", "android-app", "http", "https", "intent",
    )

    fun mayOpen(url: Uri, tapped: Boolean): Boolean {
        val scheme = url.scheme?.lowercase() ?: return false
        return tapped && scheme !in NEVER && LinkHandler.validScheme(scheme)
    }
}
