package com.tinyasr.sample.presentation

import com.tinyasr.android.Language
import com.tinyasr.android.LanguageInfo
import com.tinyasr.android.TranslateLanguageInfo
import com.tinyasr.sample.domain.AppLanguage
import com.tinyasr.sample.domain.InstalledModelInfo
import com.tinyasr.sample.domain.ModelUpdateProgress
import com.tinyasr.sample.domain.UpdateChannel
import com.tinyasr.sample.domain.RecognitionSettings
import com.tinyasr.sample.domain.ThemeMode
import com.tinyasr.sample.domain.Transcript

data class UiError(val message: String)

data class CacheInfo(val installedPacks: Int = 0, val bytes: Long = 0, val installedAssets: Int = 0) {
    companion object { val EMPTY = CacheInfo() }
}

sealed interface ModelUpdateUi {
    data object Idle : ModelUpdateUi
    data object Checking : ModelUpdateUi
    data class Available(val count: Int, val totalBytes: Long) : ModelUpdateUi
    data class Updating(val progress: ModelUpdateProgress?, val completedAssets: Int, val totalAssets: Int) : ModelUpdateUi
    data object UpToDate : ModelUpdateUi
    data class Updated(val count: Int) : ModelUpdateUi
    data class Failed(val message: String) : ModelUpdateUi
}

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
    val display: String get() = Transcript.join(committed, partial)
}

data class MainUiState(
    val language: Language = Language.AUTO,
    val languageInfo: LanguageInfo? = null,
    val detectedLanguage: LanguageInfo? = null,
    val preparation: PreparationUi = PreparationUi.Idle,
    val recording: Boolean = false,
    val transcribingFile: Boolean = false,
    val fileProgress: Float? = null,
    val transcript: TranscriptUi = TranscriptUi(),
    val error: UiError? = null,
    val settings: RecognitionSettings = RecognitionSettings(),
    val cache: CacheInfo = CacheInfo.EMPTY,
    val installedPacks: Set<String> = emptySet(),
    val installedModels: List<InstalledModelInfo> = emptyList(),
    val packSizes: Map<String, Long> = emptyMap(),
    val languageSheetOpen: Boolean = false,
    val settingsSheetOpen: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.System,
    val appLanguage: AppLanguage = AppLanguage.English,
    val copied: Boolean = false,
    // Optional on-device translation (TinyTranslate)
    val translatedText: String = "",
    val translating: Boolean = false,
    val translationProgress: Float? = null,
    val translationEnabled: Boolean = false,
    val translationTarget: Language = Language.ENGLISH,
    val resolvedTranslationTarget: Language? = null,
    val translationLanguages: List<TranslateLanguageInfo> = emptyList(),
    val translateLanguageSheetOpen: Boolean = false,
    val copiedTranslation: Boolean = false,
    val keyboardNumberRow: Boolean = true,
    // Model updates (remote manifest; installed speech + translation packs)
    val autoModelUpdates: Boolean = true,
    val updateChannel: UpdateChannel = UpdateChannel.Stable,
    val modelUpdate: ModelUpdateUi = ModelUpdateUi.Idle,
)

class MainActions(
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
    val onSetRecognitionMode: (com.tinyasr.android.RecognitionMode) -> Unit = {},
    val onSetThemeMode: (ThemeMode) -> Unit = {},
    val onSetAppLanguage: (AppLanguage) -> Unit = {},
    val onOpenGithub: () -> Unit = {},
    val onClearModels: () -> Unit = {},
    val onEnableKeyboard: () -> Unit = {},
    val onPickKeyboard: () -> Unit = {},
    val onToggleTranslation: (Boolean) -> Unit = {},
    val onTranslationTargetClick: () -> Unit = {},
    val onDismissTranslateLanguageSheet: () -> Unit = {},
    val onSelectTranslationTarget: (Language) -> Unit = {},
    val onCopyTranslation: () -> Unit = {},
    val onToggleKeyboardNumberRow: (Boolean) -> Unit = {},
    val onCheckModelUpdates: () -> Unit = {},
    val onToggleAutoModelUpdates: (Boolean) -> Unit = {},
    val onDismissModelUpdateBanner: () -> Unit = {},
    val onSetUpdateChannel: (UpdateChannel) -> Unit = {},
    val onDeleteInstalledAsset: (String) -> Unit = {},
)
