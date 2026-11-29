package net.wzmn.wrappli.manager

import android.content.Context
import android.content.Intent
import android.net.Uri

object AppLauncher {
    /** Opens [pkg] again, on [url] when that page is on the app's own site, else on its start page. */
    fun reopen(ctx: Context, pkg: String, startUrl: String, url: String?) {
        val u = url?.let(Uri::parse)
        val sameSite = u != null && u.scheme == "https" && u.host.equals(Uri.parse(startUrl).host, ignoreCase = true)
        val launch = ctx.packageManager.getLaunchIntentForPackage(pkg)
        val intent = if (sameSite) Intent(Intent.ACTION_VIEW, u).setPackage(pkg) else launch
        try {
            intent?.let { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        } catch (_: Exception) {
            launch?.let { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }
}
