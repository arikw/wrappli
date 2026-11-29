package net.wzmn.wrappli.shell

import android.app.Activity
import android.app.ActivityOptions
import android.app.AlertDialog
import android.app.PendingIntent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import kotlin.concurrent.thread

/**
 * Updates of this app offered by the manager: a rebuild from a newer template, or the site's new
 * name or icon. The manager is asked on every resume (one quick call). With a header the menu
 * shows "Update app" and a dot; without one, a pop-up asks once per run.
 *
 * Updating goes through the manager: it hands back a one-time intent for its small update window,
 * which builds and installs the new version. Android closes this app while it is replaced; the
 * manager then opens it again on the same page.
 */
class AppUpdates(
    private val activity: Activity,
    private val config: ShellConfig,
    private val link: ManagerLink,
    /** Shows or hides the update item and dot in the header; null without a header. */
    private val showInHeader: ((Boolean) -> Unit)?,
    private val currentUrl: () -> String?,
) {
    class Info(val kind: String, val newLabel: String?, val newIcon: Boolean, val id: String)

    private val prefs = activity.getSharedPreferences("wrappli", Activity.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    var current: Info? = null
        private set
    private var askedThisRun = false
    private var dialog: AlertDialog? = null

    fun check() {
        if (config.managerPackage == null) return
        thread(name = "wrappli-update-check") {
            val b = link.call("status")
            val info = b?.getString("kind")?.let { kind ->
                Info(kind, b.getString("newLabel"), b.getBoolean("newIcon"), b.getString("id").orEmpty())
            }
            main.post { onStatus(info) }
        }
    }

    private fun onStatus(info: Info?) {
        if (activity.isFinishing || activity.isDestroyed) return
        current = info
        showInHeader?.invoke(info != null)
        if (info == null || showInHeader != null || askedThisRun || dialog?.isShowing == true) return
        // Without a header there is no menu: ask, unless this very update was ignored before.
        if (info.kind == KIND_TEMPLATE && prefs.getString(KEY_IGNORED_TEMPLATE, null) == info.id) return
        askedThisRun = true
        dialog = AlertDialog.Builder(activity)
            .setTitle(R.string.update_available_title)
            .setMessage(describe(info))
            .setPositiveButton(R.string.update) { _, _ -> start() }
            .setNegativeButton(R.string.ignore) { _, _ -> ignore(info) }
            .show()
    }

    /** "Update app" in the header menu: confirm first. */
    fun confirmFromMenu() {
        val info = current ?: return
        val b = AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.update_title, config.name))
            .setMessage(describe(info))
            .setPositiveButton(R.string.update) { _, _ -> start() }
            .setNegativeButton(R.string.cancel, null)
        if (info.kind == KIND_SITE) b.setNeutralButton(R.string.ignore) { _, _ -> ignore(info) }
        dialog = b.show()
    }

    private fun describe(info: Info): String {
        val what = when {
            info.kind == KIND_TEMPLATE -> activity.getString(R.string.update_template)
            info.newLabel != null && info.newIcon -> activity.getString(R.string.update_site_name_icon, info.newLabel)
            info.newLabel != null -> activity.getString(R.string.update_site_name, info.newLabel)
            info.newIcon -> activity.getString(R.string.update_site_icon)
            else -> activity.getString(R.string.update_site_other)
        }
        return what + "\n\n" + activity.getString(R.string.update_restart)
    }

    private fun ignore(info: Info) {
        if (info.kind == KIND_TEMPLATE) {
            prefs.edit().putString(KEY_IGNORED_TEMPLATE, info.id).apply()
        } else {
            thread(name = "wrappli-update-ignore") { link.call("ignore"); main.post { check() } }
        }
        current = null
        showInHeader?.invoke(false)
    }

    private fun start() {
        val url = currentUrl()?.takeIf { it.startsWith("https://") }
        thread(name = "wrappli-update") {
            val b = link.call("prepareUpdate", Bundle().apply { putString("url", url) })
            val pi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                b?.getParcelable("intent", PendingIntent::class.java)
            } else {
                @Suppress("DEPRECATION") b?.getParcelable("intent")
            }
            main.post { launch(pi) }
        }
    }

    private fun launch(pi: PendingIntent?) {
        try {
            if (pi == null) throw PendingIntent.CanceledException()
            // The intent was made by the manager, which is in the background; let it open its
            // window because this app, on screen, is the one sending it.
            val options = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ActivityOptions.makeBasic().apply {
                    @Suppress("DEPRECATION")
                    setPendingIntentBackgroundActivityStartMode(
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE
                        else ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED,
                    )
                }.toBundle()
            } else null
            pi.send(activity, 0, null, null, null, null, options)
        } catch (_: PendingIntent.CanceledException) {
            Toast.makeText(activity, R.string.update_failed, Toast.LENGTH_LONG).show()
        }
    }

    fun close() { dialog?.dismiss() }

    companion object {
        const val KIND_TEMPLATE = "template"
        const val KIND_SITE = "site"
        private const val KEY_IGNORED_TEMPLATE = "ignoredTemplateUpdate"
    }
}
