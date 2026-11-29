package net.wzmn.wrappli.shell

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream

/**
 * Plain http to devices on the home network, for secure sites that talk to a home server
 * (a media server at http://192.168.x.x:<port>). Chrome allows that after its "local
 * network access" prompt; the WebView only has all-or-nothing mixed content modes. So with the
 * per-app setting on, the WebView allows mixed content ([android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW])
 * and [filter] refuses every http request that is not for a home network address.
 *
 * Gap: WebSocket connections (`ws://`) do not pass through `shouldInterceptRequest`, so with the
 * setting on they are not limited to the home network.
 */
object LocalNetwork {
    private val EMPTY = ByteArray(0)

    /** A refusal for http requests outside the home network; null = let it through. */
    fun filter(request: WebResourceRequest): WebResourceResponse? {
        val url = request.url
        if (url.scheme?.lowercase() != "http") return null
        if (isLocal(url.host)) return null
        return WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(EMPTY))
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
