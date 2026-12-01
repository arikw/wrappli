package net.wzmn.wrappli.shell

import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * Messages a site's service worker sends to a page that is still starting up: something shared
 * to the app reaches the site that way (its service worker takes the share and hands it to the
 * page that opens). A page may get it before its own code is ready: Telegram Web failed with
 * "openChatWithDraft is not a function" and the share was lost (2026-12-01).
 *
 * So, for any site: a message from the service worker waits until the page has loaded, and if
 * the page's handler fails on it, the handler gets it again every half second, for up to 10 s
 * after the load. Later messages pass straight through, and nothing else is changed.
 */
object WorkerMessages {
    private val SCRIPT = """
        (function(){
          var sw = navigator.serviceWorker;
          if (!sw || window.__wrappliWorkerMessages) return;
          window.__wrappliWorkerMessages = true;
          var loadedAt = document.readyState === 'complete' ? Date.now() : 0, waiting = [];
          addEventListener('load', function(){
            loadedAt = Date.now();
            var w = waiting; waiting = [];
            w.forEach(function(run){ run(); });
          });
          function late(){ return loadedAt && Date.now() - loadedAt > 10000; }
          function wrap(fn){
            if (typeof fn !== 'function') return fn;
            if (fn.__wrappli) return fn.__wrappli;
            var w = function(e){
              var self = this;
              if (late()) return fn.call(self, e);
              function run(){
                try { fn.call(self, e); }
                catch (err) { if (late()) throw err; setTimeout(run, 500); }
              }
              if (loadedAt) run(); else waiting.push(run);
            };
            fn.__wrappli = w;
            return w;
          }
          var add = sw.addEventListener, remove = sw.removeEventListener;
          sw.addEventListener = function(type, fn, o){ return add.call(this, type, type === 'message' ? wrap(fn) : fn, o); };
          sw.removeEventListener = function(type, fn, o){ return remove.call(this, type, type === 'message' && fn && fn.__wrappli || fn, o); };
          var d = Object.getOwnPropertyDescriptor(ServiceWorkerContainer.prototype, 'onmessage');
          if (d) Object.defineProperty(sw, 'onmessage', { configurable: true,
            get: function(){ return d.get.call(this); },
            set: function(f){ d.set.call(this, wrap(f)); } });
        })();
    """.trimIndent()

    fun install(w: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        runCatching { WebViewCompat.addDocumentStartJavaScript(w, SCRIPT, setOf("*")) }
    }
}
