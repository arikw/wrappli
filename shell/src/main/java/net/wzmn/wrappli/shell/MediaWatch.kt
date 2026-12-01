package net.wzmn.wrappli.shell

import android.net.Uri
import android.webkit.WebMessage
import android.webkit.WebMessagePort
import android.webkit.WebView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import net.wzmn.wrappli.webmanifest.Json

/**
 * What the page is playing, for Android's "now playing" card ([MediaService]) and the floating
 * window (picture-in-picture). A page script reports audible audio or video starting and stopping
 * (with the title the site gives in its Media Session, else the page title) through a
 * [WebMessagePort], and takes play/pause/next/previous back. The floating window is for full-screen
 * video only, as in Chrome: the WebView's full-screen view already holds just the video. Muted videos (a feed's silent
 * autoplay) do not count, as in Chrome.
 *
 * Every frame is watched, not only the page: a video embedded from another site (an X post or a
 * YouTube player on a forum page) plays in that site's frame, which the page cannot see into; it
 * got neither the card nor the floating window (2026-12-01). Each frame reports through a message
 * listener ([install]), and the card's buttons go back to the frame that is playing. A frame can
 * only claim that something plays: the worst a lying one does is show the card or let the
 * full-screen view float.
 */
class MediaWatch(private val onState: (State) -> Unit) {
    class State(
        val playing: Boolean,
        val video: Boolean,
        val width: Int,
        val height: Int,
        val title: String,
        val artist: String,
        val hasNext: Boolean,
        val hasPrevious: Boolean,
    )

    /** The frame playing now, for the card's buttons; null: the page itself (or nothing). */
    private var playingFrame: JavaScriptReplyProxy? = null
    private var installed = false

    /** Watches every frame of [view], from the start of each page. Without support, [attach] does the page only. */
    fun install(view: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        runCatching {
            WebViewCompat.addWebMessageListener(view, BRIDGE, setOf("*")) { _, message, _, _, reply ->
                val m = runCatching { Json.parseObject(message.data ?: "") }.getOrNull() ?: return@addWebMessageListener
                val playing = m["state"] == "playing"
                // A pause from a frame other than the one playing changes nothing.
                if (!playing && playingFrame != null && reply !== playingFrame) return@addWebMessageListener
                playingFrame = if (playing) reply else null
                onState(state(m))
            }
            WebViewCompat.addDocumentStartJavaScript(view, SCRIPT, setOf("*"))
            installed = true
        }
    }

    /** play, pause, nexttrack, previoustrack, to the frame that is playing. */
    fun control(view: WebView, action: String) {
        val frame = playingFrame
        if (installed && frame != null) runCatching { frame.postMessage(action) } else Companion.control(view, action)
    }

    private fun state(m: Map<String, Any?>): State {
        fun num(k: String) = (m[k] as? Number)?.toInt() ?: 0
        return State(
            playing = m["state"] == "playing",
            video = m["video"] == true,
            width = num("w"), height = num("h"),
            title = (m["title"] as? String).orEmpty().take(200),
            artist = (m["artist"] as? String).orEmpty().take(200),
            hasNext = m["next"] == true, hasPrevious = m["previous"] == true,
        )
    }

    fun attach(view: WebView) {
        if (installed) return
        val url = view.url?.let(Uri::parse)?.takeIf { it.scheme == "https" } ?: return
        val channel = view.createWebMessageChannel()
        channel[0].setWebMessageCallback(object : WebMessagePort.WebMessageCallback() {
            override fun onMessage(port: WebMessagePort, message: WebMessage) {
                val m = runCatching { Json.parseObject(message.data ?: return) }.getOrNull() ?: return
                onState(state(m))
            }
        })
        view.evaluateJavascript(SCRIPT) {
            view.postWebMessage(WebMessage(TOKEN, arrayOf(channel[1])), Uri.parse("https://${url.authority}"))
        }
    }

    companion object {
        private const val TOKEN = "wrappli-media"
        private const val BRIDGE = "__wrappliMediaBridge"

        /** play, pause, nexttrack, previoustrack: the site's own handler if it set one. */
        fun control(view: WebView, action: String) =
            view.evaluateJavascript("window.__wrappliMedia && window.__wrappliMedia.control(${Json.write(action)})", null)

        private val SCRIPT = """
            (function(){
              var M = window.__wrappliMedia;
              if (!M) {
                M = window.__wrappliMedia = {el: null, port: null, handlers: {}};
                var ms = navigator.mediaSession;
                if (ms && ms.setActionHandler) {
                  var set = ms.setActionHandler.bind(ms);
                  ms.setActionHandler = function(a, h){ M.handlers[a] = h; return set(a, h); };
                }
                function audible(el){ return el && !el.muted && el.volume > 0; }
                M.send = function(state){
                  var el = M.el; if (!M.port || !el) return;
                  var md = navigator.mediaSession && navigator.mediaSession.metadata;
                  var v = el.tagName === 'VIDEO';
                  M.port.postMessage(JSON.stringify({state: state, video: v, w: v ? el.videoWidth : 0, h: v ? el.videoHeight : 0,
                    title: (md && md.title) || document.title || '', artist: (md && md.artist) || '',
                    next: !!M.handlers.nexttrack, previous: !!M.handlers.previoustrack}));
                };
                document.addEventListener('playing', function(e){
                  if (!(e.target instanceof HTMLMediaElement) || !audible(e.target)) return;
                  M.el = e.target; M.send('playing');
                }, true);
                ['pause', 'ended', 'emptied'].forEach(function(t){
                  document.addEventListener(t, function(e){ if (e.target === M.el) M.send('paused'); }, true);
                });
                document.addEventListener('volumechange', function(e){
                  var el = e.target; if (!(el instanceof HTMLMediaElement) || el.paused) return;
                  if (audible(el)) { M.el = el; M.send('playing'); } else if (el === M.el) M.send('paused');
                }, true);
                M.control = function(a){
                  if (M.handlers[a]) { try { M.handlers[a]({action: a}); return; } catch (e) {} }
                  if (!M.el) return;
                  if (a === 'play') M.el.play(); else if (a === 'pause') M.el.pause();
                };
                // Every frame (install): the app's listener object, in place of a port.
                var B = window.$BRIDGE;
                if (B) { M.port = B; B.onmessage = function(e){ M.control(e.data); }; }
                window.addEventListener('message', function(e){
                  if (e.data === '$TOKEN' && e.ports && e.ports[0]) {
                    M.port = e.ports[0]; e.stopImmediatePropagation();
                    if (M.el && !M.el.paused && audible(M.el)) M.send('playing');
                  }
                }, true);
              }
            })();
        """.trimIndent()
    }
}
