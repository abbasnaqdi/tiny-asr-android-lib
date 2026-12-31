package com.tinyasr.sample.domain

enum class ThemeMode { System, Light, Dark }

enum class AppLanguage(val code: String) {
    English("en"),
    Persian("fa");

    companion object {
        fun fromCode(code: String?): AppLanguage = entries.firstOrNull { it.code == code } ?: English
    }
}

/** Persistence boundary for app appearance/interface preferences (implemented with SharedPreferences). */
interface AppPreferences {
    fun themeMode(): ThemeMode
    fun setThemeMode(mode: ThemeMode)
    fun appLanguage(): AppLanguage
    fun setAppLanguage(language: AppLanguage)
    /** Persisted voice-keyboard recognition language code ("auto" or a catalog code), null if unset. */
    fun keyboardLanguage(): String?
    fun setKeyboardLanguage(code: String)
}

/** Clipboard boundary (implemented with Android ClipboardManager). */
interface ClipboardWriter {
    fun copy(label: String, text: String): Boolean
}

/** Localized UI strings needed by the controller; implemented with Android resources. */
interface UiStrings {
    fun setLanguage(language: AppLanguage)
    fun preparing(): String
    fun loading(languageName: String?): String
    fun ready(): String
    fun downloading(assetId: String, downloadedBytes: Long, totalBytes: Long): String
    fun error(throwable: Throwable): String
    fun permissionDenied(): String
    fun preparationFailed(): String
    fun liveFailed(): String
    fun transcriptionFailed(): String
    fun transcriptLabel(): String
}
