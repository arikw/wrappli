package net.wzmn.wrappli.shell

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.Log
import android.webkit.WebView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.ScriptHandler
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import net.wzmn.wrappli.webmanifest.Json
import net.wzmn.wrappli.webmanifest.UserScript
import net.wzmn.wrappli.webmanifest.UserScriptMeta
import net.wzmn.wrappli.webmanifest.UserScripts
import org.json.JSONArray
import org.json.JSONObject
import java.util.WeakHashMap

/**
 * Runs the app's user scripts ([UserScript], added in Wrappli) in its pages.
 *
 * Wrappli keeps the list; the config carries only its hash ([ShellConfig.userScripts]). When the
 * hash differs from the copy kept here, the list is fetched again through [ManagerLink] (a file
 * descriptor: a list can be larger than a Binder call carries).
 *
 * Each enabled script is added as a document-start script of every WebView of the app; in the
 * page it checks the address against its `@match` / `@include` patterns itself, waits for its
 * `@run-at` moment, and gets the Greasemonkey functions most scripts use (GM_addStyle,
 * GM_getValue…, GM.*). Values are kept by the app ([VALUES_DIR]), not in the page's storage the
 * site can read; they are baked into the script, and a change is sent back through a message
 * listener. Not offered: GM_xmlhttpRequest to other sites (done with fetch, so only where the
 * site allows it), `@resource`, menu commands.
 */
object UserScriptRunner {
    private const val TAG = "Wrappli"
    private const val FILE = "user-scripts.json"
    private const val VALUES_DIR = "user-script-values"
    private const val BRIDGE = "__wrappliUserScripts"
    private const val MAX_VALUES = 1024 * 1024

    private var scripts: List<UserScript> = emptyList()
    private var loadedHash: String? = null
    private val handlers = WeakHashMap<WebView, List<ScriptHandler>>()
    private val bridged = WeakHashMap<WebView, Boolean>()
    private val main = Handler(Looper.getMainLooper())

    private fun file(ctx: Context) = java.io.File(ctx.filesDir, FILE)

    /**
     * Brings the kept list up to date with [ShellConfig.userScripts] (fetching it from Wrappli
     * when it changed) and loads it. Quick when nothing changed; call before the first page loads.
     */
    fun sync(ctx: Context, config: ShellConfig, link: ManagerLink) {
        val want = config.userScripts
        val f = file(ctx)
        if (want.isEmpty()) {
            f.delete()
            java.io.File(ctx.filesDir, VALUES_DIR).deleteRecursively()
            scripts = emptyList(); loadedHash = ""
            return
        }
        if (want == loadedHash) return
        var text = runCatching { f.readText() }.getOrNull()
        if (text == null || sha256(text) != want) {
            text = runCatching { fetch(link) }.onFailure { Log.w(TAG, "user scripts: cannot fetch", it) }.getOrNull() ?: text
            if (text != null) runCatching {
                val tmp = java.io.File(f.path + ".tmp"); tmp.writeText(text); tmp.renameTo(f)
            }
        }
        scripts = text?.let(UserScripts::read).orEmpty()
        loadedHash = text?.let(::sha256)
        if (text != null) dropOldValues(ctx)
    }

    private fun fetch(link: ManagerLink): String? {
        val b = link.call("userScripts") ?: return null
        @Suppress("DEPRECATION")
        val fd = b.getParcelable<ParcelFileDescriptor>("file") ?: return null
        return ParcelFileDescriptor.AutoCloseInputStream(fd).use { it.readBytes().decodeToString() }
    }

