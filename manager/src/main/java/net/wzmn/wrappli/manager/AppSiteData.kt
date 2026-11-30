package net.wzmn.wrappli.manager

import android.content.Context
import android.net.Uri
import android.os.Bundle

/**
 * What an app keeps itself (what was allowed for each site, trusted certificates, text size and
 * zoom), read and changed through the app's own provider, which answers only Wrappli. Blocking:
 * call off the main thread.
 */
object AppSiteData {
    class Permission(val key: String, val origin: String, val kind: String, val allowed: Boolean)
    class Cert(val host: String, val until: Long, val issuer: String, val lastSeen: Long, val replaced: Boolean, val thisTimeOnly: Boolean)
    class Data(val permissions: List<Permission>, val certs: List<Cert>, val textZoom: Int, val forceZoom: Boolean)

    private fun call(ctx: Context, pkg: String, method: String, arg: String? = null, extras: Bundle? = null): Bundle? =
        runCatching { ctx.contentResolver.call(Uri.parse("content://$pkg.sitedata"), method, arg, extras) }.getOrNull()

    fun load(ctx: Context, pkg: String): Data? {
        val b = call(ctx, pkg, "list") ?: return null
        val perms = b.getStringArrayList("permissions").orEmpty().mapNotNull { line ->
            val p = line.split('|')
            if (p.size < 3) null else Permission("${p[0]}|${p[1]}", p[0], p[1], p[2] == "allow")
        }
        val certs = b.getStringArrayList("certs").orEmpty().mapNotNull { line ->
            val p = line.split('|')
            if (p.size < 5) null else Cert(p[0], p[1].toLongOrNull() ?: 0, p[2], p[3].toLongOrNull() ?: 0, p[4] == "1", false)
        }
        val now = b.getStringArrayList("certsThisTime").orEmpty().filter { h -> certs.none { it.host == h } }
            .map { Cert(it, 0, "", 0, false, true) }
        return Data(perms, certs + now, b.getInt("textZoom", 100), b.getBoolean("forceZoom", true))
    }

    fun forgetPermission(ctx: Context, pkg: String, key: String) = call(ctx, pkg, "forgetPermission", key) != null
    fun setPermission(ctx: Context, pkg: String, key: String, allow: Boolean) =
        call(ctx, pkg, "setPermission", key, Bundle().apply { putBoolean("allow", allow) }) != null
    fun forgetCert(ctx: Context, pkg: String, host: String) = call(ctx, pkg, "forgetCert", host) != null
    fun setText(ctx: Context, pkg: String, textZoom: Int? = null, forceZoom: Boolean? = null) =
        call(ctx, pkg, "setText", extras = Bundle().apply {
            textZoom?.let { putInt("textZoom", it) }
            forceZoom?.let { putBoolean("forceZoom", it) }
        }) != null
}
