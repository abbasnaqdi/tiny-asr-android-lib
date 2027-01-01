package com.tinyasr.sample.ui

import android.app.Application
import android.content.Context
import android.content.ClipData
import android.content.ClipboardManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.tinyasr.android.RecognitionMode
import com.tinyasr.android.TinyAsr
import com.tinyasr.android.TinyTranslate
import com.tinyasr.android.create
import com.tinyasr.sample.data.AndroidClipboard
import com.tinyasr.sample.data.model.BETA_UPDATE_MANIFEST_URL
import com.tinyasr.sample.data.model.DEFAULT_UPDATE_MANIFEST_URL
import com.tinyasr.sample.data.model.HttpManifestFetcher
import com.tinyasr.sample.data.model.ModelUpdateScheduler
import com.tinyasr.sample.data.model.ManifestFetcher
import com.tinyasr.sample.data.model.ModelRepositoryFactory
import com.tinyasr.sample.data.model.RepositoryModelSource
import com.tinyasr.sample.data.prefs.AppPrefs
import com.tinyasr.sample.domain.AppLanguage
import com.tinyasr.sample.domain.AudioSource
import com.tinyasr.sample.domain.ClipboardWriter
import com.tinyasr.sample.domain.ThemeMode
import com.tinyasr.sample.domain.UpdateChannel
import com.tinyasr.sample.domain.TinyAsrEngineAdapter
import com.tinyasr.sample.domain.TinyTranslateEngineAdapter
import com.tinyasr.sample.presentation.MainActions
import com.tinyasr.sample.presentation.MainController
import com.tinyasr.sample.presentation.MainUiState
import kotlinx.coroutines.flow.StateFlow
import java.io.File

class MainViewModelFactory(
    private val app: Application,
    private val modelDirectory: File? = null,
    private val updateManifestUrl: String? = DEFAULT_UPDATE_MANIFEST_URL,
    private val manifestFetcher: ManifestFetcher? = HttpManifestFetcher(),
    private val allowAutoUpdate: (() -> Boolean)? = null,
    private val betaUpdateManifestUrl: String? = BETA_UPDATE_MANIFEST_URL,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
        MainViewModel(app, modelDirectory, updateManifestUrl, manifestFetcher, allowAutoUpdate, betaUpdateManifestUrl) as T
}

/**
 * Android ViewModel bridge: wires the Android-specific implementations into the pure
 * [MainController] and exposes its state and actions to Compose.
 */
class MainViewModel(
    application: Application,
    modelDirectory: File? = null,
    updateManifestUrl: String? = DEFAULT_UPDATE_MANIFEST_URL,
    manifestFetcher: ManifestFetcher? = HttpManifestFetcher(),
    allowAutoUpdate: (() -> Boolean)? = null,
    betaUpdateManifestUrl: String? = BETA_UPDATE_MANIFEST_URL,
) : AndroidViewModel(application) {
    private val app = application.applicationContext
    private val prefs = AppPrefs(app)
    private val savedChannel = UpdateChannel.fromCode(prefs.updateChannel())
    private val initialManifestUrl: String? = when {
        updateManifestUrl == null -> null
        savedChannel == UpdateChannel.Beta -> betaUpdateManifestUrl
        else -> updateManifestUrl
    }
    private val productionUpdateConfig: Boolean =
        manifestFetcher is HttpManifestFetcher &&
            (updateManifestUrl == DEFAULT_UPDATE_MANIFEST_URL || updateManifestUrl == BETA_UPDATE_MANIFEST_URL)
    private val repository = ModelRepositoryFactory.create(app, modelDirectory, initialManifestUrl, manifestFetcher)
    private val controller = MainController(
        repository = repository,
        modelSource = RepositoryModelSource(repository),
        engineFactory = { config -> TinyAsrEngineAdapter(TinyAsr.create(app, config)) },
        preferences = prefs,
        clipboard = AndroidClipboard(app),
        strings = AndroidUiStrings(app, prefs.appLanguage()),
        scope = viewModelScope,
        translateModelSource = RepositoryModelSource(repository),
        translatorFactory = { config -> TinyTranslateEngineAdapter(TinyTranslate.create(app, config)) },
        allowAutoModelUpdate = allowAutoUpdate ?: { isUnmeteredNetwork(app) },
        manifestUrlFor = { channel ->
            when {
                updateManifestUrl == null -> null
                channel == UpdateChannel.Beta -> betaUpdateManifestUrl
                else -> updateManifestUrl
            }
        },
    )

    init {
        if (productionUpdateConfig && prefs.autoModelUpdates()) {
            try { ModelUpdateScheduler.schedule(app) } catch (_: Throwable) { }
        }
    }

    val state: StateFlow<MainUiState> = controller.state

    fun openLanguageSheet() = controller.openLanguageSheet()
    fun closeLanguageSheet() = controller.closeLanguageSheet()
    fun openSettingsSheet() = controller.openSettingsSheet()
    fun closeSettingsSheet() = controller.closeSettingsSheet()
    fun dismissError() = controller.dismissError()
    fun retryPrepare() = controller.retryPrepare()
    fun reportPermissionDenied() = controller.reportPermissionDenied()
    fun selectLanguage(language: com.tinyasr.android.Language) = controller.selectLanguage(language)
    fun clearTranscript() = controller.clearTranscript()
    fun copyTranscript() = controller.copyTranscript()
    fun onRecordClick() = controller.onRecordClick()
    fun onFilePicked(uri: Uri) = controller.onFilePicked(AudioSource.Content(uri))
    fun onFilePicked(file: File) = controller.onFilePicked(AudioSource.LocalFile(file))
    fun setThemeMode(mode: ThemeMode) = controller.setThemeMode(mode)
    fun toggleTheme(currentlyDark: Boolean) = controller.toggleTheme(currentlyDark)
    fun setAppLanguage(language: AppLanguage) = controller.setAppLanguage(language)
    fun setParagraphing(value: Boolean) = controller.setParagraphing(value)
    fun setLowCpu(value: Boolean) = controller.setLowCpu(value)
    fun setBeam(value: Int) = controller.setBeam(value)
    fun setThreads(value: Int) = controller.setThreads(value)
    fun setRecognitionMode(value: RecognitionMode) = controller.setRecognitionMode(value)
    fun setTranslationEnabled(value: Boolean) = controller.setTranslationEnabled(value)
    fun openTranslateLanguageSheet() = controller.openTranslateLanguageSheet()
    fun closeTranslateLanguageSheet() = controller.closeTranslateLanguageSheet()
    fun selectTranslationTarget(language: com.tinyasr.android.Language) = controller.selectTranslationTarget(language)
    fun copyTranslation() = controller.copyTranslation()
    fun setKeyboardNumberRow(value: Boolean) = controller.setKeyboardNumberRow(value)
    fun checkForModelUpdates() = controller.checkForModelUpdates()
    fun setAutoModelUpdates(value: Boolean) {
        controller.setAutoModelUpdates(value)
        if (!productionUpdateConfig) return
        try {
            if (value && prefs.autoModelUpdates()) ModelUpdateScheduler.schedule(app) else ModelUpdateScheduler.cancel(app)
        } catch (_: Throwable) { }
    }

    fun setUpdateChannel(channel: UpdateChannel) {
        controller.setUpdateChannel(channel)
        if (productionUpdateConfig && prefs.autoModelUpdates()) {
            try { ModelUpdateScheduler.schedule(app) } catch (_: Throwable) { }
        }
    }

    fun deleteInstalledAsset(assetId: String) = controller.deleteInstalledAsset(assetId)
    fun clearModels() = controller.clearModels()
    fun dismissModelUpdateBanner() = controller.dismissModelUpdateBanner()

    private companion object {
        fun isUnmeteredNetwork(context: Context): Boolean {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        }
    }

    override fun onCleared() {
        controller.dispose()
        super.onCleared()
    }
}

