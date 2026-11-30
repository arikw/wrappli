package net.wzmn.wrappli.shell

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * Accessibility, per app: the text size of pages, and pinch to zoom on every site, also where the
 * site turns zooming off (its viewport says `user-scalable=no` or `maximum-scale=1`), as Chrome's
 * "Force enable zoom". From the page menu, "Text and zoom".
 */
internal object TextAndZoom {
    private const val KEY_TEXT = "textZoom"
    private const val KEY_FORCE = "forceZoom"
    private val scripts = java.util.WeakHashMap<WebView, ScriptHandler>()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("wrappli", Context.MODE_PRIVATE)

    fun textZoom(ctx: Context) = prefs(ctx).getInt(KEY_TEXT, 100)
    fun forceZoom(ctx: Context) = prefs(ctx).getBoolean(KEY_FORCE, true)

    /** From Wrappli's settings for this app ([SiteDataProvider]); the page takes it on return. */
    fun set(ctx: Context, textZoom: Int?, forceZoom: Boolean?) {
        val e = prefs(ctx).edit()
        textZoom?.let { e.putInt(KEY_TEXT, it.coerceIn(50, 200)) }
        forceZoom?.let { e.putBoolean(KEY_FORCE, it) }
        e.apply()
    }

    fun applyTo(w: WebView) {
        w.settings.apply {
            // Pinch to zoom (built-in zoom without the old +/- buttons).
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            textZoom = textZoom(w.context)
        }
        scripts.remove(w)?.remove()
        if (forceZoom(w.context) && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            runCatching { scripts[w] = WebViewCompat.addDocumentStartJavaScript(w, ALLOW_ZOOM, setOf("*")) }
        }
    }

    /** The dialog. [webs] are the app's pages, changed as the user moves the slider. */
    fun show(activity: Activity, webs: () -> List<WebView>) {
        val density = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val textColor = activity.obtainStyledAttributes(intArrayOf(android.R.attr.textColorPrimary)).let { a -> try { a.getColorStateList(0) } finally { a.recycle() } }
        val subColor = activity.obtainStyledAttributes(intArrayOf(android.R.attr.textColorSecondary)).let { a -> try { a.getColorStateList(0) } finally { a.recycle() } }
        val start = textZoom(activity)
        val value = TextView(activity).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f); textColor?.let(::setTextColor); text = "$start%" }
        val slider = SeekBar(activity).apply {
            max = (MAX - MIN) / STEP
            progress = (start - MIN) / STEP
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                    val z = MIN + p * STEP
                    value.text = "$z%"
                    prefs(activity).edit().putInt(KEY_TEXT, z).apply()
                    webs().forEach { it.settings.textZoom = z }
                }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        }
        val force = Switch(activity).apply {
            text = activity.getString(R.string.force_zoom)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            textColor?.let(::setTextColor)
            isChecked = forceZoom(activity)
            minHeight = dp(48)
            setOnCheckedChangeListener { _, on ->
                prefs(activity).edit().putBoolean(KEY_FORCE, on).apply()
                // Takes effect as each page starts: load the page again.
                webs().forEach { applyTo(it); it.reload() }
            }
        }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(activity).apply { setText(R.string.text_size); setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f); textColor?.let(::setTextColor) },
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(value)
            })
            addView(slider, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)))
            addView(force, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
            addView(TextView(activity).apply { setText(R.string.force_zoom_hint); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); subColor?.let(::setTextColor) })
        }
        AlertDialog.Builder(activity)
            .setTitle(R.string.text_and_zoom)
            .setView(box)
            .setPositiveButton(R.string.done, null)
            .setNeutralButton(R.string.reset) { _, _ ->
                prefs(activity).edit().putInt(KEY_TEXT, 100).apply()
                webs().forEach { it.settings.textZoom = 100 }
            }
            .show()
    }

    private const val MIN = 50
    private const val MAX = 200
    private const val STEP = 10

    /** Takes out what turns zooming off in the page's viewport, also when a script sets it later. */
    private const val ALLOW_ZOOM = """
        (function(){
          var RE = /(^|[,;])\s*(user-scalable|maximum-scale|minimum-scale)\s*=\s*[^,;]*/gi;
          function fix(m) {
            if (!m || m.nodeName !== 'META' || (m.getAttribute('name') || '').toLowerCase() !== 'viewport') return;
            var c = m.getAttribute('content') || '';
            var n = c.replace(RE, '').replace(/^\s*[,;]\s*/, '');
            if (n !== c) m.setAttribute('content', n);
          }
          new MutationObserver(function(list){
            for (var i = 0; i < list.length; i++) {
              var r = list[i];
              if (r.type === 'attributes') fix(r.target);
              else for (var j = 0; j < r.addedNodes.length; j++) {
                if (r.addedNodes[j].nodeName === 'META') fix(r.addedNodes[j]);
              }
            }
          }).observe(document, {childList: true, subtree: true, attributes: true, attributeFilter: ['content', 'name']});
          document.querySelectorAll('meta').forEach(fix);
          // Areas that only let the finger slide one way (a carousel: touch-action pan-y) stop a
          // pinch that starts on them; let them zoom too.
          var ONE_WAY = /^\s*pan-(x|y|left|right|up|down)(\s+pan-(x|y|left|right|up|down))*\s*$/;
          function patchRules(rules) {
            for (var i = 0; i < rules.length; i++) {
              var r = rules[i];
              if (r.style && ONE_WAY.test(r.style.touchAction || '')) r.style.touchAction = r.style.touchAction + ' pinch-zoom';
              if (r.cssRules) patchRules(r.cssRules);
            }
          }
          function patchAll() {
            for (var i = 0; i < document.styleSheets.length; i++) {
              try { patchRules(document.styleSheets[i].cssRules); } catch (e) { /* another site's sheet: not readable */ }
            }
          }
          document.addEventListener('DOMContentLoaded', patchAll);
          window.addEventListener('load', patchAll);
          document.addEventListener('load', function(e){ if (e.target && e.target.nodeName === 'LINK') patchAll(); }, true);
        })();
    """
}
