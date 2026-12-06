package net.wzmn.wrappli.shell

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import net.wzmn.wrappli.webmanifest.LinkDomains
import net.wzmn.wrappli.webmanifest.LinkHandler
import net.wzmn.wrappli.webmanifest.LinkPattern
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * The site's other addresses (t.me for Telegram), as the site itself declares them
 * ([LinkDomains]: each confirmed by its own assetlinks.json, never by a redirect).
 *
 * Each time the app opens, its start page as the server sends it (the site's own code, not what
 * the page shows after sign-in: chats and posts are where strangers can put links) is searched
 * for addresses on other domains; new ones are checked and the confirmed ones sent to Wrappli,
 * which offers them in the app's settings. Nothing is added before the user approves it there.
 *
 * For an address the user approved, a page of it may declare its app link (`al:android:url`,
 * tg://resolve?domain=x on t.me/x): the pair is learned as a [LinkPattern] and sent to Wrappli,
 * which registers that kind of link at the app's next build. An approved address opened from
 * another app ([open]) goes to the app link's own address when the app takes that kind of link
 * itself; otherwise its page opens in the app.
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
        val start = config.startUrl.toString()
        val userAgent = web.settings.userAgentString ?: WebSettings.getDefaultUserAgent(context)
        val cookies = runCatching { CookieManager.getInstance().getCookie(start) }.getOrNull()
        thread(name = "wrappli-addresses") { runCatching { check(start, userAgent, cookies) }.onFailure { Log.w(TAG, "other addresses: $it") } }
    }

    private fun check(start: String, userAgent: String, cookies: String?) {
        val siteHost = Uri.parse(start).host ?: return
        val now = System.currentTimeMillis()
        prefs.edit().putLong(KEY_LAST, now).apply()
        val html = fetch(start, userAgent, page = true, cookies = cookies) ?: return
        val links = LinkDomains.linksIn(html)

        val known = config.extraHosts.toSet() + prefs.getStringSet(KEY_KNOWN, emptySet()).orEmpty()
        // A host checked lately is not asked again (most links lead to other sites altogether).
        val recent = prefs.all.filter { (k, v) -> k.startsWith(KEY_CHECKED) && v is Long && now - v < RECHECK_MS }.keys.map { it.removePrefix(KEY_CHECKED) }.toSet()
        val candidates = LinkDomains.candidates(siteHost, links, skip = known + recent)
        if (candidates.isNotEmpty()) {
            val found = LinkDomains.confirmed(siteHost, candidates, { opensPage(it, userAgent) }) { fetch(it, userAgent) }
            prefs.edit().apply { candidates.forEach { putLong(KEY_CHECKED + it, now) } }.apply()
            Log.i(TAG, "other addresses: $found of ${candidates.size} checked")
            if (found.isNotEmpty()) {
                link.call("otherAddresses", Bundle().apply { putStringArrayList("hosts", ArrayList(found)) })
                    ?.getStringArrayList("hosts")?.let { prefs.edit().putStringSet(KEY_KNOWN, it.toSet()).apply() }
            }
        }

        // Approved addresses whose app links are not known yet: learn from a page of each that the
        // site links to.
        for (host in config.extraHosts) {
            if (config.linkPatterns.any { it.host == host }) continue
            val sample = links.firstOrNull { u -> Uri.parse(u).let { it.host.equals(host, true) && it.path.orEmpty().trim('/').isNotEmpty() } } ?: continue
            learnFrom(sample, userAgent, fetch(sample, userAgent, page = true))
        }
    }

    /** The page's declared app link, as a [LinkPattern] sent to Wrappli (once each). */
    private fun learnFrom(pageUrl: String, userAgent: String, html: String?): Uri? {
        // t.me writes tg:resolve?domain=x (no slashes); Telegram Web reads only tg://.
        val app = html?.let(LinkDomains::declaredAppUrl)?.let(LinkHandler::withSlashes) ?: return null
        val p = LinkPattern.learn(pageUrl, app)
        if (p != null && p !in config.linkPatterns) {
            val sent = prefs.getStringSet(KEY_PATTERNS, emptySet()).orEmpty()
            val key = p.app + " " + p.web
            if (key !in sent && link.call("linkPattern", Bundle().apply { putString("app", p.app); putString("web", p.web) }) != null) {
                prefs.edit().putStringSet(KEY_PATTERNS, sent + key).apply()
                Log.i(TAG, "learned ${p.app} ↔ ${p.web}")
            }
        }
        return Uri.parse(app)
    }

    /**
     * Where an address of another of the site's hosts opens: the app link its page declares when
     * the app sends that kind of link to its own site, else the address itself. [done] on the
     * main thread.
     */
    fun open(url: Uri, done: (Uri) -> Unit) {
        val main = Handler(Looper.getMainLooper())
        val userAgent = WebSettings.getDefaultUserAgent(context)
        thread(name = "wrappli-other-address") {
            val target = runCatching {
                val app = learnFrom(url.toString(), userAgent, fetch(url.toString(), userAgent, page = true)) ?: return@runCatching null
                val handler = config.linkHandlers.firstOrNull { it.scheme.equals(app.scheme, true) } ?: return@runCatching null
                Uri.parse(handler.target(app.toString())).takeIf { it.scheme == "https" && it.host.equals(config.startUrl.host, true) }
            }.getOrNull()
            main.post { done(target ?: url) }
        }
    }

    /**
     * A small text over https as a browser asks for it; null if none. Files are fetched without
     * redirects (Android's own check follows none); a page may move, only to https.
     */
    private fun fetch(url: String, userAgent: String, page: Boolean = false, cookies: String? = null): String? = try {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = page
        conn.connectTimeout = 5_000
        conn.readTimeout = 5_000
        conn.setRequestProperty("User-Agent", userAgent)
        conn.setRequestProperty("Accept", if (page) "text/html" else "application/json")
        cookies?.let { conn.setRequestProperty("Cookie", it) }
        // Facebook answers "400 Bad Request" without what a browser sends.
        conn.setRequestProperty("Sec-Fetch-Mode", "navigate")
        conn.setRequestProperty("Sec-Fetch-Dest", "document")
        conn.setRequestProperty("Sec-Fetch-Site", "none")
        try {
            if (conn.responseCode != 200 || !conn.url.protocol.equals("https", true)) null
            else conn.inputStream.use { LinkDomains.readAtMost(it, if (page) MAX_PAGE else MAX_FILE) }.decodeToString()
        } finally {
            conn.disconnect()
        }
    } catch (_: Exception) {
        null
    }

    /** The host's front page answers with a page (2xx after redirects, still https). */
    private fun opensPage(host: String, userAgent: String): Boolean = try {
        val conn = URL("https://$host/").openConnection() as HttpURLConnection
        conn.connectTimeout = 5_000
        conn.readTimeout = 5_000
        conn.setRequestProperty("User-Agent", userAgent)
        conn.setRequestProperty("Accept", "text/html")
        conn.setRequestProperty("Sec-Fetch-Mode", "navigate")
        conn.setRequestProperty("Sec-Fetch-Dest", "document")
        conn.setRequestProperty("Sec-Fetch-Site", "none")
        try { conn.responseCode in 200..299 && conn.url.protocol.equals("https", true) } finally { conn.disconnect() }
    } catch (_: Exception) {
        false
    }

    private companion object {
        const val TAG = "Wrappli"
        const val KEY_LAST = "otherAddressesChecked"
        const val KEY_KNOWN = "otherAddresses"
        const val KEY_PATTERNS = "linkPatternsSent"
        const val KEY_CHECKED = "otherAddressChecked:"
        const val INTERVAL_MS = 6 * 60 * 60 * 1000L
        const val RECHECK_MS = 7 * 24 * 60 * 60 * 1000L
        const val MAX_FILE = 256 * 1024
        const val MAX_PAGE = 2 * 1024 * 1024
    }
}
