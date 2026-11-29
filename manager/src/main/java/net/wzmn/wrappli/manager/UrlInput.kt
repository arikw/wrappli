package net.wzmn.wrappli.manager

import android.net.Uri

object UrlInput {
    private val URL = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    /** The first link in shared text (apps often share "Title https://…"). */
    fun extractFromShare(text: String?): String? = text?.let { URL.find(it)?.value?.trimEnd('.', ',', ')') }

    /** A typed address as an https URL, or null if it is not usable. `http://` is upgraded. */
    fun normalize(input: String): Uri? {
        var s = input.trim()
        if (s.isEmpty()) return null
        if (!s.contains("://")) s = "https://$s"
        if (s.startsWith("http://", ignoreCase = true)) s = "https://" + s.substring(7)
        val uri = Uri.parse(s)
        if (!uri.scheme.equals("https", true) || uri.host.isNullOrBlank()) return null
        return if (uri.path.isNullOrEmpty()) uri.buildUpon().path("/").build() else uri
    }
}
