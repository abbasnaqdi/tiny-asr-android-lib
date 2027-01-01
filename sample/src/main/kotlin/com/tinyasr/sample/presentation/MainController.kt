package com.tinyasr.sample.presentation

import com.tinyasr.android.AsrEvent
import com.tinyasr.android.Language
import com.tinyasr.android.LanguageInfo
import com.tinyasr.android.ListeningOptions
import com.tinyasr.android.ListeningSession
import com.tinyasr.android.ModelSource
import com.tinyasr.android.PrepareProgress
import com.tinyasr.android.RecognitionMode
import com.tinyasr.android.TinyAsrCatalog
import com.tinyasr.android.TinyAsrConfig
import com.tinyasr.android.TinyAsrException
import com.tinyasr.android.TranscriptionProgress
import com.tinyasr.android.TranslateConfig
import com.tinyasr.android.TranslateModelSource
import com.tinyasr.android.TranslateOptions
import com.tinyasr.android.Threading
import com.tinyasr.sample.domain.AppLanguage
import com.tinyasr.sample.domain.UpdateChannel
import com.tinyasr.sample.domain.manifestUrlForChannel
import com.tinyasr.sample.domain.AppPreferences
import com.tinyasr.sample.domain.AsrEngine
import com.tinyasr.sample.domain.AudioSource
import com.tinyasr.sample.domain.ClipboardWriter
import com.tinyasr.sample.domain.ModelRepository
import com.tinyasr.sample.domain.DownloadPhase
import com.tinyasr.sample.domain.ModelRepositoryException
import com.tinyasr.sample.domain.ModelUpdateCheck
import com.tinyasr.sample.domain.ModelUpdateInfo
import com.tinyasr.sample.domain.RecognitionSettings
import com.tinyasr.sample.domain.ThemeMode
import com.tinyasr.sample.domain.UiStrings
import com.tinyasr.sample.domain.TranslatorEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Presentation controller for the main screen (MVVM / unidirectional data flow).
 *
 * Pure Kotlin: Android concerns (Context, SharedPreferences, Clipboard, TinyAsr engine, Uri) are
 * injected through [ModelRepository], [AsrEngine], [AppPreferences], [ClipboardWriter] and
 * [UiStrings], so every state transition can be unit-tested with fakes.
 */