    /** Adds the enabled scripts to [w]'s pages (again, after a change); none: removes them. */
    fun install(w: WebView) {
        handlers.remove(w)?.forEach { runCatching { it.remove() } }
        val on = scripts.filter { it.enabled }
        if (on.isEmpty() || !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        bridge(w)
        val ctx = w.context
        handlers[w] = on.mapNotNull { s ->
            runCatching { WebViewCompat.addDocumentStartJavaScript(w, wrap(s, values(ctx, s.id)), setOf("*")) }
                .onFailure { Log.w(TAG, "user script ${s.meta.name}: cannot add", it) }.getOrNull()
        }
    }

    /** Values a script set (GM_setValue) come back here, to keep for its next pages. */
    private fun bridge(w: WebView) {
        if (bridged[w] == true || !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return
        bridged[w] = true
        WebViewCompat.addWebMessageListener(w, BRIDGE, setOf("*")) { view: WebView, message: WebMessageCompat, _: Uri, isMainFrame: Boolean, _: JavaScriptReplyProxy ->
            val o = runCatching { JSONObject(message.data ?: return@addWebMessageListener) }.getOrNull() ?: return@addWebMessageListener
            val id = o.optString("id")
            if (scripts.none { it.id == id && it.enabled }) return@addWebMessageListener
            val all = values(view.context, id)
            val key = o.optString("key")
            if (o.optBoolean("delete")) all.remove(key) else all.put(key, o.optString("value"))
            val text = all.toString()
            if (text.length > MAX_VALUES) return@addWebMessageListener
            runCatching {
                val dir = java.io.File(view.context.filesDir, VALUES_DIR).apply { mkdirs() }
                java.io.File(dir, safe(id)).writeText(text)
            }
            // The pages loaded from now on start with the new values.
            main.removeCallbacksAndMessages(BRIDGE)
            main.postAtTime({ handlers.keys.toList().forEach(::install) }, BRIDGE, android.os.SystemClock.uptimeMillis() + 300)
        }
    }

    private fun safe(id: String) = id.filter { it.isLetterOrDigit() || it == '-' }.take(64)

    /** A script's kept values: key → JSON text of the value. */
    private fun values(ctx: Context, id: String): JSONObject = runCatching {
        JSONObject(java.io.File(java.io.File(ctx.filesDir, VALUES_DIR), safe(id)).readText())
    }.getOrDefault(JSONObject())

    /** Forgets values of scripts no longer in the list. */
    fun dropOldValues(ctx: Context) {
        val keep = scripts.map { safe(it.id) }.toSet()
        java.io.File(ctx.filesDir, VALUES_DIR).listFiles()?.filter { it.name !in keep }?.forEach { it.delete() }
    }

    private fun sha256(text: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    /** The script as injected: the page check, the moment, the GM functions, then its own code. */
    private fun wrap(s: UserScript, values: JSONObject): String {
        val m = s.meta
        val include = JSONArray(UserScripts.includeRegexes(m)).toString()
        val exclude = JSONArray(UserScripts.excludeRegexes(m)).toString()
        val any = m.matches.isEmpty() && m.includes.isEmpty()
        val info = JSONObject(mapOf(
            "script" to JSONObject(mapOf("name" to m.name, "namespace" to m.namespace, "version" to m.version, "description" to m.description, "author" to m.author, "runAt" to m.runAt)),
            "scriptHandler" to "Wrappli", "version" to "1",
        )).toString()
        val libs = s.requires.joinToString("\n;\n") { it.second }
        return """
(function(){
  var url = location.href;
  if (!/^https?:/.test(url)) return;
  ${if (m.noFrames) "if (window.top !== window) return;" else ""}
  var inc = $include, exc = $exclude;
  function hit(list) { for (var i = 0; i < list.length; i++) { try { if (new RegExp(list[i]).test(url)) return true; } catch (e) {} } return false; }
  if (${if (any) "false" else "!hit(inc)"} || hit(exc)) return;
  var ID = ${JSONObject.quote(s.id)};
  var store = $values;
  var post = function(o) { try { window.$BRIDGE.postMessage(JSON.stringify(o)); } catch (e) {} };
  var GM_info = $info;
  function GM_getValue(k, d) { if (Object.prototype.hasOwnProperty.call(store, k)) { try { return JSON.parse(store[k]); } catch (e) {} } return d; }
  function GM_setValue(k, v) { k = String(k); var t = JSON.stringify(v); if (t === undefined) return; store[k] = t; post({id: ID, key: k, value: t}); }
  function GM_deleteValue(k) { k = String(k); delete store[k]; post({id: ID, key: k, delete: true}); }
  function GM_listValues() { return Object.keys(store); }
  function GM_addStyle(css) {
    var st = document.createElement('style'); st.textContent = css;
    var add = function() { (document.head || document.documentElement).appendChild(st); };
    if (document.documentElement) add(); else document.addEventListener('readystatechange', add, {once: true});
    return st;
  }
  function GM_addElement(a, b, c) {
    var parent = typeof a === 'string' ? null : a, tag = typeof a === 'string' ? a : b, attrs = (typeof a === 'string' ? b : c) || {};
    var el = document.createElement(tag);
    for (var k in attrs) { if (k === 'textContent') el.textContent = attrs[k]; else el.setAttribute(k, attrs[k]); }
    (parent || document.head || document.body || document.documentElement).appendChild(el);
    return el;
  }
  function GM_openInTab(u) { var w = window.open(u, '_blank'); return {close: function(){ try { w && w.close(); } catch (e) {} }, closed: false}; }
  function GM_setClipboard(t) {
    if (navigator.clipboard && navigator.clipboard.writeText) return navigator.clipboard.writeText(String(t)).catch(function(){});
    var ta = document.createElement('textarea'); ta.value = String(t); document.body.appendChild(ta); ta.select();
    try { document.execCommand('copy'); } catch (e) {} ta.remove();
  }
  function GM_notification(d, title) {
    var o = typeof d === 'string' ? {text: d, title: title} : (d || {});
    try { if (window.Notification && Notification.permission === 'granted') new Notification(o.title || GM_info.script.name, {body: o.text || ''}); } catch (e) {}
  }
  function GM_log() { console.log.apply(console, arguments); }
  var menuId = 0;
  function GM_registerMenuCommand() { return ++menuId; }
  function GM_unregisterMenuCommand() {}
  function GM_getResourceText() { return null; }
  function GM_getResourceURL() { return null; }
  function GM_xmlhttpRequest(d) {
    var ctl = new AbortController();
    var headers = d.headers || {};
    fetch(d.url, {method: d.method || 'GET', headers: headers, body: d.data, signal: ctl.signal, credentials: d.anonymous ? 'omit' : 'include'})
      .then(function(r) {
        var rt = d.responseType;
        var body = rt === 'json' ? r.json() : rt === 'blob' ? r.blob() : rt === 'arraybuffer' ? r.arrayBuffer() : r.text();
        return body.then(function(b) {
          var h = ''; r.headers.forEach(function(v, k) { h += k + ': ' + v + '\r\n'; });
          var resp = {status: r.status, statusText: r.statusText, finalUrl: r.url, responseHeaders: h, readyState: 4,
            response: b, responseText: typeof b === 'string' ? b : undefined};
          d.onload && d.onload(resp); d.onloadend && d.onloadend(resp);
        });
      })
      .catch(function(e) { var resp = {status: 0, statusText: String(e), readyState: 4, error: String(e)}; d.onerror && d.onerror(resp); d.onloadend && d.onloadend(resp); });
    return {abort: function(){ ctl.abort(); }};
  }
  var GM = {
    info: GM_info,
    getValue: function(k, d) { return Promise.resolve(GM_getValue(k, d)); },
    setValue: function(k, v) { return Promise.resolve(GM_setValue(k, v)); },
    deleteValue: function(k) { return Promise.resolve(GM_deleteValue(k)); },
    listValues: function() { return Promise.resolve(GM_listValues()); },
    addStyle: function(c) { return Promise.resolve(GM_addStyle(c)); },
    addElement: function(a, b, c) { return Promise.resolve(GM_addElement(a, b, c)); },
    openInTab: function(u) { return Promise.resolve(GM_openInTab(u)); },
    setClipboard: function(t) { return Promise.resolve(GM_setClipboard(t)); },
    notification: function(d, t) { return Promise.resolve(GM_notification(d, t)); },
    registerMenuCommand: function() { return Promise.resolve(GM_registerMenuCommand()); },
    getResourceUrl: function() { return Promise.resolve(null); },
    xmlHttpRequest: function(d) { return new Promise(function(ok, no) {
      var o = Object.assign({}, d, {onload: function(r) { d.onload && d.onload(r); ok(r); }, onerror: function(r) { d.onerror && d.onerror(r); no(r); }});
      GM_xmlhttpRequest(o);
    }); }
  };
  var unsafeWindow = window;
  function run() {
    try {
      (function(GM_info, GM, unsafeWindow, GM_getValue, GM_setValue, GM_deleteValue, GM_listValues, GM_addStyle, GM_addElement,
                GM_openInTab, GM_setClipboard, GM_notification, GM_log, GM_registerMenuCommand, GM_unregisterMenuCommand,
                GM_getResourceText, GM_getResourceURL, GM_xmlhttpRequest) {
$libs
;
${s.code}
      }).call(window, GM_info, GM, unsafeWindow, GM_getValue, GM_setValue, GM_deleteValue, GM_listValues, GM_addStyle, GM_addElement,
              GM_openInTab, GM_setClipboard, GM_notification, GM_log, GM_registerMenuCommand, GM_unregisterMenuCommand,
              GM_getResourceText, GM_getResourceURL, GM_xmlhttpRequest);
    } catch (e) { console.error('[' + GM_info.script.name + ']', e); }
  }
  var at = ${JSONObject.quote(m.runAt)};
  if (at === '${UserScriptMeta.RUN_START}') run();
  else if (at === '${UserScriptMeta.RUN_END}') { if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', run, {once: true}); else run(); }
  else { if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', function(){ setTimeout(run, 0); }, {once: true}); else setTimeout(run, 0); }
})();
"""
    }
}
