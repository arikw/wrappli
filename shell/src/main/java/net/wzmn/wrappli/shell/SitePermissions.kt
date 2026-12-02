package net.wzmn.wrappli.shell

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.net.Uri
import android.text.Html
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest

/**
 * Camera, microphone, location and protected content (DRM), decided per site, never per app.
 *
 * Android grants a permission to the whole app; it cannot tell Facebook from another site opened
 * inside the Facebook app. So the decision is ours, per origin (the site asking, including a
 * site embedded in the page): our prompt names it, and says when it is not the app's own site.
 * "Allow on every visit" and "Don't allow" are kept for that origin; "Allow this time" lasts
 * until the app is closed. Android's own prompt comes only after Allow, and only if the app does
 * not have that permission yet.
 */
class SitePermissions(private val activity: Activity, private val config: ShellConfig) {
    enum class Kind(val key: String, val label: Int, val android: Array<String>) {
        CAMERA("camera", R.string.perm_camera, arrayOf(Manifest.permission.CAMERA)),
        MICROPHONE("microphone", R.string.perm_microphone, arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.MODIFY_AUDIO_SETTINGS)),
        LOCATION("location", R.string.perm_location, arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)),
        PROTECTED_MEDIA("drm", R.string.perm_drm, emptyArray()),
        NOTIFICATIONS(
            "notifications", R.string.perm_notifications,
            if (android.os.Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray(),
        ),
    }

    private val prefs = activity.getSharedPreferences("sitePermissions", Activity.MODE_PRIVATE)
    /** "Allow this time": origin|kind, for as long as the app runs. */
    private val thisTime = mutableSetOf<String>()
    private var pendingAndroid: (() -> Unit)? = null
    private var pendingKinds: List<Kind> = emptyList()
    private var pendingResult: ((Set<Kind>) -> Unit)? = null

    /** From [android.webkit.WebChromeClient.onPermissionRequest]. */
    fun onRequest(request: PermissionRequest) {
        val origin = originOf(request.origin.toString())
        val kinds = request.resources.mapNotNull { r ->
            when (r) {
                PermissionRequest.RESOURCE_VIDEO_CAPTURE -> Kind.CAMERA
                PermissionRequest.RESOURCE_AUDIO_CAPTURE -> Kind.MICROPHONE
                PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID -> Kind.PROTECTED_MEDIA
                else -> null // MIDI and anything new: not offered.
            }
        }.distinct()
        if (kinds.isEmpty()) { request.deny(); return }
        decide(origin, kinds) { allowed ->
            val res = request.resources.filter { r ->
                when (r) {
                    PermissionRequest.RESOURCE_VIDEO_CAPTURE -> Kind.CAMERA in allowed
                    PermissionRequest.RESOURCE_AUDIO_CAPTURE -> Kind.MICROPHONE in allowed
                    PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID -> Kind.PROTECTED_MEDIA in allowed
                    else -> false
                }
            }
            if (res.isEmpty()) request.deny() else request.grant(res.toTypedArray())
        }
    }

    /** From [android.webkit.WebChromeClient.onGeolocationPermissionsShowPrompt]. */
    fun onLocation(origin: String, callback: GeolocationPermissions.Callback) {
        // Not retained by the WebView: every request comes back here, to our own record.
        decide(originOf(origin), listOf(Kind.LOCATION)) { allowed -> callback.invoke(origin, Kind.LOCATION in allowed, false) }
    }

    private fun decide(origin: String, kinds: List<Kind>, done: (Set<Kind>) -> Unit) {
        val allowed = mutableSetOf<Kind>()
        val ask = mutableListOf<Kind>()
        for (k in kinds) {
            when {
                !config.permissionAllowed(k.key) -> Unit // turned off for this app in Wrappli
                prefs.getString(key(origin, k), null) == DENY -> Unit
                prefs.getString(key(origin, k), null) == ALLOW || key(origin, k) in thisTime -> allowed += k
                else -> ask += k
            }
        }
        if (ask.isEmpty()) { withAndroid(allowed, done); return }
        val host = Uri.parse(origin).host ?: origin
        val names = ask.joinToString(" " + activity.getString(R.string.perm_and) + " ") { activity.getString(it.label) }
        val own = host.equals(config.startUrl.host, true)
        val message = activity.getString(R.string.perm_question, Html.escapeHtml(host), names) +
            if (own) "" else "<br><br>" + activity.getString(R.string.perm_other_site, Html.escapeHtml(config.startUrl.host ?: ""))
        // Closing it without choosing (outside, Back) refuses this time only; nothing is kept.
        // Notifications arrive when the app is closed, so "this time" means nothing for them.
        val onceMeansSomething = ask.any { it != Kind.NOTIFICATIONS }
        ChoiceDialog.show(activity, null, message, listOfNotNull(
            ChoiceDialog.Choice(if (onceMeansSomething) R.string.perm_always else R.string.perm_allow) {
                prefs.edit().apply { ask.forEach { putString(key(origin, it), ALLOW) } }.apply()
                withAndroid(allowed + ask, done)
            },
            ChoiceDialog.Choice(R.string.perm_once) {
                ask.forEach { thisTime += key(origin, it) }
                withAndroid(allowed + ask, done)
            }.takeIf { onceMeansSomething },
            ChoiceDialog.Choice(R.string.perm_never) {
                prefs.edit().apply { ask.forEach { putString(key(origin, it), DENY) } }.apply()
                withAndroid(allowed, done)
            },
        )) { withAndroid(allowed, done) }
    }

    /** Asks Android for what the site may have but the app does not hold yet. */
    private fun withAndroid(kinds: Set<Kind>, done: (Set<Kind>) -> Unit) {
        val missing = kinds.filterNot { holds(it) }.flatMap { k -> k.android.filter { activity.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED } }.distinct()
        if (missing.isEmpty()) { done(kinds); return }
        pendingKinds = kinds.toList()
        pendingResult = done
        activity.requestPermissions(missing.toTypedArray(), REQUEST_CODE)
    }

    /**
     * Whether the app holds what [k] needs: its first (main) Android permission; for location
     * either one, since Android lets the user give only the approximate location.
     */
    private fun holds(k: Kind): Boolean {
        val granted = { p: String -> activity.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED }
        return when {
            k.android.isEmpty() -> true
            k == Kind.LOCATION -> k.android.any(granted)
            else -> granted(k.android[0])
        }
    }

    /** Forwarded from the activity. */
    fun onAndroidResult(requestCode: Int) {
        if (requestCode != REQUEST_CODE) return
        val done = pendingResult ?: return
        pendingResult = null
        done(pendingKinds.filter { holds(it) }.toSet())
    }

    /** "Site permissions" in the menu: what was decided, tap one to forget it. */
    fun showList(onCertForgotten: () -> Unit = {}) {
        val entries = prefs.all.entries.filter { it.value == ALLOW || it.value == DENY }.sortedBy { it.key }
        val certs = ConnectionProblems.trustedList(activity)
        val certsNow = ConnectionProblems.trustedThisTime().filter { h -> certs.none { it.host == h } }
        if (entries.isEmpty() && certs.isEmpty() && certsNow.isEmpty()) {
            AlertDialog.Builder(activity).setTitle(R.string.site_permissions).setMessage(R.string.perm_none).setPositiveButton(android.R.string.ok, null).show()
            return
        }
        val labels = entries.map { e ->
            val (origin, kindKey) = e.key.split('|', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
            val kind = Kind.entries.firstOrNull { it.key == kindKey }?.let { activity.getString(it.label) } ?: kindKey
            val state = activity.getString(if (e.value == ALLOW) R.string.perm_state_allowed else R.string.perm_state_blocked)
            "${Uri.parse(origin).host ?: origin}: $kind, $state"
        }
        val dateFormat = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM)
        val certLabels = certs.map { c ->
            val until = if (c.until > 0) activity.getString(R.string.cert_until, dateFormat.format(java.util.Date(c.until))) else activity.getString(R.string.cert_trusted)
            val seen = when {
                c.replaced -> activity.getString(R.string.cert_replaced)
                c.lastSeen > System.currentTimeMillis() - 60_000 -> activity.getString(R.string.cert_last_seen, activity.getString(R.string.cert_just_now))
                c.lastSeen > 0 -> activity.getString(R.string.cert_last_seen, android.text.format.DateUtils.getRelativeTimeSpanString(c.lastSeen, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS))
                else -> null
            }
            "${c.host}: ${activity.getString(R.string.cert_kind)}, $until" + (if (c.issuer.isNotBlank()) " (${c.issuer})" else "") + (seen?.let { "\n$it" } ?: "")
        } + certsNow.map { h -> "$h: ${activity.getString(R.string.cert_kind)}, ${activity.getString(R.string.cert_this_time)}" }
        val certHosts = certs.map { it.host } + certsNow
        val all = (labels + certLabels).toTypedArray()
        AlertDialog.Builder(activity)
            .setTitle(R.string.site_permissions)
            .setItems(all) { _, i ->
                if (i >= labels.size) {
                    val host = certHosts[i - labels.size]
                    AlertDialog.Builder(activity)
                        .setMessage(activity.getString(R.string.cert_forget, host))
                        .setPositiveButton(R.string.cert_forget_yes) { _, _ -> ConnectionProblems.forget(activity, host); onCertForgotten(); showList(onCertForgotten) }
                        .setNegativeButton(R.string.cancel, null)
                        .show()
                    return@setItems
                }
                AlertDialog.Builder(activity)
                    .setMessage(activity.getString(R.string.perm_forget, all[i]))
                    .setPositiveButton(R.string.perm_forget_yes) { _, _ ->
                        prefs.edit().remove(entries[i].key).apply()
                        // Forgetting notifications also ends the site's push subscription.
                        val (origin, kindKey) = entries[i].key.split('|', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
                        if (kindKey == Kind.NOTIFICATIONS.key) WebPush.unsubscribeOrigin(activity, origin)
                        showList(onCertForgotten)
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    /** The page's Notification.permission for [origin]: "granted", "denied" or "default". */
    fun notificationState(origin: String): String = when {
        !config.permissionAllowed(Kind.NOTIFICATIONS.key) -> "denied"
        prefs.getString(key(origin, Kind.NOTIFICATIONS), null) == DENY -> "denied"
        prefs.getString(key(origin, Kind.NOTIFICATIONS), null) == ALLOW || key(origin, Kind.NOTIFICATIONS) in thisTime -> "granted"
        else -> "default"
    }

    /** The site asks to send notifications (subscribing to push asks too). */
    fun askNotifications(origin: String, done: (Boolean) -> Unit) =
        decide(origin, listOf(Kind.NOTIFICATIONS)) { allowed -> done(Kind.NOTIFICATIONS in allowed) }

    private fun originOf(url: String): String = Uri.parse(url).let { "${it.scheme}://${it.authority}" }
    private fun key(origin: String, k: Kind) = "$origin|${k.key}"

    companion object {
        internal const val ALLOW = "allow"
        internal const val DENY = "deny"
        internal const val PREFS = "sitePermissions"
        private const val REQUEST_CODE = 42

        /** Forgets what was decided on [kind] for [origin], from outside the page (Wrappli's Notifications screen, "Stop"). */
        fun forget(ctx: android.content.Context, origin: String, kind: Kind) =
            ctx.getSharedPreferences(PREFS, Activity.MODE_PRIVATE).edit().remove("$origin|${kind.key}").apply()
    }
}
