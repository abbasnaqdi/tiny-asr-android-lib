package com.tinyasr.sample

import com.tinyasr.android.Language
import com.tinyasr.android.LanguageInfo
import com.tinyasr.android.RecognitionMode

data class UiError(val message: String)

data class CacheInfo(val installedPacks: Int = 0, val bytes: Long = 0) {
    companion object { val EMPTY = CacheInfo() }
}

data class SettingsUi(
    val paragraphing: Boolean = true,
    val lowCpu: Boolean = false,
    val beamWidth: Int = 0,
    val threads: Int = 0,
    val recognitionMode: RecognitionMode = RecognitionMode.Balanced,
)

sealed interface PreparationUi {
    data object Idle : PreparationUi
    data class Preparing(val text: String, val fraction: Float? = null) : PreparationUi
    data object Ready : PreparationUi
    data class Failed(val message: String) : PreparationUi
}

data class TranscriptUi(
    val committed: String = "",
    val partial: String = "",
    val isFinal: Boolean = false,
) {
    val isEmpty: Boolean get() = committed.isBlank() && partial.isBlank()
    val display: String get() = joinTranscript(committed, partial)
}

internal fun joinTranscript(committed: String, partial: String): String {
    if (committed.isEmpty()) return partial
    if (partial.isEmpty()) return committed
    val last = committed.last()
    val first = partial.first()
    return if (last.isWhitespace() || first.isWhitespace()) committed + partial else "$committed $partial"
}

data class SampleUiState(
    val language: Language = Language.AUTO,
    val languageInfo: LanguageInfo? = null,
    val detectedLanguage: LanguageInfo? = null,
    val preparation: PreparationUi = PreparationUi.Idle,
    val recording: Boolean = false,
    val transcribingFile: Boolean = false,
    val fileProgress: Float? = null,
    val transcript: TranscriptUi = TranscriptUi(),
    val error: UiError? = null,
    val settings: SettingsUi = SettingsUi(),
    val cache: CacheInfo = CacheInfo.EMPTY,
    val installedPacks: Set<String> = emptySet(),
    val packSizes: Map<String, Long> = emptyMap(),
    val languageSheetOpen: Boolean = false,
    val settingsSheetOpen: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.System,
    val appLanguage: AppLanguage = AppLanguage.English,
    val copied: Boolean = false,
)

class SampleActions(
    val onLanguageClick: () -> Unit = {},
    val onSettingsClick: () -> Unit = {},
    val onToggleTheme: (Boolean) -> Unit = {},
    val onOpenFile: () -> Unit = {},
    val onRecordClick: () -> Unit = {},
    val onCopyTranscript: () -> Unit = {},
    val onShareTranscript: () -> Unit = {},
    val onClearTranscript: () -> Unit = {},
    val onDismissError: () -> Unit = {},
    val onRetryPrepare: () -> Unit = {},
    val onSelectLanguage: (Language) -> Unit = {},
    val onDismissLanguageSheet: () -> Unit = {},
    val onDismissSettings: () -> Unit = {},
    val onToggleParagraphing: (Boolean) -> Unit = {},
    val onToggleLowCpu: (Boolean) -> Unit = {},
    val onSetBeam: (Int) -> Unit = {},
    val onSetThreads: (Int) -> Unit = {},
    val onSetRecognitionMode: (RecognitionMode) -> Unit = {},
    val onSetThemeMode: (ThemeMode) -> Unit = {},
    val onSetAppLanguage: (AppLanguage) -> Unit = {},
    val onOpenGithub: () -> Unit = {},
    val onClearModels: () -> Unit = {},
)
