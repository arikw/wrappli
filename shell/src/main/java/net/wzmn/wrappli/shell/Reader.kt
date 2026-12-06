package net.wzmn.wrappli.shell

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.text.Html
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject

/**
 * Reader view: the article of the page alone, with plain type, in a screen of its own. Mozilla's
 * Readability (the code of Firefox's Reader View, in the app's assets) finds the article.
 * Offered on every page; a page without enough text says so.
 */
internal object Reader {
    private var readability: String? = null

    private fun asset(ctx: Context, name: String) = ctx.assets.open("reader/$name").use { it.readBytes().toString(Charsets.UTF_8) }

    /** Opens the article of the page in [w] in the reader screen. */
    fun open(activity: Activity, w: WebView, requestCode: Int) {
        val code = readability ?: asset(activity, "Readability.js").also { readability = it }
        val js = "(function(){$code\nvar a = new Readability(document.cloneNode(true)).parse();" +
            "return a && a.textContent && a.textContent.trim().length > 140 && JSON.stringify({title: a.title, byline: a.byline, siteName: a.siteName, content: a.content, dir: a.dir, lang: a.lang});})()"
        val url = w.url
        w.evaluateJavascript(js) { r ->
            val json = runCatching { JSONObject(JSONObject("{\"v\":$r}").getString("v")) }.getOrNull()
            if (json == null || url == null) { Toast.makeText(activity, R.string.reader_failed, Toast.LENGTH_SHORT).show(); return@evaluateJavascript }
            ReaderActivity.article = json
            @Suppress("DEPRECATION")
            activity.startActivityForResult(Intent(activity, ReaderActivity::class.java).putExtra(ReaderActivity.EXTRA_URL, url), requestCode)
        }
    }
}

/** The reader screen: a bar (close, smaller and larger text) over the article, without scripts. */
class ReaderActivity : Activity() {
    private lateinit var web: WebView
    private val prefs by lazy { getSharedPreferences("wrappli", MODE_PRIVATE) }

    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(AppLanguage.wrap(base))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLock.install(application)
        val a = article
        val url = intent.getStringExtra(EXTRA_URL)
        if (a == null || url == null) { finish(); return }
        val config = ShellConfig.load(this)
        Appearance.applyTheme(this, config)
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val bg = if (night) 0xff1c1b1f.toInt() else 0xfffbf9f5.toInt()
        val fg = if (night) 0xffe6e1e5.toInt() else 0xff1c1b1f.toInt()
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        web = WebView(this).apply {
            settings.javaScriptEnabled = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.safeBrowsingEnabled = false
            settings.textZoom = prefs.getInt(KEY_SIZE, 100)
            setBackgroundColor(bg)
            webViewClient = object : WebViewClient() {
                // A link in the article: back to the app, which opens it.
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    setResult(RESULT_OK, Intent().putExtra(EXTRA_URL, request.url.toString()))
                    finish()
                    return true
                }
            }
        }
        Identity.apply(web, config)

        fun button(icon: Int, label: Int, onClick: () -> Unit) = ImageButton(this).apply {
            setImageResource(icon)
            imageTintList = android.content.res.ColorStateList.valueOf(fg)
            contentDescription = getString(label)
            background = obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackgroundBorderless)).let { t -> try { t.getDrawable(0) } finally { t.recycle() } }
            setOnClickListener { onClick() }
        }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, dp(4), 0)
            setBackgroundColor(bg)
            addView(button(R.drawable.ic_close, R.string.close) { finish() }, LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(TextView(this@ReaderActivity).apply {
                setText(R.string.reader_view)
                setTextColor(fg)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                setPaddingRelative(dp(8), 0, 0, 0)
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(button(R.drawable.ic_text_smaller, R.string.text_smaller) { size(-10) }, LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(button(R.drawable.ic_text_larger, R.string.text_larger) { size(10) }, LinearLayout.LayoutParams(dp(48), dp(48)))
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, dp(56)))
            addView(web, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            setOnApplyWindowInsetsListener { v, insets ->
                @Suppress("DEPRECATION")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val b = insets.getInsets(WindowInsets.Type.systemBars())
                    v.setPadding(b.left, b.top, b.right, b.bottom)
                } else v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                insets
            }
        }
        setContentView(root)
        web.loadDataWithBaseURL(url, page(a, night), "text/html", "utf-8", null)
    }

    private fun size(delta: Int) {
        val z = (web.settings.textZoom + delta).coerceIn(60, 250)
        web.settings.textZoom = z
        prefs.edit().putInt(KEY_SIZE, z).apply()
    }

    private fun page(a: JSONObject, night: Boolean): String {
        fun esc(s: String?) = Html.escapeHtml(s.orEmpty())
        val dir = a.optString("dir").takeIf { it == "rtl" || it == "ltr" } ?: "auto"
        val lang = a.optString("lang").takeIf { Regex("[A-Za-z-]{2,12}").matches(it) }.orEmpty()
        val (text, muted, link, line) = if (night) listOf("#e6e1e5", "#b0aab4", "#a8c7fa", "#49454f") else listOf("#1c1b1f", "#5f5b66", "#0b57d0", "#d8d3dc")
        val meta = listOfNotNull(a.optString("siteName").takeIf { it.isNotBlank() && it != "null" }, a.optString("byline").takeIf { it.isNotBlank() && it != "null" })
            .joinToString(" · ") { esc(it) }
        return """<!doctype html><html dir="$dir" lang="$lang"><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <style>
              body { margin: 0; padding: 8px 20px 48px; font: 18px/1.65 sans-serif; color: $text; background: transparent; overflow-wrap: break-word; }
              main { max-width: 40em; margin: 0 auto; }
              h1 { font-size: 1.6em; line-height: 1.25; margin: 0.4em 0 0.3em; }
              .meta { color: $muted; font-size: 0.85em; margin-bottom: 1.5em; padding-bottom: 1em; border-bottom: 1px solid $line; }
              a { color: $link; }
              img, video, figure, iframe { max-width: 100%; height: auto; }
              figure { margin: 1em 0; } figcaption { color: $muted; font-size: 0.85em; }
              pre { overflow-x: auto; } table { display: block; overflow-x: auto; border-collapse: collapse; }
              blockquote { margin: 1em 0; padding-inline-start: 1em; border-inline-start: 3px solid $line; color: $muted; }
            </style></head><body><main>
            <h1>${esc(a.optString("title"))}</h1>
            ${if (meta.isNotEmpty()) "<div class=\"meta\">$meta</div>" else ""}
            ${a.optString("content")}
            </main></body></html>"""
    }

    override fun onDestroy() {
        if (isFinishing) article = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URL = "net.wzmn.wrappli.extra.READER_URL"
        private const val KEY_SIZE = "readerTextZoom"
        /** The article, from the page (in memory: it can be larger than an intent may carry). */
        internal var article: JSONObject? = null
    }
}
