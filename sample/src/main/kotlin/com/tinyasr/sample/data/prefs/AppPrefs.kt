package com.tinyasr.sample.data.prefs

import android.content.Context
import com.tinyasr.android.RecognitionMode
import com.tinyasr.sample.domain.AppLanguage
import com.tinyasr.sample.domain.AppPreferences
import com.tinyasr.sample.domain.RecognitionSettings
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

    override fun recognitionLanguage(): String = prefs.getString(KEY_RECOGNITION_LANGUAGE, "auto") ?: "auto"

    override fun setRecognitionLanguage(code: String) {
        prefs.edit().putString(KEY_RECOGNITION_LANGUAGE, code).apply()
    }

    override fun keyboardLanguage(): String? = prefs.getString(KEY_KEYBOARD_LANGUAGE, null)

    override fun setKeyboardLanguage(code: String) {
        prefs.edit().putString(KEY_KEYBOARD_LANGUAGE, code).apply()
    }

    override fun recognitionSettings(): RecognitionSettings {
        val beam = prefs.getInt(KEY_REC_BEAM, 0).coerceIn(0, 8)
        val threads = prefs.getInt(KEY_REC_THREADS, 0).coerceIn(0, 8)
        val mode = runCatching { RecognitionMode.valueOf(prefs.getString(KEY_REC_MODE, RecognitionMode.Balanced.name) ?: RecognitionMode.Balanced.name) }
            .getOrDefault(RecognitionMode.Balanced)
        return RecognitionSettings(
            paragraphing = prefs.getBoolean(KEY_REC_PARAGRAPHING, true),
            lowCpu = prefs.getBoolean(KEY_REC_LOW_CPU, false),
            beamWidth = beam,
            threads = threads,
            recognitionMode = mode,
        )
    }

    override fun setRecognitionSettings(settings: RecognitionSettings) {
        prefs.edit()
            .putBoolean(KEY_REC_PARAGRAPHING, settings.paragraphing)
            .putBoolean(KEY_REC_LOW_CPU, settings.lowCpu)
            .putInt(KEY_REC_BEAM, settings.beamWidth.coerceIn(0, 8))
            .putInt(KEY_REC_THREADS, settings.threads.coerceIn(0, 8))
            .putString(KEY_REC_MODE, settings.recognitionMode.name)
            .apply()
    }

    override fun translationEnabled(): Boolean = prefs.getBoolean(KEY_TRANSLATE_ENABLED, false)

    override fun setTranslationEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_TRANSLATE_ENABLED, enabled).apply()
    }

    override fun translationTarget(): String = prefs.getString(KEY_TRANSLATE_TARGET, "auto") ?: "auto"

    override fun setTranslationTarget(code: String) {
        prefs.edit().putString(KEY_TRANSLATE_TARGET, code).apply()
    }

    override fun keyboardTranslateEnabled(): Boolean = prefs.getBoolean(KEY_KB_TRANSLATE_ENABLED, false)

    override fun setKeyboardTranslateEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_KB_TRANSLATE_ENABLED, enabled).apply()
    }

    override fun keyboardTranslateTarget(): String? = prefs.getString(KEY_KB_TRANSLATE_TARGET, null)

    override fun setKeyboardTranslateTarget(code: String?) {
        prefs.edit().apply {
            if (code == null) remove(KEY_KB_TRANSLATE_TARGET) else putString(KEY_KB_TRANSLATE_TARGET, code)
        }.apply()
    }

    override fun keyboardNumberRow(): Boolean = prefs.getBoolean(KEY_KB_NUMBER_ROW, true)

    override fun setKeyboardNumberRow(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_KB_NUMBER_ROW, enabled).apply()
    }

    override fun autoModelUpdates(): Boolean = prefs.getBoolean(KEY_AUTO_MODEL_UPDATES, true)

    override fun setAutoModelUpdates(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_MODEL_UPDATES, enabled).apply()
    }

    override fun updateChannel(): String = prefs.getString(KEY_UPDATE_CHANNEL, "stable") ?: "stable"

    override fun setUpdateChannel(channel: String) {
        prefs.edit().putString(KEY_UPDATE_CHANNEL, channel).apply()
    }

    override fun keyboardLayout(): String? = prefs.getString(KEY_KB_LAYOUT, null)
    override fun setKeyboardLayout(layout: String) {
        prefs.edit().putString(KEY_KB_LAYOUT, layout).apply()
    }

    override fun userDictionary(): Set<String> =
        prefs.getStringSet(KEY_KB_USER_DICT, emptySet())?.toSet() ?: emptySet()

    override fun setUserDictionary(words: Set<String>) {
        prefs.edit().putStringSet(KEY_KB_USER_DICT, words.toSet()).apply()
    }

    companion object {
        private const val FILE = "tinyasr_sample_prefs"
        private const val KEY_LANGUAGE = "app_language"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_RECOGNITION_LANGUAGE = "recognition_language"
        private const val KEY_KEYBOARD_LANGUAGE = "keyboard_language"
        private const val KEY_REC_PARAGRAPHING = "rec_paragraphing"
        private const val KEY_REC_LOW_CPU = "rec_low_cpu"
        private const val KEY_REC_BEAM = "rec_beam"
        private const val KEY_REC_THREADS = "rec_threads"
        private const val KEY_REC_MODE = "rec_mode"
        private const val KEY_TRANSLATE_ENABLED = "translate_enabled"
        private const val KEY_TRANSLATE_TARGET = "translate_target"
        private const val KEY_KB_TRANSLATE_ENABLED = "keyboard_translate_enabled"
        private const val KEY_KB_TRANSLATE_TARGET = "keyboard_translate_target"
        private const val KEY_KB_NUMBER_ROW = "keyboard_number_row"
        private const val KEY_KB_LAYOUT = "keyboard_typing_layout"
        private const val KEY_KB_USER_DICT = "keyboard_user_dictionary"
        private const val KEY_AUTO_MODEL_UPDATES = "auto_model_updates"
        private const val KEY_UPDATE_CHANNEL = "update_channel"

        fun clear(context: Context) {
            context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().clear().apply()
        }
    }

}
