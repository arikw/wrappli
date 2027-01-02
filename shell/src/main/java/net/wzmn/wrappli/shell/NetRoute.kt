package net.wzmn.wrappli.shell

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.Socket
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import net.wzmn.wrappli.webmanifest.DnsServer
import net.wzmn.wrappli.webmanifest.ProxyAddress
import net.wzmn.wrappli.webmanifest.Relay
import net.wzmn.wrappli.webmanifest.RouteSettings

/**
 * How this app reaches the internet when a proxy or a DNS server is set for it in Wrappli: everything goes to a
 * [Relay] in the app itself, which looks names up and passes it on. Nothing set: none of this runs, and the app
 * connects as the phone does.
 *
 * Two kinds of connections:
 * - **The pages'.** WebView takes a proxy for the whole app ([ProxyController]), but only says later, on the main
 *   thread, when it is in use. Until then [hold] keeps each page's requests waiting, so that none goes out
 *   directly. It stands first in the request filter of every WebView that can reach the internet.
 * - **The app's own** (downloads, the service worker's script, pictures of notifications…): [open], in place
 *   of `URL.openConnection()`, everywhere.
 *
 * Whatever goes wrong, nothing goes out without the proxy, and the phone's DNS is not asked instead: the page does
 * not load, and [trouble] says why.
 *
 * Not covered, because it does not go through the engine's HTTP connections: WebRTC (video calls), which would
 * connect directly and show the phone's own address. [guard] takes it away from pages while a proxy is set.
 * And names a page asks to look up ahead (`<link rel="dns-prefetch">`): the engine asks the phone's DNS for them,
 * proxy or not, and has no switch for it. WebTransport fails by itself when there is a proxy.
 */
object NetRoute {
    private const val TAG = "Wrappli"
    private const val WAIT_S = 20L
    private const val LOGIN_WAIT_S = 8L

    /** One way out. [relay] null: none can be made of the settings ([refused]), or the phone's own again. */
    private class Way(val settings: RouteSettings, val relay: Relay?, val refused: String?) {
        /** The engine uses it. */
        @Volatile var ready = false
        val done = CountDownLatch(1)
        var asked = false
        /** What keeps the engine from using it. */
        @Volatile var problem: String? = refused
    }

    /** Null until something is set in this run of the app: then nothing here does anything. */
    @Volatile private var way: Way? = null
    private val main = Handler(Looper.getMainLooper())

    /** Grows with each change, for a screen to know that its page came another way. */
    @Volatile var changes = 0
        private set

