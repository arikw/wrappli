package net.wzmn.wrappli.manager

import android.content.Context

/**
 * How much each app is used, for the order of the home screen widget: every app tells Wrappli
 * when it comes to the front (its update check), and Wrappli counts that, at most once in 30
 * minutes. Older use counts less (half of it after two weeks), so the order follows what is used
 * now. Kept only on the phone, in Wrappli's own settings; nothing else reads it.
 */
object AppUsage {
    private const val PREFS = "usage"
    private const val GAP_MS = 30 * 60_000L
    private const val HALF_LIFE_MS = 14 * 24 * 3_600_000.0

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun opened(ctx: Context, pkg: String) {
        val p = prefs(ctx)
        val now = System.currentTimeMillis()
        val last = p.getLong("t:$pkg", 0)
        if (now - last < GAP_MS) return
        val score = score(p.getFloat("s:$pkg", 0f).toDouble(), last, now) + 1
        p.edit().putFloat("s:$pkg", score.toFloat()).putLong("t:$pkg", now).apply()
        AppsWidget.refresh(ctx)
    }

    /** The apps' use now: higher is used more (0 = never opened since this was counted). */
    fun scores(ctx: Context): Map<String, Double> {
        val p = prefs(ctx)
        val now = System.currentTimeMillis()
        return p.all.keys.filter { it.startsWith("s:") }.associate { k ->
            val pkg = k.removePrefix("s:")
            pkg to score(p.getFloat(k, 0f).toDouble(), p.getLong("t:$pkg", now), now)
        }
    }

    private fun score(s: Double, since: Long, now: Long) =
        if (since == 0L) s else s * Math.pow(0.5, (now - since) / HALF_LIFE_MS)

    fun forget(ctx: Context, pkg: String) {
        prefs(ctx).edit().remove("s:$pkg").remove("t:$pkg").apply()
    }
}
