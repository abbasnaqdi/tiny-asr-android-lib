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
    /** Persisted main-screen recognition language code ("auto" or a catalog code). */
    fun recognitionLanguage(): String = "auto"
    fun setRecognitionLanguage(code: String) {}

    /** Persisted voice-keyboard recognition language code ("auto" or a catalog code), null if unset. */
    fun keyboardLanguage(): String?
    fun setKeyboardLanguage(code: String)

    /** Persisted recognition settings (so low-CPU/beam/threads/mode/paragraphing survive restarts/updates). */
    fun recognitionSettings(): RecognitionSettings = RecognitionSettings()
    fun setRecognitionSettings(settings: RecognitionSettings) {}

    /** Main-screen optional translation settings. */
    fun translationEnabled(): Boolean = false
    fun setTranslationEnabled(enabled: Boolean) {}
    fun translationTarget(): String = "auto"
    fun setTranslationTarget(code: String) {}

    /** Keyboard translation settings. */
    fun keyboardTranslateEnabled(): Boolean = false
    fun setKeyboardTranslateEnabled(enabled: Boolean) {}
    fun keyboardTranslateTarget(): String? = null
    fun setKeyboardTranslateTarget(code: String?) {}

    /** Gboard-style top number row (default on). */
    fun keyboardNumberRow(): Boolean = true
    fun setKeyboardNumberRow(enabled: Boolean) {}

    /** Persisted typing layout for the keyboard ("english"/"persian"), null if not yet chosen. */
    fun keyboardLayout(): String? = null
    fun setKeyboardLayout(layout: String) {}

    /** Learned keyboard user-dictionary words (persisted locally for suggestions). */
    fun userDictionary(): Set<String> = emptySet()
    fun setUserDictionary(words: Set<String>) {}

    /** Automatically check and apply model updates on app launch (manual check is always available). */
    fun autoModelUpdates(): Boolean = true
    fun setAutoModelUpdates(enabled: Boolean) {}
    /** Persisted model-update channel ("stable"/"beta"). */
    fun updateChannel(): String = "stable"
    fun setUpdateChannel(channel: String) {}
}

/** Clipboard boundary (implemented with Android ClipboardManager). */
interface ClipboardWriter {
    fun copy(label: String, text: String): Boolean
    fun read(): String? = null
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
    fun modelUpdatesNotConfigured(): String = "Model updates are not configured"
    fun modelUpdatesBusy(): String = "Stop recording or transcription before checking for model updates"
    fun translationSameLanguage(): String = "Source and target languages must be different"
}
