package net.wzmn.wrappli.shell

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.Icon
import kotlin.math.abs
import kotlin.math.max

/**
 * The small icon of the app's notifications, made from its own launcher icon: Android draws a
 * notification's small icon from its alpha only, so the logo is cut out of the icon where it differs
 * from the icon's background (Telegram's white plane on blue). An icon that gives no clear shape
 * (a photo, a plain square) keeps the generic bell. Made once per run.
 */
internal object NotificationIcon {
    private var cached: Icon? = null
    private var made = false

    /** The app's accent color for the notification (the icon's background), or null. */
    var color: Int? = null
        private set

    fun get(ctx: Context): Icon {
        if (!made) {
            made = true
            cached = runCatching { make(ctx) }.getOrNull()
        }
        return cached ?: Icon.createWithResource(ctx, R.drawable.ic_notification)
    }

    private fun make(ctx: Context): Icon? {
        val res = ctx.resources
        val opts = BitmapFactory.Options().apply { inScaled = false }
        val bg = BitmapFactory.decodeResource(res, R.drawable.ic_launcher_background, opts) ?: return null
        val back = bg.getPixel(bg.width / 2, bg.height / 2)
        bg.recycle()
        color = back
        val fg = BitmapFactory.decodeResource(res, R.drawable.ic_launcher_foreground, opts) ?: return null
        // The adaptive icon's visible part is the middle 72 of its 108 units.
        val crop = fg.width * 18 / 108
        val src = Bitmap.createBitmap(fg, crop, crop, fg.width - 2 * crop, fg.height - 2 * crop)
        val size = 96
        val small = Bitmap.createScaledBitmap(src, size, size, true)
        val px = IntArray(size * size)
        small.getPixels(px, 0, size, 0, 0, size, size)
        val out = IntArray(px.size)
        var ink = 0
        for (i in px.indices) {
            val p = px[i]
            val a = Color.alpha(p)
            if (a < 40) continue
            val d = max(abs(Color.red(p) - Color.red(back)), max(abs(Color.green(p) - Color.green(back)), abs(Color.blue(p) - Color.blue(back))))
            if (d < 60) continue
            out[i] = Color.argb(a, 255, 255, 255)
            ink++
        }
        // No shape (nothing differs) or no outline (everything differs: a photo filling the icon).
        val share = ink.toFloat() / px.size
        if (share < 0.03f || share > 0.6f) return null
        return Icon.createWithBitmap(Bitmap.createBitmap(out, size, size, Bitmap.Config.ARGB_8888))
    }
}