class MainController(
    private val repository: ModelRepository,
    private val modelSource: ModelSource,
    private val engineFactory: (TinyAsrConfig) -> AsrEngine,
    private val preferences: AppPreferences,
    private val clipboard: ClipboardWriter,
    private val strings: UiStrings,
    private val scope: CoroutineScope,
    private val translateModelSource: TranslateModelSource? = null,
    private val translatorFactory: (TranslateConfig) -> TranslatorEngine = { error("Translation engine not configured") },
    private val allowAutoModelUpdate: () -> Boolean = { true },
    private val manifestUrlFor: (UpdateChannel) -> String? = { manifestUrlForChannel(it) },
) {
    val catalog: TinyAsrCatalog get() = repository.catalog

    private val appLanguage = preferences.appLanguage()
    private val translateCatalog: com.tinyasr.android.TinyTranslateCatalog? get() = repository.translateCatalog
    private val initialRecognitionLanguage: Language = run {
        val code = preferences.recognitionLanguage()
        if (code.equals("auto", ignoreCase = true)) Language.AUTO
        else repository.catalog.findLanguage(code)?.let { Language.of(it.code) } ?: Language.AUTO
    }
    private val initialRecognitionInfo: LanguageInfo? =
        if (initialRecognitionLanguage == Language.AUTO) null else repository.catalog.findLanguage(initialRecognitionLanguage.code)
    private val initialTranslationTarget: Language = run {
        val code = preferences.translationTarget()
        if (code.equals("auto", ignoreCase = true)) Language.AUTO
        else translateCatalog?.language(code)?.let { Language.of(it.code) } ?: Language.AUTO
    }
    private val _state = MutableStateFlow(
        MainUiState(
            language = initialRecognitionLanguage,
            languageInfo = initialRecognitionInfo,
            themeMode = preferences.themeMode(),
            appLanguage = appLanguage,
            settings = preferences.recognitionSettings(),
            translationEnabled = preferences.translationEnabled(),
            translationTarget = initialTranslationTarget,
            translationLanguages = translateCatalog?.languages ?: emptyList(),
            keyboardNumberRow = preferences.keyboardNumberRow(),
            autoModelUpdates = preferences.autoModelUpdates(),
            updateChannel = UpdateChannel.fromCode(preferences.updateChannel()),
        )
    )
    val state: StateFlow<MainUiState> = _state.asStateFlow()

    private var engine: AsrEngine? = null
    private var progressJob: Job? = null
    private var cachedModelGeneration: Long = repository.modelGeneration()
    private var live: ListeningSession? = null
    private var liveJob: Job? = null
    private var prepareJob: Job? = null
    private var transcribeJob: Job? = null
    private var copyJob: Job? = null
    private var startJob: Job? = null
    private var translationJob: Job? = null
    private var updateJob: Job? = null
    private var copyTranslationJob: Job? = null
    private var translator: TranslatorEngine? = null
    private var lastResultLanguage: Language? = null
    private var disposed = false

    init {
        strings.setLanguage(appLanguage)
        refreshCache()
        engine = createEngine(_state.value)
        cachedModelGeneration = repository.modelGeneration()
        progressJob = scope.launch {
            repository.progress.collect { p ->
                if (p != null && (_state.value.preparation is PreparationUi.Preparing || _state.value.recording ||
                        _state.value.transcribingFile || _state.value.translating)) {
                    _state.update {
                        if (it.recording || it.transcribingFile || it.preparation is PreparationUi.Preparing) {
                            it.copy(preparation = PreparationUi.Preparing(
                                strings.downloading(p.assetId, p.bytesDownloaded, p.totalBytes),
                                p.fraction,
                            ))
                        } else it
                    }
                }
                if (p != null && _state.value.translating) {
                    _state.update { it.copy(translationProgress = p.fraction) }
                }
            }
        }
        maybeAutoUpdate()
    }

    private fun maybeAutoUpdate() {
        if (preferences.autoModelUpdates() && repository.updatesConfigured &&
            repository.cacheSizeBytes() > 0L && !isBusyForModelUpdate() && allowAutoModelUpdate()) {
            startModelUpdates(manual = false)
        }
    }

    private fun isBusyForModelUpdate(): Boolean {
        val s = _state.value
        return s.recording || s.transcribingFile || s.translating ||
            s.preparation is PreparationUi.Preparing || s.modelUpdate is ModelUpdateUi.Updating
    }

    /** Engine configuration is stable: per-call options (beam/lowCPU/paragraphing) are passed on each call. */
    private fun configFor(s: MainUiState): TinyAsrConfig = TinyAsrConfig(
        language = s.language,
        modelSource = modelSource,
        threads = s.settings.threading(),
        recognitionMode = RecognitionMode.Balanced,
        beamWidth = 0,
        lowCpuMode = false,
        paragraphing = true,
    )

    private fun createEngine(s: MainUiState): AsrEngine? = try {
        engineFactory(configFor(s))
    } catch (e: Throwable) {
        val msg = strings.error(e)
        _state.update { it.copy(preparation = PreparationUi.Failed(msg), error = UiError(msg)) }
        null
    }

    private fun refreshCache() {
        try {
            val packs = repository.installedPacks()
            _state.update {
                it.copy(
                    installedPacks = packs.toSet(),
                    cache = CacheInfo(packs.size, repository.cacheSizeBytes(), repository.installedAssetCount()),
                    installedModels = repository.installedModelInfos(),
                    packSizes = repository.catalog.packs.associate { p -> p.id to p.gzipBytes },
                )
            }
        } catch (_: Throwable) { }
    }

    private fun recreateEngine(keepPrepared: Boolean, prepare: Boolean) {
        val s = _state.value
        try { engine?.close() } catch (_: Throwable) { }
        engine = createEngine(s)
        cachedModelGeneration = repository.modelGeneration()
        if (!keepPrepared) _state.update { it.copy(preparation = PreparationUi.Idle) }
        if (prepare) startPrepare()
    }

    /** Drops warm engines/translator and restarts preparation when another repository updated shared models. */
    private fun invalidateIfModelsChanged() {
        val generation = repository.modelGeneration()
        if (generation == cachedModelGeneration) return
        cachedModelGeneration = generation
        cancelLive()
        cancelTranscribe()
        prepareJob?.cancel(); prepareJob = null
        copyJob?.cancel(); copyJob = null
        cancelTranslation()
        try { engine?.close() } catch (_: Throwable) { }
        engine = null
        try { translator?.close() } catch (_: Throwable) { }
        translator = null
        _state.update { it.copy(preparation = PreparationUi.Idle) }
        recreateEngine(keepPrepared = true, prepare = false)
    }

    private fun describePrepare(p: PrepareProgress?): Pair<String, Float?> = when (p) {
        is PrepareProgress.Loading -> strings.loading(p.language?.nativeName) to null
        is PrepareProgress.Ready -> strings.ready() to 1f
        null -> strings.preparing() to null
    }

    private fun startPrepare(): Job? {
        val eng = engine ?: return null
        prepareJob?.cancel()
        _state.update { it.copy(preparation = PreparationUi.Preparing(strings.preparing(), null), error = null) }
        val job = scope.launch {
            try {
                eng.prepare { p ->
                    val (text, fraction) = describePrepare(p)
                    _state.update { it.copy(preparation = PreparationUi.Preparing(text, fraction)) }
                }
                _state.update { it.copy(preparation = PreparationUi.Ready) }
                refreshCache()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val msg = strings.error(e)
                _state.update { it.copy(preparation = PreparationUi.Failed(msg), error = UiError(msg)) }
            }
        }
        prepareJob = job
        return job
    }

    private suspend fun ensurePrepared(): Boolean {
        if (_state.value.modelUpdate is ModelUpdateUi.Updating) return false
        invalidateIfModelsChanged()
        val eng = engine ?: return false
        prepareJob?.join()
        eng.awaitSessionClosed()
        if (eng.isPrepared && _state.value.preparation is PreparationUi.Ready) return true
        _state.update { it.copy(preparation = PreparationUi.Preparing(strings.preparing(), null), error = null) }
        return try {
            eng.prepare { p ->
                val (text, fraction) = describePrepare(p)
                _state.update { it.copy(preparation = PreparationUi.Preparing(text, fraction)) }
            }
            _state.update { it.copy(preparation = PreparationUi.Ready) }
            refreshCache()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val msg = strings.error(e)
            _state.update { it.copy(preparation = PreparationUi.Failed(msg), error = UiError(msg)) }
            false
        }
    }

    // ------------------------------------------------------------------ UI actions

    fun openLanguageSheet() { _state.update { it.copy(languageSheetOpen = true) } }
    fun closeLanguageSheet() { _state.update { it.copy(languageSheetOpen = false) } }
    fun openSettingsSheet() { _state.update { it.copy(settingsSheetOpen = true) } }
    fun closeSettingsSheet() { _state.update { it.copy(settingsSheetOpen = false) } }
    fun dismissError() {
        _state.update {
            it.copy(
                error = null,
                preparation = if (it.preparation is PreparationUi.Failed) PreparationUi.Idle else it.preparation,
            )
        }
    }

    fun dismissModelUpdateBanner() {
        _state.update {
            if (it.modelUpdate is ModelUpdateUi.Updated || it.modelUpdate is ModelUpdateUi.Failed) it.copy(modelUpdate = ModelUpdateUi.Idle)
            else it
        }
    }

    /** Switches the update feed (stable/beta), persists it and updates the repository manifest URL. */
    fun setUpdateChannel(channel: UpdateChannel) {
        if (_state.value.updateChannel == channel) return
        if (_state.value.modelUpdate is ModelUpdateUi.Updating || _state.value.recording || _state.value.transcribingFile) return
        preferences.setUpdateChannel(channel.code)
        updateJob?.cancel(); updateJob = null
        repository.setUpdateManifestUrl(manifestUrlFor(channel))
        _state.update { it.copy(updateChannel = channel, modelUpdate = ModelUpdateUi.Idle, error = null) }
        maybeAutoUpdate()
    }

    /** Deletes a single installed model asset after confirmation in Settings and refreshes cache/engines. */
    fun deleteInstalledAsset(assetId: String) {
        if (_state.value.modelUpdate is ModelUpdateUi.Updating || _state.value.recording || _state.value.transcribingFile) return
        cancelLive()
        cancelTranscribe()
        startJob?.cancel(); startJob = null
        prepareJob?.cancel(); prepareJob = null
        copyJob?.cancel(); copyJob = null
        copyTranslationJob?.cancel(); copyTranslationJob = null
        translationJob?.cancel(); translationJob = null
        try { translator?.close() } catch (_: Throwable) { }
        translator = null
        val deleted = try { repository.delete(assetId) } catch (e: Throwable) {
            _state.update { it.copy(error = UiError(strings.error(e))) }
            false
        }
        if (deleted) {
            try { engine?.close() } catch (_: Throwable) { }
            engine = null
            cachedModelGeneration = repository.modelGeneration()
            refreshCache()
            _state.update {
                it.copy(
                    preparation = PreparationUi.Idle,
                    translatedText = "",
                    translating = false,
                    translationProgress = null,
                    copiedTranslation = false,
                    modelUpdate = ModelUpdateUi.Idle,
                    error = null,
                )
            }
            recreateEngine(keepPrepared = true, prepare = false)
        }
    }
    fun retryPrepare() {
        if (_state.value.modelUpdate is ModelUpdateUi.Updating) return
        invalidateIfModelsChanged()
        startPrepare()
    }

    fun reportPermissionDenied() {
        _state.update { it.copy(error = UiError(strings.permissionDenied())) }
    }

    fun selectLanguage(language: Language) {
        if (_state.value.modelUpdate is ModelUpdateUi.Updating) return
        cancelLive()
        cancelTranscribe()
        startJob?.cancel(); startJob = null
        prepareJob?.cancel()
        copyJob?.cancel()
        cancelTranslation()
        val info = if (language == Language.AUTO) null else repository.catalog.findLanguage(language.code)
        preferences.setRecognitionLanguage(if (language == Language.AUTO) "auto" else language.code)
        _state.update {
            it.copy(
                language = language,
                languageInfo = info,
                detectedLanguage = null,
                languageSheetOpen = false,
                error = null,
                transcribingFile = false,
                fileProgress = null,
                translatedText = "",
                translating = false,
                translationProgress = null,
                copiedTranslation = false,
            )
        }
        lastResultLanguage = null
        recreateEngine(keepPrepared = false, prepare = true)
    }

    fun clearTranscript() {
        cancelLive()
        cancelTranscribe()
        copyJob?.cancel()
        copyTranslationJob?.cancel()
        cancelTranslationJobOnly()
        _state.update {
            it.copy(transcript = TranscriptUi(), copied = false, detectedLanguage = null, error = null,
                transcribingFile = false, fileProgress = null,
                translatedText = "", translating = false, translationProgress = null, copiedTranslation = false)
        }
    }

    fun copyTranscript() {
        val text = _state.value.transcript.display
        if (text.isBlank()) return
        if (!clipboard.copy(strings.transcriptLabel(), text)) return
        copyJob?.cancel()
        _state.update { it.copy(copied = true) }
        copyJob = scope.launch {
            delay(2_000)
            _state.update { it.copy(copied = false) }
        }
    }

    fun copyTranslation() {
        val text = _state.value.translatedText
        if (text.isBlank()) return
        if (!clipboard.copy(strings.transcriptLabel(), text)) return
        copyTranslationJob?.cancel()
        _state.update { it.copy(copiedTranslation = true) }
        copyTranslationJob = scope.launch {
            delay(2_000)
            _state.update { it.copy(copiedTranslation = false) }
        }
    }

    fun openTranslateLanguageSheet() {
        if (translateCatalog == null || _state.value.modelUpdate is ModelUpdateUi.Updating) return
        _state.update { it.copy(translateLanguageSheetOpen = true) }
    }

    fun closeTranslateLanguageSheet() {
        _state.update { it.copy(translateLanguageSheetOpen = false) }
    }

    fun selectTranslationTarget(language: Language) {
        if (_state.value.modelUpdate is ModelUpdateUi.Updating) return
        val canonical = if (language == Language.AUTO) Language.AUTO else {
            val info = translateCatalog?.resolve(language) ?: return
            Language.of(info.code)
        }
        preferences.setTranslationTarget(if (canonical == Language.AUTO) "auto" else canonical.code)
        _state.update { it.copy(translationTarget = canonical, translateLanguageSheetOpen = false, error = null) }
        retranslateCurrent()
    }

    fun setTranslationEnabled(enabled: Boolean) {
        if (_state.value.modelUpdate is ModelUpdateUi.Updating) return
        if (preferences.translationEnabled() == enabled && _state.value.translationEnabled == enabled) return
        preferences.setTranslationEnabled(enabled)
        if (!enabled) {
            cancelTranslationJobOnly()
            _state.update { it.copy(translationEnabled = false, resolvedTranslationTarget = null, translatedText = "", translating = false, translationProgress = null, copiedTranslation = false) }
        } else {
            _state.update { it.copy(translationEnabled = true) }
            retranslateCurrent()
        }
    }

    fun setKeyboardNumberRow(enabled: Boolean) {
        preferences.setKeyboardNumberRow(enabled)
        _state.update { it.copy(keyboardNumberRow = enabled) }
    }

    private fun cancelTranslationJobOnly() {
        translationJob?.cancel()
        translationJob = null
    }

    private fun cancelTranslation() {
        cancelTranslationJobOnly()
        copyTranslationJob?.cancel()
        copyTranslationJob = null
        _state.update { it.copy(translatedText = "", translating = false, translationProgress = null, copiedTranslation = false) }
    }

    private fun retranslateCurrent() {
        val s = _state.value
        if (s.modelUpdate is ModelUpdateUi.Updating) return
        val text = s.transcript.display
        if (!s.translationEnabled || text.isBlank() || s.recording || s.transcribingFile) {
            cancelTranslationJobOnly()
            _state.update { it.copy(translating = false, translationProgress = null) }
            return
        }
        val source = lastResultLanguage ?: if (s.language == Language.AUTO) s.detectedLanguage?.language else s.language
        if (source == null) return
        retranslateFinal(text, source)
    }

    internal fun resolveTranslationTargetFor(source: Language, configured: Language): Language {
        if (configured != Language.AUTO) return configured
        return when (source.code) {
            Language.PERSIAN.code -> Language.ENGLISH
            Language.ENGLISH.code -> Language.PERSIAN
            else -> Language.ENGLISH
        }
    }

    private fun retranslateFinal(text: String, source: Language) {
        cancelTranslationJobOnly()
        copyTranslationJob?.cancel()
        val s = _state.value
        if (!s.translationEnabled || text.isBlank()) {
            _state.update { it.copy(translatedText = "", translating = false, translationProgress = null, copiedTranslation = false) }
            return
        }
        val target = resolveTranslationTargetFor(source, s.translationTarget)
        if (source.code == target.code) {
            _state.update {
                it.copy(
                    resolvedTranslationTarget = target,
                    translatedText = "", translating = false, translationProgress = null, copiedTranslation = false,
                    error = UiError(strings.translationSameLanguage()),
                )
            }
            return
        }
        if (translateCatalog?.resolvePair(source, target) == null) {
            _state.update {
                it.copy(
                    resolvedTranslationTarget = target,
                    translatedText = "", translating = false, translationProgress = null, copiedTranslation = false,
                    error = UiError(strings.error(TinyAsrException.UnsupportedLanguage(source.code))),
                )
            }
            return
        }
        _state.update { it.copy(resolvedTranslationTarget = target, translating = true, translationProgress = null, translatedText = "", copiedTranslation = false, error = null) }
        translationJob = scope.launch {
            try {
                val tr = translator ?: translatorFactory(
                    TranslateConfig(
                        sourceLanguage = source,
                        targetLanguage = target,
                        modelSource = translateModelSource ?: emptyTranslateSource,
                        threads = Threading.Auto,
                    )
                ).also { translator = it }
                tr.switchPair(source, target)
                val out = tr.translate(text, TranslateOptions(beamWidth = 4))
                if (disposed) return@launch
                _state.update { it.copy(translatedText = out, translating = false, translationProgress = null, copiedTranslation = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.update {
                    it.copy(translating = false, translationProgress = null, translatedText = "", copiedTranslation = false, error = UiError(strings.error(e)))
                }
            }
        }
    }

    private val emptyTranslateSource = object : TranslateModelSource {
        override suspend fun resolve(source: Language, target: Language): com.tinyasr.android.TranslateFiles? = null
    }

    // ------------------------------------------------------------------ model updates

    fun checkForModelUpdates() = startModelUpdates(manual = true)

    private fun startModelUpdates(manual: Boolean) {
        if (disposed) return
        if (!repository.updatesConfigured) {
            if (manual) _state.update { it.copy(modelUpdate = ModelUpdateUi.Failed(strings.modelUpdatesNotConfigured())) }
            return
        }
        if (updateJob?.isActive == true) return
        if (isBusyForModelUpdate()) {
            if (manual) _state.update { it.copy(modelUpdate = ModelUpdateUi.Failed(strings.modelUpdatesBusy())) }
            return
        }
        updateJob = scope.launch { runModelUpdatesFlow() }
    }

    fun setAutoModelUpdates(enabled: Boolean) {
        if (preferences.autoModelUpdates() == enabled && _state.value.autoModelUpdates == enabled) return
        preferences.setAutoModelUpdates(enabled)
        _state.update { it.copy(autoModelUpdates = enabled) }
        if (!enabled) {
            if (_state.value.modelUpdate is ModelUpdateUi.Checking) {
                updateJob?.cancel()
                updateJob = null
                _state.update { it.copy(modelUpdate = ModelUpdateUi.Idle) }
            }
            return
        }
        if (repository.updatesConfigured && repository.cacheSizeBytes() > 0L && updateJob?.isActive != true &&
            !isBusyForModelUpdate() && allowAutoModelUpdate()) {
            startModelUpdates(manual = false)
        }
    }

    private suspend fun runModelUpdatesFlow() {
        if (disposed) return
        _state.update { it.copy(modelUpdate = ModelUpdateUi.Checking) }
        val check = try {
            repository.checkModelUpdates()
        } catch (e: CancellationException) {
            _state.update { if (it.modelUpdate is ModelUpdateUi.Checking) it.copy(modelUpdate = ModelUpdateUi.Idle) else it }
            throw e
        } catch (e: Throwable) {
            _state.update { it.copy(modelUpdate = ModelUpdateUi.Failed(strings.error(e))) }
            return
        }
        when (check) {
            is ModelUpdateCheck.UpToDate -> {
                refreshCache()
                _state.update { it.copy(modelUpdate = ModelUpdateUi.UpToDate) }
            }
            is ModelUpdateCheck.Available -> {
                if (isBusyForModelUpdate()) {
                    // The user started recording/transcribing while the check was in flight; keep the
                    // available plan visible and let the user apply it when idle instead of cancelling work.
                    _state.update { it.copy(modelUpdate = ModelUpdateUi.Available(check.updates.size, check.totalBytes)) }
                    return
                }
                _state.update { it.copy(modelUpdate = ModelUpdateUi.Available(check.updates.size, check.totalBytes)) }
                applyModelUpdatesFlow(check.updates)
            }
        }
    }

    private suspend fun applyModelUpdatesFlow(updates: List<ModelUpdateInfo>) {
        val wasPreparing = _state.value.preparation is PreparationUi.Preparing
        val wasPrepared = _state.value.preparation == PreparationUi.Ready
        cancelLive()
        cancelTranscribe()
        prepareJob?.cancel(); prepareJob = null
        startJob?.cancel(); startJob = null
        copyJob?.cancel(); copyJob = null
        cancelTranslation()
        try { engine?.close() } catch (_: Throwable) { }
        engine = null
        try { translator?.close() } catch (_: Throwable) { }
        translator = null
        refreshCache()
        _state.update {
            it.copy(
                modelUpdate = ModelUpdateUi.Updating(null, 0, updates.size),
                preparation = PreparationUi.Idle,
                error = null,
            )
        }
        var cancelled = false
        try {
            val applied = repository.applyModelUpdates(updates) { p ->
                val completed = p.assetIndex + if (p.phase == DownloadPhase.DONE) 1 else 0
                _state.update { it.copy(modelUpdate = ModelUpdateUi.Updating(p, completed, p.totalAssets)) }
            }
            refreshCache()
            _state.update { it.copy(modelUpdate = ModelUpdateUi.Updated(applied)) }
        } catch (e: CancellationException) {
            cancelled = true
            refreshCache()
            throw e
        } catch (e: Throwable) {
            refreshCache()
            _state.update { it.copy(modelUpdate = ModelUpdateUi.Failed(strings.error(e))) }
        } finally {
            if (!cancelled && !disposed) {
                cachedModelGeneration = repository.modelGeneration()
                recreateEngine(keepPrepared = true, prepare = false)
                if (wasPrepared || wasPreparing) startPrepare()
                if (_state.value.translationEnabled && _state.value.transcript.display.isNotBlank()) {
                    retranslateCurrent()
                }
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        preferences.setThemeMode(mode)
        _state.update { it.copy(themeMode = mode) }
    }

    fun toggleTheme(currentlyDark: Boolean) {
        setThemeMode(if (currentlyDark) ThemeMode.Light else ThemeMode.Dark)
    }

    fun setAppLanguage(language: AppLanguage) {
        if (_state.value.appLanguage == language) return
        preferences.setAppLanguage(language)
        strings.setLanguage(language)
        _state.update {
            it.copy(
                appLanguage = language,
                error = null,
                preparation = if (it.preparation is PreparationUi.Failed) PreparationUi.Idle else it.preparation,
                modelUpdate = if (it.modelUpdate is ModelUpdateUi.Failed) ModelUpdateUi.Idle else it.modelUpdate,
            )
        }
    }

    fun onRecordClick() {
        if (_state.value.recording) {
            stopRecording()
            return
        }
        if (_state.value.transcribingFile || _state.value.modelUpdate is ModelUpdateUi.Updating ||
            live != null || startJob?.isActive == true) return
        invalidateIfModelsChanged()
        cancelTranslation()
        startJob = scope.launch {
            try {
                if (!ensurePrepared()) return@launch
                val eng = engine ?: return@launch
                val session = eng.startListening(_state.value.settings.listeningOptions())
                live = session
                copyJob?.cancel()
                _state.update {
                    it.copy(recording = true, transcript = TranscriptUi(), copied = false,
                        detectedLanguage = null, error = null, translatedText = "", translating = false, translationProgress = null, copiedTranslation = false)
                }
                liveJob?.cancel()
                liveJob = scope.launch { collectLive(session) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.update { it.copy(error = UiError(strings.error(e))) }
            }
        }
    }

    private fun stopRecording() {
        val session = live ?: return
        _state.update { it.copy(recording = false) }
        scope.launch {
            try {
                session.stop()
                liveJob?.join()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.update { it.copy(error = UiError(strings.error(e))) }
            }
        }
    }

    private suspend fun collectLive(session: ListeningSession) {
        try {
            session.events.collect { ev ->
                when (ev) {
                    is AsrEvent.Partial -> _state.update {
                        it.copy(transcript = TranscriptUi(committed = it.transcript.committed, partial = ev.text, isFinal = false), copied = false)
                    }
                    is AsrEvent.Commit -> _state.update {
                        it.copy(transcript = TranscriptUi(committed = ev.text, partial = "", isFinal = false), copied = false)
                    }
                    is AsrEvent.Replace -> _state.update {
                        it.copy(transcript = TranscriptUi(committed = ev.text, partial = "", isFinal = false), copied = false)
                    }
                    is AsrEvent.LanguageDetected -> _state.update { it.copy(detectedLanguage = ev.language) }
                    is AsrEvent.LanguageChanged -> _state.update { it.copy(languageInfo = ev.language) }
                    is AsrEvent.ModelPreparing -> {
                        val (text, fraction) = describePrepare(ev.progress)
                        _state.update {
                            it.copy(preparation = if (ev.progress is PrepareProgress.Ready) PreparationUi.Ready else PreparationUi.Preparing(text, fraction))
                        }
                    }
                    is AsrEvent.EndOfTurn -> Unit
                    is AsrEvent.Completed -> {
                        lastResultLanguage = ev.result.language.language
                        _state.update {
                            it.copy(
                                transcript = TranscriptUi(committed = ev.result.text, partial = "", isFinal = true),
                                detectedLanguage = if (it.language == Language.AUTO) ev.result.language else it.detectedLanguage,
                                languageInfo = if (it.language == Language.AUTO) it.languageInfo else repository.catalog.findLanguage(ev.result.language.code) ?: it.languageInfo,
                                preparation = PreparationUi.Ready,
                                copied = false,
                                recording = false,
                                translatedText = "",
                            )
                        }
                        retranslateFinal(ev.result.text, ev.result.language.language)
                    }
                    is AsrEvent.Error -> _state.update {
                        it.copy(
                            error = UiError(strings.error(ev.error)),
                            recording = false,
                            preparation = if (it.preparation is PreparationUi.Preparing) PreparationUi.Idle else it.preparation,
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            _state.update { it.copy(error = UiError(e.message ?: strings.liveFailed())) }
        } finally {
            if (live === session) {
                live = null
                _state.update {
                    it.copy(recording = false,
                        preparation = if (it.preparation is PreparationUi.Preparing) PreparationUi.Ready else it.preparation)
                }
            }
        }
    }

    fun onFilePicked(source: AudioSource) {
        if (_state.value.modelUpdate is ModelUpdateUi.Updating) return
        invalidateIfModelsChanged()
        cancelLive()
        startJob?.cancel(); startJob = null
        transcribeJob?.cancel()
        copyJob?.cancel()
        copyTranslationJob?.cancel(); copyTranslationJob = null
        cancelTranslation()
        _state.update {
            it.copy(
                transcribingFile = true,
                fileProgress = 0f,
                transcript = TranscriptUi(),
                copied = false,
                detectedLanguage = null,
                error = null,
                languageSheetOpen = false,
                settingsSheetOpen = false,
                translatedText = "",
                translating = false,
                translationProgress = null,
                copiedTranslation = false,
            )
        }
        transcribeJob = scope.launch {
            try {
                if (!ensurePrepared()) {
                    _state.update { it.copy(transcribingFile = false, fileProgress = null) }
                    return@launch
                }
                val eng = engine ?: run {
                    _state.update { it.copy(transcribingFile = false, fileProgress = null) }
                    return@launch
                }
                val res = eng.transcribe(source, _state.value.settings.transcribeOptions()) { p: TranscriptionProgress ->
                    _state.update { it.copy(fileProgress = p.fraction) }
                }
                lastResultLanguage = res.language.language
                _state.update {
                    it.copy(
                        transcribingFile = false,
                        fileProgress = null,
                        transcript = TranscriptUi(committed = res.text, partial = "", isFinal = true),
                        copied = false,
                        languageInfo = if (it.language == Language.AUTO) it.languageInfo else repository.catalog.findLanguage(res.language.code) ?: it.languageInfo,
                        detectedLanguage = if (it.language == Language.AUTO) res.language else it.detectedLanguage,
                        preparation = PreparationUi.Ready,
                        translatedText = "",
                    )
                }
                if (!_state.value.recording) retranslateFinal(res.text, res.language.language)
                refreshCache()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.update { it.copy(transcribingFile = false, fileProgress = null, error = UiError(strings.error(e))) }
            }
        }
    }

    private fun cancelTranscribe() {
        transcribeJob?.cancel()
        transcribeJob = null
        _state.update { it.copy(transcribingFile = false, fileProgress = null) }
    }

    private fun cancelLive() {
        val session = live
        live = null
        if (session != null) {
            try { session.cancel() } catch (_: Throwable) { }
        }
        liveJob?.cancel()
        liveJob = null
        _state.update { it.copy(recording = false) }
    }

    private fun updateSetting(transform: (RecognitionSettings) -> RecognitionSettings) {
        val s = _state.value
        if (s.recording || s.transcribingFile || s.modelUpdate is ModelUpdateUi.Updating) return
        val next = transform(s.settings)
        if (next == s.settings) return
        val threadsChanged = next.threads != s.settings.threads
        preferences.setRecognitionSettings(next)
        _state.update { it.copy(settings = next) }
        if (threadsChanged) {
            // Thread count is baked into native model loading; rebuild lazily without starting a visible prepare.
            cancelLive()
            startJob?.cancel(); startJob = null
            prepareJob?.cancel()
            recreateEngine(keepPrepared = false, prepare = false)
        }
    }

    fun setParagraphing(value: Boolean) = updateSetting { it.withParagraphing(value) }
    fun setLowCpu(value: Boolean) = updateSetting { it.withLowCpu(value) }
    fun setBeam(value: Int) = updateSetting { it.withBeamWidth(value) }
    fun setThreads(value: Int) = updateSetting { it.withThreads(value) }
    fun setRecognitionMode(value: RecognitionMode) = updateSetting { it.withRecognitionMode(value) }

    fun clearModels() {
        cancelLive()
        cancelTranscribe()
        updateJob?.cancel(); updateJob = null
        prepareJob?.cancel(); prepareJob = null
        startJob?.cancel(); startJob = null
        copyJob?.cancel(); copyJob = null
        copyTranslationJob?.cancel(); copyTranslationJob = null
        translationJob?.cancel(); translationJob = null
        try { engine?.close() } catch (_: Throwable) { }
        engine = null
        try { translator?.close() } catch (_: Throwable) { }
        translator = null
        lastResultLanguage = null
        var clearError: Throwable? = null
        try { repository.clearAll() } catch (e: Throwable) { clearError = e }
        cachedModelGeneration = repository.modelGeneration()
        refreshCache()
        _state.update {
            it.copy(
                preparation = PreparationUi.Idle,
                error = clearError?.let { e -> UiError(strings.error(e)) },
                translatedText = "",
                translating = false,
                translationProgress = null,
                copiedTranslation = false,
                modelUpdate = ModelUpdateUi.Idle,
                transcribingFile = false,
                fileProgress = null,
            )
        }
        recreateEngine(keepPrepared = true, prepare = false)
    }

    /** Releases engine/jobs; called when the ViewModel is cleared. */
    fun dispose() {
        if (disposed) return
        disposed = true
        cancelLive()
        progressJob?.cancel(); progressJob = null
        transcribeJob?.cancel()
        prepareJob?.cancel()
        copyJob?.cancel()
        copyTranslationJob?.cancel()
        translationJob?.cancel()
        updateJob?.cancel(); updateJob = null
        startJob?.cancel()
        try { translator?.close() } catch (_: Throwable) { }
        translator = null
        try { engine?.close() } catch (_: Throwable) { }
        engine = null
    }
}
