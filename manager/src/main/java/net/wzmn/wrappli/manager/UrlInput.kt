package net.wzmn.wrappli.manager

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import net.wzmn.wrappli.webmanifest.PlainHttp

object UrlInput {
    private val URL = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    /** The first link in shared text (apps often share "Title https://…"). */
    fun extractFromShare(text: String?): String? = text?.let { URL.find(it)?.value?.trimEnd('.', ',', ')') }

    /**
     * A typed address as a URL, or null if it is not usable. `http://` stays only where the app's
     * unencrypted connections setting [plainHttp] allows it for that host; otherwise it becomes
     * https.
     */
    fun normalize(input: String, plainHttp: String = PlainHttp.OFF): Uri? {
        var s = input.trim()
        if (s.isEmpty()) return null
        if (!s.contains("://")) s = "https://$s"
        if (s.startsWith("http://", ignoreCase = true)) {
            val host = Uri.parse(s).host
            val keep = PlainHttp.allows(plainHttp, host)
            s = (if (keep) "http://" else "https://") + s.substring(7)
        }
        val uri = Uri.parse(s)
        if (!(uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) || uri.host.isNullOrBlank()) return null
        return if (uri.path.isNullOrEmpty()) uri.buildUpon().path("/").build() else uri
    }

    /**
     * Whether a web server answers plain http at [uri]'s host and port. A bare request on a socket:
     * the manager itself does not allow unencrypted connections, and nothing of the answer is used.
     */
    suspend fun answersHttp(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val host = uri.host ?: return@withContext false
        runCatching {
            Socket().use { s ->
                s.connect(InetSocketAddress(host, if (uri.port != -1) uri.port else 80), 5_000)
                s.soTimeout = 5_000
                val h = if (uri.port != -1) "$host:${uri.port}" else host
                s.getOutputStream().write("HEAD / HTTP/1.0\r\nHost: $h\r\nConnection: close\r\n\r\n".toByteArray())
                val first = ByteArray(5)
                var n = 0
                while (n < 5) { val r = s.getInputStream().read(first, n, 5 - n); if (r < 0) break; n += r }
                n == 5 && String(first, Charsets.US_ASCII) == "HTTP/"
            }
        }.getOrDefault(false)
    }

    /** The whole site of [uri] as a scope: `scheme://host[:port]/`. */
    fun siteRoot(uri: Uri): String =
        "${uri.scheme?.lowercase() ?: "https"}://${uri.host}${if (uri.port != -1) ":${uri.port}" else ""}/"
}
