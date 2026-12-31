package com.tinyasr.sample.data.prefs

import android.content.Context
import com.tinyasr.sample.domain.AppLanguage
import com.tinyasr.sample.domain.AppPreferences
import com.tinyasr.sample.domain.ThemeMode

/** SharedPreferences-backed [AppPreferences]. */
class AppPrefs(context: Context) : AppPreferences {
    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    override fun themeMode(): ThemeMode =
        runCatching { ThemeMode.valueOf(prefs.getString(KEY_THEME, ThemeMode.System.name) ?: ThemeMode.System.name) }
            .getOrDefault(ThemeMode.System)

    override fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME, mode.name).apply()
    }

    override fun appLanguage(): AppLanguage = AppLanguage.fromCode(prefs.getString(KEY_LANGUAGE, null))

    override fun setAppLanguage(language: AppLanguage) {
        prefs.edit().putString(KEY_LANGUAGE, language.code).apply()
    }

    override fun keyboardLanguage(): String? = prefs.getString(KEY_KEYBOARD_LANGUAGE, null)

    override fun setKeyboardLanguage(code: String) {
        prefs.edit().putString(KEY_KEYBOARD_LANGUAGE, code).apply()
    }

    companion object {
        private const val FILE = "tinyasr_sample_prefs"
        private const val KEY_LANGUAGE = "app_language"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_KEYBOARD_LANGUAGE = "keyboard_language"

        fun clear(context: Context) {
            context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().clear().apply()
        }
    }
}