/** Builds the action record passed to the main screen. */
fun buildActions(vm: MainViewModel, context: android.content.Context, onToggleTheme: (Boolean) -> Unit, onOpenFile: () -> Unit, onRecord: () -> Unit, onShare: () -> Unit, onAppLanguage: (AppLanguage) -> Unit, onEnableKeyboard: () -> Unit, onPickKeyboard: () -> Unit, onToggleAutoModelUpdates: ((Boolean) -> Unit)? = null): MainActions {
    val activity = context as? android.app.Activity
    return MainActions(
        onLanguageClick = vm::openLanguageSheet,
        onSettingsClick = vm::openSettingsSheet,
        onToggleTheme = onToggleTheme,
        onOpenFile = onOpenFile,
        onRecordClick = onRecord,
        onCopyTranscript = vm::copyTranscript,
        onShareTranscript = onShare,
        onClearTranscript = vm::clearTranscript,
        onDismissError = vm::dismissError,
        onRetryPrepare = vm::retryPrepare,
        onSelectLanguage = vm::selectLanguage,
        onDismissLanguageSheet = vm::closeLanguageSheet,
        onDismissSettings = vm::closeSettingsSheet,
        onToggleParagraphing = vm::setParagraphing,
        onToggleLowCpu = vm::setLowCpu,
        onSetBeam = vm::setBeam,
        onSetThreads = vm::setThreads,
        onSetRecognitionMode = vm::setRecognitionMode,
        onSetThemeMode = vm::setThemeMode,
        onSetAppLanguage = { language -> onAppLanguage(language); activity?.recreate() },
        onOpenGithub = { openUrl(context, "https://github.com/abbasnaqdi") },
        onClearModels = vm::clearModels,
        onEnableKeyboard = onEnableKeyboard,
        onPickKeyboard = onPickKeyboard,
        onToggleTranslation = vm::setTranslationEnabled,
        onTranslationTargetClick = vm::openTranslateLanguageSheet,
        onDismissTranslateLanguageSheet = vm::closeTranslateLanguageSheet,
        onSelectTranslationTarget = vm::selectTranslationTarget,
        onCopyTranslation = vm::copyTranslation,
        onToggleKeyboardNumberRow = vm::setKeyboardNumberRow,
        onCheckModelUpdates = vm::checkForModelUpdates,
        onToggleAutoModelUpdates = onToggleAutoModelUpdates ?: vm::setAutoModelUpdates,
        onDismissModelUpdateBanner = vm::dismissModelUpdateBanner,
        onSetUpdateChannel = vm::setUpdateChannel,
        onDeleteInstalledAsset = vm::deleteInstalledAsset,
    )
}

private fun openUrl(context: android.content.Context, url: String) {
    try {
        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: android.content.ActivityNotFoundException) { }
}