    /** The settings now. First when the process starts ([SiteDataProvider]), before any page or connection. */
    @Synchronized fun follow(settings: RouteSettings) {
        val now = way
        if (settings == (now?.settings ?: RouteSettings())) return
        val proxy = ProxyAddress.parse(settings.proxy)
        val dns = DnsServer.parse(settings.dns)
        way = when {
            settings.isPhones -> Way(settings, null, null)
            settings.awaitsLogin -> Way(settings, null, "proxy: no user name and password yet")
            // From a newer Wrappli: better no connection than one the user did not want.
            proxy == null && settings.proxy.isNotBlank() -> Way(settings, null, "proxy: ${settings.proxy}")
            dns == null && settings.dns.isNotBlank() -> Way(settings, null, "DNS: ${settings.dns}")
            else -> runCatching { Way(settings, Relay(proxy, settings.user, settings.password, dns, ::isMine), null) }
                .getOrElse { Way(settings, null, "relay: $it") }
        }
        // Requests that waited for the one before go on with this one.
        now?.done?.countDown()
        // What still goes through the one before ends now, not when the page is next loaded.
        now?.relay?.let { old -> thread(name = "wrappli-route") { old.close() } }
        changes++
        Log.i(TAG, "route: ${if (settings.isPhones) "the phone's" else settings}")
    }

    /**
     * Call from `shouldInterceptRequest`, before anything else may reach the network: waits until the engine
     * uses the way set. @return null to go on, or a refusal.
     */
    fun hold(): WebResourceResponse? {
        // Again when the settings changed meanwhile: the way that counts is the one set now.
        repeat(3) {
            val w = way ?: return null
            if (!w.ready && w.refused == null) {
                synchronized(w) { if (!w.asked) { w.asked = true; main.post { tell(w) } } }
                w.done.await(WAIT_S, TimeUnit.SECONDS)
            } else if (w.settings.awaitsLogin) {
                // Wrappli sends it as the app opens. Once waited for in vain, it holds nothing else up.
                if (!w.done.await(LOGIN_WAIT_S, TimeUnit.SECONDS)) w.done.countDown()
            }
            if (w === way) return if (w.ready) null else refusal()
        }
        return refusal()
    }

    private fun refusal() =
        WebResourceResponse("text/plain", "utf-8", 502, "No way out", mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(ByteArray(0)))

    private fun tell(w: Way) {
        val inUse = Runnable { w.ready = true; w.done.countDown() }
        if (w !== way) { w.done.countDown(); return }
        try {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
                // The phone's own way needs nothing of it.
                if (w.relay == null) inUse.run() else { w.problem = "WebView: PROXY_OVERRIDE"; w.done.countDown() }
                return
            }
            val relay = w.relay
            if (relay == null) ProxyController.getInstance().clearProxyOverride(Runnable::run, inUse)
            else ProxyController.getInstance().setProxyOverride(
                // Only this one rule: no "direct" after it to fall back to.
                ProxyConfig.Builder().addProxyRule("http://${relay.address.address.hostAddress}:${relay.address.port}").build(),
                Runnable::run, inUse,
            )
        } catch (e: Exception) {
            Log.w(TAG, "route: $e")
            w.problem = e.toString()
            w.done.countDown()
        }
    }

    /** A connection of the app itself to [url]. */
    fun open(url: String): HttpURLConnection {
        val w = way
        if (w?.refused != null) throw IOException(w.refused)
        val relay = w?.relay
        return (if (relay == null) URL(url).openConnection() else URL(url).openConnection(Proxy(Proxy.Type.HTTP, relay.address))) as HttpURLConnection
    }

    /** A proxy is set, so the phone's own address is not for the sites to see. */
    private val hides get() = way?.settings?.proxy?.isNotBlank() == true

    /** A new WebView: no video calls around the proxy. */
    fun guard(web: WebView) {
        if (!hides || !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        runCatching { WebViewCompat.addDocumentStartJavaScript(web, NO_CALLS, setOf("*")) }.onFailure { Log.w(TAG, "route: $it") }
    }

    private const val NO_CALLS = """(function(){
        ['RTCPeerConnection', 'webkitRTCPeerConnection'].forEach(function(n){
          try { Object.defineProperty(window, n, {value: undefined, writable: false, configurable: false}); } catch(e){}
        });
      })();"""

    /** Why no page at all can load now (the technical side of it); null when they can. */
    val blocked: String? get() = way?.takeUnless { it.ready || it.settings.isPhones }?.problem

    /** Why [host]'s page did not load, when the way there is to blame. */
    fun trouble(host: String?): Relay.Failure? {
        val relay = way?.relay ?: return null
        // A page that sent on to another host may fail under the first one's name.
        return host?.let(relay::problemOf) ?: relay.latest()
    }

    /**
     * Whose a connection to the relay is. Since Android 10 no other app can see where it listens. Android 9 still
     * shows every app the phone's connections, and so also whose each one is.
     */
    private fun isMine(client: Socket): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return true
        // "sl: local:port remote:port state queues timer retransmits uid", numbers in hexadecimal; the client's own line.
        val from = ":%04X".format(client.port)
        val to = ":%04X".format(client.localPort)
        return listOf("/proc/net/tcp6", "/proc/net/tcp").any { f ->
            runCatching {
                java.io.File(f).useLines { lines ->
                    lines.map { it.trim().split(Regex("\\s+")) }.any { c ->
                        c.size > 7 && c[1].endsWith(from) && c[2].endsWith(to) && c[7].toIntOrNull() == android.os.Process.myUid()
                    }
                }
            }.getOrDefault(false)
        }
    }
}
