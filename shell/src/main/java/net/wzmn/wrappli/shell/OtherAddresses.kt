package net.wzmn.wrappli.shell

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.WebSettings
import android.webkit.WebView
import net.wzmn.wrappli.webmanifest.Json
import net.wzmn.wrappli.webmanifest.LinkDomains
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * The site's other addresses (t.me for Telegram), as the site itself declares them
 * ([LinkDomains]: each confirmed by its own assetlinks.json, never by a redirect).
 *
 * Each time the app opens, the page it shows (read from inside, signed in) is searched for
 * addresses on other domains; new ones are checked and the confirmed ones sent to Wrappli, which
 * keeps them quietly and writes them into the app at its next build. Nothing is shown to the user.
 *
 * An address of these opened from another app comes here too ([open]): its page may declare the
 * app link that shows it (`al:android:url`, tg://resolve?domain=x on t.me), which the app takes
 * when it is one of its own kinds of links; otherwise the page itself opens in the app.
 */
class OtherAddresses(private val context: Context, private val config: ShellConfig, private val link: ManagerLink) {
    private val prefs = context.getSharedPreferences("wrappli", Context.MODE_PRIVATE)
    private var doneThisRun = false

    /** True for an address of one of the hosts this app was built to open besides its own. */
    fun isOther(url: Uri): Boolean = url.scheme.equals("https", true) && config.extraHosts.any { it.equals(url.host, true) }

    /** After a page of the site loaded: once a run, and not again within [INTERVAL_MS]. */
    fun maybeCheck(web: WebView, pageUrl: String) {
        if (doneThisRun || config.managerPackage == null) return
        if (!config.inScope(Uri.parse(pageUrl))) return
        if (System.currentTimeMillis() - prefs.getLong(KEY_LAST, 0) < INTERVAL_MS) return
        doneThisRun = true
        val siteHost = config.startUrl.host ?: return
        val userAgent = web.settings.userAgentString ?: WebSettings.getDefaultUserAgent(context)
        web.evaluateJavascript(LINKS_JS) { result ->
            val links = runCatching { (Json.parse(Json.parse(result) as String) as List<*>).filterIsInstance<String>() }.getOrDefault(emptyList())
            thread(name = "wrappli-addresses") { runCatching { check(siteHost, links, userAgent) } }
        }
    }

    private fun check(siteHost: String, links: List<String>, userAgent: String) {
        val now = System.currentTimeMillis()
        val known = config.extraHosts.toSet() + prefs.getStringSet(KEY_KNOWN, emptySet()).orEmpty()
        // A host checked lately is not asked again (most links lead to other sites altogether).
        val recent = prefs.all.filter { (k, v) -> k.startsWith(KEY_CHECKED) && v is Long && now - v < RECHECK_MS }.keys.map { it.removePrefix(KEY_CHECKED) }.toSet()
        val candidates = LinkDomains.candidates(siteHost, links, skip = known + recent)
        prefs.edit().putLong(KEY_LAST, now).apply()
        if (candidates.isEmpty()) return
        val found = LinkDomains.confirmed(siteHost, candidates) { fetch(it, userAgent) }
        prefs.edit().apply { candidates.forEach { putLong(KEY_CHECKED + it, now) } }.apply()
        Log.i(TAG, "other addresses: $found of ${candidates.size} checked")
        if (found.isEmpty()) return
        val reply = link.call("otherAddresses", Bundle().apply { putStringArrayList("hosts", ArrayList(found)) }) ?: return
        reply.getStringArrayList("hosts")?.let { prefs.edit().putStringSet(KEY_KNOWN, it.toSet()).apply() }
    }

    /**
     * Where an address of another of the site's hosts opens: the app link its page declares when
     * the app takes that kind of link and it leads to the app's own site, else the address itself.
     * [done] on the main thread.
     */
    fun open(url: Uri, done: (Uri) -> Unit) {
        val main = Handler(Looper.getMainLooper())
        val userAgent = WebSettings.getDefaultUserAgent(context)
        thread(name = "wrappli-other-address") {
            val target = runCatching {
                val html = fetch(url.toString(), userAgent, page = true) ?: return@runCatching null
                val app = LinkDomains.declaredAppUrl(html)?.let(Uri::parse) ?: return@runCatching null
                val handler = config.linkHandlers.firstOrNull { it.scheme.equals(app.scheme, true) } ?: return@runCatching null
                Uri.parse(handler.target(app.toString())).takeIf { it.scheme == "https" && it.host.equals(config.startUrl.host, true) }
            }.getOrNull()
            main.post { done(target ?: url) }
        }
    }

    /** A small file over https as a browser asks for it, without following redirects; null if none. */
    private fun fetch(url: String, userAgent: String, page: Boolean = false): String? = try {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = page
        conn.connectTimeout = 5_000
        conn.readTimeout = 5_000
        conn.setRequestProperty("User-Agent", userAgent)
        conn.setRequestProperty("Accept", if (page) "text/html" else "application/json")
        // Facebook answers "400 Bad Request" without what a browser sends.
        conn.setRequestProperty("Sec-Fetch-Mode", "navigate")
        conn.setRequestProperty("Sec-Fetch-Dest", "document")
        conn.setRequestProperty("Sec-Fetch-Site", "none")
        try {
            if (conn.responseCode != 200 || !conn.url.protocol.equals("https", true)) null
            else conn.inputStream.use { LinkDomains.readAtMost(it, MAX_BYTES) }.decodeToString()
        } finally {
            conn.disconnect()
        }
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val TAG = "Wrappli"
        const val KEY_LAST = "otherAddressesChecked"
        const val KEY_KNOWN = "otherAddresses"
        const val KEY_CHECKED = "otherAddressChecked:"
        const val INTERVAL_MS = 6 * 60 * 60 * 1000L
        const val RECHECK_MS = 7 * 24 * 60 * 60 * 1000L
        const val MAX_BYTES = 256 * 1024

        /** The page's links, then any other https address in its HTML (a script's own list). */
        const val LINKS_JS = """(function(){
  var out = [];
  try { document.querySelectorAll('a[href]').forEach(function(a){ if (out.length < 2000 && a.href.indexOf('https://') === 0) out.push(a.href); }); } catch (e) {}
  try { (document.documentElement.outerHTML.slice(0, 2000000).match(/https:\/\/[A-Za-z0-9.-]+/g) || []).slice(0, 2000).forEach(function(u){ out.push(u); }); } catch (e) {}
  return JSON.stringify(out);
})()"""
    }
}
