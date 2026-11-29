package net.wzmn.wrappli.shell

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient

/**
 * "Read the site again" in the manager asks the app first ([ReadSiteReceiver]): the app is signed
 * in and goes through its own network, so it sees the real site where the manager may get a
 * sign-in page. A hidden WebView loads the start page with the app's cookies, and the usual
 * [MetadataReporter] reads it and reports to the manager. Never shown; gone after the report or
 * [TIMEOUT_MS].
 */
class BackgroundRead(private val context: Context, private val onDone: () -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    private var finished = false

    fun start() {
        val config = ShellConfig.load(context)
        val reporter = MetadataReporter(context, config, SiteActions(context), ManagerLink(context, config)) {}
        val w = WebView(context)
        web = w
        CookieManager.getInstance().setAcceptCookie(true)
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            safeBrowsingEnabled = false
        }
        Identity.apply(w, config)
        var reading = false
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                !request.url.scheme.equals("https", ignoreCase = true)

            override fun onPageFinished(view: WebView, url: String?) {
                if (reading || url == null || !config.inScope(Uri.parse(url))) return
                reading = true
                // A moment for pages that add their manifest link from script.
                main.postDelayed({
                    if (!finished) reporter.read(view) { reported -> if (reported) finish() else reading = false }
                }, 1500)
            }
        }
        main.postDelayed(::finish, TIMEOUT_MS)
        w.loadUrl(config.startUrl.toString())
    }

    private fun finish() {
        if (finished) return
        finished = true
        web?.destroy()
        web = null
        onDone()
    }

    private companion object {
        const val TIMEOUT_MS = 35_000L
    }
}

/**
 * The manager's request to read the site now (explicit broadcast). Anyone may send it, but all
 * it does is read this app's own site and report to the verified manager; one at a time.
 */
class ReadSiteReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION || running) return
        running = true
        val pending = goAsync()
        BackgroundRead(context.applicationContext) {
            running = false
            pending.finish()
        }.start()
    }

    companion object {
        const val ACTION = "net.wzmn.wrappli.shell.action.READ_SITE"
        @Volatile private var running = false
    }
}
