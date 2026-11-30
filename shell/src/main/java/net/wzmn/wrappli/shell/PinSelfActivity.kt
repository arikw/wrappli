package net.wzmn.wrappli.shell

import android.app.Activity
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Icon
import android.widget.Toast

/**
 * "Add to home screen" in Wrappli's settings for this app: asks the launcher for a home screen
 * icon of this app, then closes. Android asks the user. Exported: all it can do is offer this
 * app's own icon, which the user still has to accept.
 *
 * Asked by the app itself, the icon belongs to it, not to Wrappli (whose icons carry its mark),
 * and goes away with the app.
 */
class PinSelfActivity : Activity() {
    private var asked = false

    // Android takes the request only from an app on screen: after the window is shown.
    override fun onResume() {
        super.onResume()
        if (asked) return
        asked = true
        if (!request()) Toast.makeText(this, R.string.pin_unsupported, Toast.LENGTH_LONG).show()
        finish()
    }

    private fun request(): Boolean {
        val sm = getSystemService(ShortcutManager::class.java) ?: return false
        if (!sm.isRequestPinShortcutSupported) return false
        val launch = packageManager.getLaunchIntentForPackage(packageName) ?: return false
        val b = ShortcutInfo.Builder(this, "home")
            .setShortLabel(applicationInfo.loadLabel(packageManager))
            .setIntent(launch.setAction(Intent.ACTION_MAIN))
        icon()?.let(b::setIcon)
        return runCatching { sm.requestPinShortcut(b.build(), null) }.getOrDefault(false)
    }

    /**
     * The launcher icon as a bitmap: an icon given as a resource is looked up by name in the
     * app's resource table, which keeps the template's package name, and is not found.
     */
    private fun icon(): Icon? = runCatching {
        val d = packageManager.getApplicationIcon(packageName)
        if (d is AdaptiveIconDrawable) {
            val size = (108 * resources.displayMetrics.density).toInt()
            val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            d.background?.apply { setBounds(0, 0, size, size); draw(c) }
            d.foreground?.apply { setBounds(0, 0, size, size); draw(c) }
            Icon.createWithAdaptiveBitmap(out)
        } else {
            val size = (48 * resources.displayMetrics.density).toInt()
            val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            d.setBounds(0, 0, size, size); d.draw(Canvas(out))
            Icon.createWithBitmap(out)
        }
    }.getOrNull()
}
