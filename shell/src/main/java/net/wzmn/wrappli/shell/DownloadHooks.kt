package net.wzmn.wrappli.shell

import android.webkit.WebView

/**
 * A small script in every page, for downloads the WebView cannot hand over by address alone:
 * - `blob:` links are revoked by many pages right after the click, before the app can read
 *   them: revocation waits a minute.
 * - the name a link gives its file (`<a download="report.csv">`) is remembered per address.
 * - the time and address of the last POST form, only to recognize a download that answers it
 *   (not supported, see [Downloads]); no field values are kept.
 * The page sees `window.__wrappliDl`; nothing in it reaches the app unless the app asks.
 */
object DownloadHooks {
    fun install(view: WebView) = view.evaluateJavascript(SCRIPT, null)

    private val SCRIPT = """
        (function(){
          if (window.__wrappliDl) return;
          var D = window.__wrappliDl = {names: {}, post: null};
          var revoke = URL.revokeObjectURL.bind(URL);
          URL.revokeObjectURL = function(u){ setTimeout(function(){ revoke(u); }, 60000); };
          function note(a){ if (a && a.href) D.names[a.href] = a.getAttribute('download') || ''; }
          document.addEventListener('click', function(e){
            var a = e.target && e.target.closest ? e.target.closest('a[href]') : null; note(a);
          }, true);
          var click = HTMLAnchorElement.prototype.click;
          HTMLAnchorElement.prototype.click = function(){ note(this); return click.apply(this, arguments); };
          function record(f, submitter){
            try {
              if ((f.method || '').toLowerCase() !== 'post') return;
              D.post = {action: f.action, t: Date.now()};
            } catch (e) {}
          }
          document.addEventListener('submit', function(e){ record(e.target, e.submitter); }, true);
          var submit = HTMLFormElement.prototype.submit;
          HTMLFormElement.prototype.submit = function(){ record(this, null); return submit.apply(this, arguments); };
        })();
    """.trimIndent()

    /** What the page knows about a download at [url]: its link's name and, if recent, the form behind it. */
    fun query(url: String) = """
        (function(u){
          var D = window.__wrappliDl; if (!D) return null;
          var p = D.post && (Date.now() - D.post.t < 15000) && D.post.action.split('#')[0] === u.split('#')[0] ? D.post : null;
          return JSON.stringify({name: D.names[u] || '', post: p});
        })(${quote(url)})
    """.trimIndent()

    /**
     * Reads the `blob:` [url] inside the page and sends it through the port that arrives with
     * [token]: first a JSON header (type, size, name), then base64 chunks prefixed "D", then
     * "END" (or "ERR").
     */
    fun readBlob(url: String, token: String) = """
        (function(u, tok){
          function go(port){
            fetch(u).then(function(r){ return r.blob(); }).then(function(b){
              var D = window.__wrappliDl;
              port.postMessage(JSON.stringify({type: b.type || '', size: b.size, name: (D && D.names[u]) || ''}));
              var CH = 512 * 1024, off = 0;
              (function next(){
                if (off >= b.size) { port.postMessage('END'); return; }
                var fr = new FileReader();
                fr.onload = function(){ var s = fr.result; port.postMessage('D' + s.substring(s.indexOf(',') + 1)); off += CH; next(); };
                fr.onerror = function(){ port.postMessage('ERR'); };
                fr.readAsDataURL(b.slice(off, off + CH));
              })();
            }).catch(function(){ port.postMessage('ERR'); });
          }
          window.addEventListener('message', function h(e){
            if (e.data === tok && e.ports && e.ports[0]) { window.removeEventListener('message', h, true); e.stopImmediatePropagation(); go(e.ports[0]); }
          }, true);
        })(${quote(url)}, ${quote(token)})
    """.trimIndent()

    private fun quote(s: String) = net.wzmn.wrappli.webmanifest.Json.write(s)
}
