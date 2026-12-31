package com.tinyasr.sample

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

enum class ThemeMode { System, Light, Dark }

enum class AppLanguage(val code: String) {
    English("en"),
    Persian("fa");

    companion object {
        fun fromCode(code: String?): AppLanguage = entries.firstOrNull { it.code == code } ?: English
    }
}

/** Small SharedPreferences wrapper for sample-app appearance/interface preferences. */
object AppPrefs {
    private const val FILE = "tinyasr_sample_prefs"
    private const val KEY_LANGUAGE = "app_language"
    private const val KEY_THEME = "theme_mode"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun appLanguage(context: Context): AppLanguage =
        AppLanguage.fromCode(prefs(context).getString(KEY_LANGUAGE, null))

    fun setAppLanguage(context: Context, language: AppLanguage) {
        prefs(context).edit().putString(KEY_LANGUAGE, language.code).apply()
    }

    fun themeMode(context: Context): ThemeMode =
        runCatching { ThemeMode.valueOf(prefs(context).getString(KEY_THEME, ThemeMode.System.name) ?: ThemeMode.System.name) }
            .getOrDefault(ThemeMode.System)

    fun setThemeMode(context: Context, mode: ThemeMode) {
        prefs(context).edit().putString(KEY_THEME, mode.name).apply()
    }

    fun clear(context: Context) {
        prefs(context).edit().clear().apply()
    }
}

/** Returns a Context whose resources/configuration use [language] (also updates layout direction). */
fun Context.withAppLocale(language: AppLanguage, setDefault: Boolean = true): Context {
    val locale = Locale.forLanguageTag(language.code)
    if (setDefault) Locale.setDefault(locale)
    val config = Configuration(resources.configuration)
    config.setLocale(locale)
    config.setLayoutDirection(locale)
    return createConfigurationContext(config)
}
