package net.wzmn.wrappli.shell

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/**
 * The app's language as chosen in Wrappli ([ShellConfig.language], "" = like the phone).
 *
 * On Android 13+ it becomes Android's per-app language, but only when Wrappli's choice changes:
 * a language picked afterwards in Android's own settings for this app stays. Before Android 13
 * each screen is given it in attachBaseContext ([wrap]).
 */
object AppLanguage {
    private const val KEY_APPLIED = "languageApplied"

    /** On Android 13+: hands a changed choice to Android. @return true if the screen is being made again. */
    fun apply(activity: Activity, config: ShellConfig): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        val prefs = activity.getSharedPreferences("wrappli", Context.MODE_PRIVATE)
        if (prefs.getString(KEY_APPLIED, null) == config.language) return false
        // Nothing chosen in Wrappli, and none applied before: leave Android's own choice alone.
        if (config.language.isEmpty() && !prefs.contains(KEY_APPLIED)) return false
        prefs.edit().putString(KEY_APPLIED, config.language).apply()
        val lm = activity.getSystemService(LocaleManager::class.java) ?: return false
        val wanted = if (config.language.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(config.language)
        if (lm.applicationLocales.toLanguageTags() == wanted.toLanguageTags()) return false
        lm.applicationLocales = wanted
        return true
    }

    /** Before Android 13: the screen's resources in the chosen language. */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
        val tag = runCatching { ShellConfig.load(base).language }.getOrDefault("")
        if (tag.isEmpty()) return base
        val c = Configuration(base.resources.configuration)
        c.setLocales(LocaleList(Locale.forLanguageTag(tag)))
        // Left unset, so it follows the phone: copied, the screen kept the light or dark look it was opened in.
        c.uiMode = 0
        return base.createConfigurationContext(c)
    }
}
