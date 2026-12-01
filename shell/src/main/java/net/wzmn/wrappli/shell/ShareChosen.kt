package net.wzmn.wrappli.shell

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Told by Android's share sheet which app the page was shared to. The menu's Share row then
 * offers that app as a quick button, as Chromium browsers do.
 */
class ShareChosen : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val chosen = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_CHOSEN_COMPONENT, ComponentName::class.java)
        } else {
            @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_CHOSEN_COMPONENT)
        } ?: return
        context.getSharedPreferences("wrappli", Context.MODE_PRIVATE).edit().putString(KEY, chosen.flattenToString()).apply()
    }

    companion object {
        const val KEY = "lastShareTarget"
    }
}
