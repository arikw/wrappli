package net.wzmn.wrappli.shell

import android.app.Activity
import android.app.UiModeManager
import android.os.Build
import android.webkit.WebView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * The app's light or dark look and how pages follow it, and playback in the background.
 *
 * - Theme: Android's per-app night mode (Android 12+), so the system bars, dialogs and the
 *   pages' `prefers-color-scheme` all follow the app's choice.
 * - Darken sites: the WebView's algorithmic darkening, for sites without a dark design.
 * - Background play: the page is not paused when the app is left, and does not learn it is hidden
 *   (`document.hidden`, `visibilitychange`): many players stop when they see that.
 */
object Appearance {
    fun applyTheme(activity: Activity, config: ShellConfig) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        activity.getSystemService(UiModeManager::class.java)?.setApplicationNightMode(
            when (config.theme) {
                "light" -> UiModeManager.MODE_NIGHT_NO
                "dark" -> UiModeManager.MODE_NIGHT_YES
                else -> UiModeManager.MODE_NIGHT_AUTO
            },
        )
    }

    fun applyTo(w: WebView, config: ShellConfig) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(w.settings, config.darkenSites)
        }
        // Keep the page's renderer as important as when it is on screen, so it is not put to sleep.
        if (config.backgroundPlay) w.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        if (config.backgroundPlay && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            runCatching { WebViewCompat.addDocumentStartJavaScript(w, ALWAYS_VISIBLE, setOf("*")) }
        }
    }

    private const val ALWAYS_VISIBLE = """
        (function(){
          try {
            Object.defineProperty(Document.prototype, 'hidden', {get: function(){ return false; }, configurable: true});
            Object.defineProperty(Document.prototype, 'visibilityState', {get: function(){ return 'visible'; }, configurable: true});
          } catch (e) {}
          try { Document.prototype.hasFocus = function(){ return true; }; } catch (e) {}
          document.addEventListener('visibilitychange', function(e){ e.stopImmediatePropagation(); }, true);
          document.addEventListener('freeze', function(e){ e.stopImmediatePropagation(); }, true);
          window.addEventListener('pagehide', function(e){ e.stopImmediatePropagation(); }, true);
          window.addEventListener('blur', function(e){ e.stopImmediatePropagation(); }, true);
        })();
    """
}
