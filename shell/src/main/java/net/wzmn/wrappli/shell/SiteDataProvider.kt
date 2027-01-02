package net.wzmn.wrappli.shell

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import java.util.concurrent.atomic.AtomicInteger

/**
 * What this app keeps itself, for Wrappli's settings screen: what was allowed for each site, the
 * certificates trusted, text size and zoom. Only Wrappli may call (the manager named in the
 * config, signed with the certificate recorded there); everyone else gets nothing.
 *
 * Methods: "list"; "forgetPermission" (arg "origin|kind"); "setPermission" (arg "origin|kind",
 * extras "allow"); "forgetCert" (arg host);
 * "setText" (extras "textZoom", "forceZoom").
 */
class SiteDataProvider : ContentProvider() {
    /** Android makes providers before anything else of the app runs: the way out is set before the first connection. */
    override fun onCreate(): Boolean {
        context?.let { ctx -> runCatching { NetRoute.follow(ShellConfig.load(ctx).route) } }
        return true
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val ctx = context ?: return null
        if (!fromManager()) return null
        val perms = ctx.getSharedPreferences(SitePermissions.PREFS, android.content.Context.MODE_PRIVATE)
        return when (method) {
            "list" -> Bundle().apply {
                putStringArrayList("permissions", ArrayList(perms.all.entries
                    .filter { it.value == SitePermissions.ALLOW || it.value == SitePermissions.DENY }
                    .map { "${it.key}|${it.value}" }.sorted()))
                putStringArrayList("certs", ArrayList(ConnectionProblems.trustedList(ctx).map { t ->
                    listOf(t.host, t.until, t.issuer.replace('|', '/'), t.lastSeen, if (t.replaced) 1 else 0).joinToString("|")
                }))
                putStringArrayList("certsThisTime", ArrayList(ConnectionProblems.trustedThisTime()))
                putInt("textZoom", TextAndZoom.textZoom(ctx))
                putBoolean("forceZoom", TextAndZoom.forceZoom(ctx))
            }
            "forgetPermission" -> {
                val key = arg ?: return null
                perms.edit().remove(key).apply()
                val (origin, kind) = key.split('|', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
                if (kind == SitePermissions.Kind.NOTIFICATIONS.key) WebPush.unsubscribeOrigin(ctx, origin)
                changes.incrementAndGet()
                Bundle()
            }
            "setPermission" -> {
                val key = arg?.takeIf { it.contains('|') } ?: return null
                if (extras?.containsKey("allow") != true) return null
                val allow = extras.getBoolean("allow")
                perms.edit().putString(key, if (allow) SitePermissions.ALLOW else SitePermissions.DENY).apply()
                val (origin, kind) = key.split('|', limit = 2).let { it[0] to it[1] }
                // Blocked: a subscription it has ends now.
                if (!allow && kind == SitePermissions.Kind.NOTIFICATIONS.key) WebPush.unsubscribeOrigin(ctx, origin)
                changes.incrementAndGet()
                Bundle()
            }
            "forgetCert" -> {
                ConnectionProblems.forget(ctx, arg ?: return null)
                changes.incrementAndGet()
                Bundle()
            }
            "setText" -> {
                TextAndZoom.set(
                    ctx,
                    extras?.takeIf { it.containsKey("textZoom") }?.getInt("textZoom"),
                    extras?.takeIf { it.containsKey("forceZoom") }?.getBoolean("forceZoom"),
                )
                changes.incrementAndGet()
                Bundle()
            }
            else -> null
        }
    }

    private fun fromManager(): Boolean {
        val ctx = context ?: return false
        val uid = Binder.getCallingUid()
        val token = Binder.clearCallingIdentity()
        return try {
            val config = ShellConfig.load(ctx)
            val manager = config.managerPackage ?: return false
            val hex = config.managerCertSha256 ?: return false
            if (ctx.packageManager.getPackagesForUid(uid)?.contains(manager) != true) return false
            val cert = ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
            ctx.packageManager.hasSigningCertificate(manager, cert, PackageManager.CERT_INPUT_SHA256)
        } catch (_: Exception) {
            false
        } finally {
            Binder.restoreCallingIdentity(token)
        }
    }

    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0

    companion object {
        /** Grows with each change made from Wrappli: the screen takes them when it comes back. */
        val changes = AtomicInteger()
    }
}
