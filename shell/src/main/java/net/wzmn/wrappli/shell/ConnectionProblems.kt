package net.wzmn.wrappli.shell

import android.app.Activity
import android.app.AlertDialog
import android.net.Uri
import android.net.http.SslError
import android.text.Html
import android.webkit.SslErrorHandler
import android.webkit.WebView
import net.wzmn.wrappli.webmanifest.PlainHttp

/**
 * Clear messages where the WebView would show an empty or cryptic page:
 * - a site whose security certificate is not valid ([onSslError]);
 * - a plain-http page the app does not open, when its secure (https) version fails too
 *   ([httpOnly]), or opens when the app's setting allows unencrypted connections ([httpAllowed]).
 */
class ConnectionProblems(
    private val activity: Activity,
    private val config: ShellConfig,
    private val openExternally: (Uri) -> Unit,
    private val openManager: () -> Unit,
) {
    /** Hosts the user chose to continue to despite a certificate problem, until the app closes. */
    private val proceeded = mutableSetOf<String>()
    private var showing: AlertDialog? = null

    /** Plain http may load as is: the app allows unencrypted connections there. */
    fun httpAllowed(url: Uri): Boolean = when (config.plainHttp) {
        PlainHttp.ALL -> true
        PlainHttp.LOCAL -> LocalNetwork.isLocal(url.host)
        else -> false
    }

    /** The secure version of a plain-http address failed too: say so, instead of an error page. */
    /** [view] null: from a pop-up, already closed; nothing to go back in. */
    fun httpOnly(view: WebView?, httpUrl: Uri) {
        val host = httpUrl.host ?: return
        val b = AlertDialog.Builder(activity)
            .setTitle(R.string.http_only_title)
            .setMessage(Html.fromHtml(activity.getString(R.string.http_only_message, Html.escapeHtml(host)), Html.FROM_HTML_MODE_LEGACY))
            .setPositiveButton(R.string.open_in_browser) { _, _ -> openExternally(httpUrl) }
            .setNeutralButton(R.string.http_only_settings) { _, _ -> openManager() }
        if (view != null) b.setNegativeButton(R.string.go_back) { _, _ -> if (view.canGoBack()) view.goBack() }
        else b.setNegativeButton(R.string.close, null)
        show(b)
    }

    /**
     * A certificate problem. Asked only for the page itself (its host is [pageHost]); a part from
     * another site is refused quietly, as Chrome does. Certificates the user installed on the
     * phone are trusted already (network_security.xml), so this is about the others.
     *
     * "Always trust" keeps that very certificate for that host (its SHA-256), in this app only: a
     * different certificate later (renewed, or someone in between) asks again.
     */
    /**
     * @param pageHost the host of the page shown; [requestedHost] the host of the page being opened
     * (an error comes before that page starts). With no page yet (the app's first page), the
     * error is the page's own: it was refused quietly, and the app stayed black.
     */
    fun onSslError(view: WebView, handler: SslErrorHandler, error: SslError, pageHost: String?, requestedHost: String? = null) {
        val host = Uri.parse(error.url).host
        val fingerprint = fingerprint(error)
        if (host != null && (host in proceeded || (fingerprint != null && trusted(host) == fingerprint))) { handler.proceed(); return }
        val ownPage = host != null && (pageHost == null || host.equals(pageHost, ignoreCase = true) || host.equals(requestedHost, ignoreCase = true))
        if (!ownPage) { handler.cancel(); return }
        val reason = activity.getString(
            when (error.primaryError) {
                SslError.SSL_EXPIRED -> R.string.ssl_expired
                SslError.SSL_NOTYETVALID -> R.string.ssl_not_yet_valid
                SslError.SSL_IDMISMATCH -> R.string.ssl_other_site
                SslError.SSL_UNTRUSTED -> R.string.ssl_untrusted
                SslError.SSL_DATE_INVALID -> R.string.ssl_date
                else -> R.string.ssl_invalid
            },
        )
        var message = activity.getString(R.string.ssl_message, Html.escapeHtml(host), reason)
        details(error)?.let { message += "<br><br>$it" }
        if (trusted(host) != null) message += "<br><br>" + activity.getString(R.string.ssl_changed)
        showing?.dismiss()
        val choices = mutableListOf(
            ChoiceDialog.Choice(R.string.go_back) { handler.cancel(); if (view.canGoBack()) view.goBack() },
            ChoiceDialog.Choice(R.string.open_in_browser) { handler.cancel(); openExternally(Uri.parse(error.url)) },
            ChoiceDialog.Choice(R.string.ssl_continue) { proceeded += host; handler.proceed() },
        )
        if (fingerprint != null) choices += ChoiceDialog.Choice(R.string.ssl_always) {
            prefs.edit().putString(KEY_PREFIX + host.lowercase(), fingerprint).apply()
            handler.proceed()
        }
        // Closed without a choice: refused, as "Go back" without going back.
        showing = ChoiceDialog.show(activity, R.string.ssl_title, message, choices) { handler.cancel() }
    }

    /** Who issued the certificate and until when it is valid, or null. */
    private fun details(error: SslError): String? = runCatching {
        val c = error.certificate
        val issuer = c.issuedBy?.let { it.cName?.takeIf(String::isNotBlank) ?: it.oName?.takeIf(String::isNotBlank) ?: it.dName }
        val until = c.validNotAfterDate?.let { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(it) }
        if (issuer == null && until == null) null
        else activity.getString(R.string.ssl_details, Html.escapeHtml(issuer ?: "?"), until ?: "?")
    }.getOrNull()

    private val prefs = activity.getSharedPreferences("wrappli", Activity.MODE_PRIVATE)

    private fun trusted(host: String): String? = prefs.getString(KEY_PREFIX + host.lowercase(), null)

    private fun fingerprint(error: SslError): String? = try {
        val der = error.certificate.x509Certificate?.encoded ?: return null
        java.security.MessageDigest.getInstance("SHA-256").digest(der).joinToString("") { "%02x".format(it) }
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val KEY_PREFIX = "trustedCert:"
    }

    private fun show(b: AlertDialog.Builder) {
        showing?.dismiss()
        showing = b.show()
    }
}
