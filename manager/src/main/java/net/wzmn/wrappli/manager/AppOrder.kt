package net.wzmn.wrappli.manager

import android.content.Context

/**
 * The order of the apps on Wrappli's main screen, as the user arranged it (long press and drag).
 * Apps not arranged yet (new ones) come after, by name.
 */
object AppOrder {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun get(ctx: Context): List<String> = prefs(ctx).getString("appOrder", null)?.split(',')?.filter { it.isNotEmpty() }.orEmpty()

    fun set(ctx: Context, packages: List<String>) {
        prefs(ctx).edit().putString("appOrder", packages.joinToString(",")).apply()
    }

    fun <T> sort(ctx: Context, items: List<T>, pkg: (T) -> String): List<T> {
        val at = get(ctx).withIndex().associate { (i, p) -> p to i }
        return items.sortedWith(compareBy<T> { at[pkg(it)] ?: Int.MAX_VALUE })
    }
}
