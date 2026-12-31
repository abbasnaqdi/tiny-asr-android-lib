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
import com.tinyasr.sample.domain.AppPreferences
import com.tinyasr.sample.domain.AsrEngine
import com.tinyasr.sample.domain.AudioSource
import com.tinyasr.sample.domain.ClipboardWriter
import com.tinyasr.sample.domain.ModelRepository
import com.tinyasr.sample.domain.ModelRepositoryException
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
) {
    val catalog: TinyAsrCatalog get() = repository.catalog

    private val appLanguage = preferences.appLanguage()
    private val translateCatalog: com.tinyasr.android.TinyTranslateCatalog? get() = repository.translateCatalog
    private val initialTranslationTarget: Language = run {
        val code = preferences.translationTarget()
        val info = translateCatalog?.language(code)
        if (info != null) Language.of(info.code) else Language.ENGLISH
    }
    private val _state = MutableStateFlow(
        MainUiState(
            themeMode = preferences.themeMode(),
            appLanguage = appLanguage,
            settings = preferences.recognitionSettings(),
            translationEnabled = preferences.translationEnabled(),
            translationTarget = initialTranslationTarget,
            translationLanguages = translateCatalog?.languages ?: emptyList(),
            keyboardNumberRow = preferences.keyboardNumberRow(),
        )
    )
    val state: StateFlow<MainUiState> = _state.asStateFlow()

    private var engine: AsrEngine? = null
    private var live: ListeningSession? = null
    private var liveJob: Job? = null
    private var prepareJob: Job? = null
    private var transcribeJob: Job? = null
    private var copyJob: Job? = null
    private var startJob: Job? = null
    private var translationJob: Job? = null
    private var copyTranslationJob: Job? = null
    private var translator: TranslatorEngine? = null
    private var lastResultLanguage: Language? = null
    private var disposed = false

    init {
        strings.setLanguage(appLanguage)
        refreshCache()
        engine = createEngine(_state.value)
        scope.launch {
            repository.progress.collect { p ->
                if (p != null && _state.value.preparation is PreparationUi.Preparing) {
                    _state.update {
                        it.copy(preparation = PreparationUi.Preparing(
                            strings.downloading(p.assetId, p.bytesDownloaded, p.totalBytes),
                            p.fraction,
                        ))
                    }
                }
                if (p != null && _state.value.translating) {
                    _state.update { it.copy(translationProgress = p.fraction) }
                }
            }
        }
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
                    cache = CacheInfo(packs.size, repository.cacheSizeBytes()),
                    packSizes = repository.catalog.packs.associate { p -> p.id to p.gzipBytes },
                )
            }
        } catch (_: Throwable) { }
    }

    private fun recreateEngine(keepPrepared: Boolean, prepare: Boolean) {
        val s = _state.value
        try { engine?.close() } catch (_: Throwable) { }
        engine = createEngine(s)
        if (!keepPrepared) _state.update { it.copy(preparation = PreparationUi.Idle) }
        if (prepare) startPrepare()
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
        val eng = engine ?: return false
        prepareJob?.join()
        if (eng.isPrepared && _state.value.preparation is PreparationUi.Ready) return true
        if (_state.value.preparation is PreparationUi.Failed) return false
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
    fun dismissError() { _state.update { it.copy(error = null) } }
    fun retryPrepare() { startPrepare() }

    fun reportPermissionDenied() {
        _state.update { it.copy(error = UiError(strings.permissionDenied())) }
    }

    fun selectLanguage(language: Language) {
        cancelLive()
        cancelTranscribe()
        prepareJob?.cancel()
        copyJob?.cancel()
        cancelTranslation()
        val info = if (language == Language.AUTO) null else repository.catalog.findLanguage(language.code)
        _state.update {
            it.copy(
                language = language,
                languageInfo = info,
                detectedLanguage = null,
                languageSheetOpen = false,
                transcript = TranscriptUi(),
                copied = false,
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
        if (translateCatalog == null) return
        _state.update { it.copy(translateLanguageSheetOpen = true) }
    }

    fun closeTranslateLanguageSheet() {
        _state.update { it.copy(translateLanguageSheetOpen = false) }
    }

    fun selectTranslationTarget(language: Language) {
        val info = translateCatalog?.resolve(language) ?: return
        val canonical = Language.of(info.code)
        preferences.setTranslationTarget(canonical.code)
        _state.update { it.copy(translationTarget = canonical, translateLanguageSheetOpen = false, error = null) }
        retranslateCurrent()
    }

    fun setTranslationEnabled(enabled: Boolean) {
        if (preferences.translationEnabled() == enabled && _state.value.translationEnabled == enabled) return
        preferences.setTranslationEnabled(enabled)
        if (!enabled) {
            cancelTranslationJobOnly()
            _state.update { it.copy(translationEnabled = false, translatedText = "", translating = false, translationProgress = null, copiedTranslation = false) }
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

    private fun retranslateFinal(text: String, source: Language) {
        cancelTranslationJobOnly()
        copyTranslationJob?.cancel()
        val s = _state.value
        if (!s.translationEnabled || text.isBlank()) {
            _state.update { it.copy(translatedText = "", translating = false, translationProgress = null, copiedTranslation = false) }
            return
        }
        val target = s.translationTarget
        if (source.code == target.code) {
            _state.update {
                it.copy(
                    translatedText = "", translating = false, translationProgress = null, copiedTranslation = false,
                    error = UiError(strings.error(TinyAsrException.InvalidInput("Source and target languages must differ"))),
                )
            }
            return
        }
        if (translateCatalog?.resolvePair(source, target) == null) {
            _state.update {
                it.copy(
                    translatedText = "", translating = false, translationProgress = null, copiedTranslation = false,
                    error = UiError(strings.error(TinyAsrException.UnsupportedLanguage(source.code))),
                )
            }
            return
        }
        _state.update { it.copy(translating = true, translationProgress = null, translatedText = "", copiedTranslation = false, error = null) }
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
        _state.update { it.copy(appLanguage = language) }
    }

    fun onRecordClick() {
        if (_state.value.recording) {
            stopRecording()
            return
        }
        if (_state.value.transcribingFile || live != null || startJob?.isActive == true) return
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
            if (live === session) live = null
            _state.update {
                it.copy(recording = false,
                    preparation = if (it.preparation is PreparationUi.Preparing) PreparationUi.Ready else it.preparation)
            }
        }
    }

    fun onFilePicked(source: AudioSource) {
        cancelLive()
        transcribeJob?.cancel()
        copyJob?.cancel()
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
        if (s.recording || s.transcribingFile) return
        val next = transform(s.settings)
        if (next == s.settings) return
        val threadsChanged = next.threads != s.settings.threads
        preferences.setRecognitionSettings(next)
        _state.update { it.copy(settings = next) }
        if (threadsChanged) {
            // Thread count is baked into native model loading; rebuild lazily without starting a visible prepare.
            cancelLive()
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
        prepareJob?.cancel()
        copyJob?.cancel()
        try { engine?.close() } catch (_: Throwable) { }
        engine = null
        cancelTranslationJobOnly()
        try { translator?.close() } catch (_: Throwable) { }
        translator = null
        try { repository.clearAll() } catch (_: Throwable) { }
        _state.update {
            it.copy(
                preparation = PreparationUi.Idle,
                cache = CacheInfo.EMPTY,
                installedPacks = emptySet(),
                error = null,
                detectedLanguage = null,
                translatedText = "",
                translating = false,
                translationProgress = null,
                copiedTranslation = false,
            )
        }
        recreateEngine(keepPrepared = true, prepare = false)
    }

    /** Releases engine/jobs; called when the ViewModel is cleared. */
    fun dispose() {
        if (disposed) return
        disposed = true
        cancelLive()
        transcribeJob?.cancel()
        prepareJob?.cancel()
        copyJob?.cancel()
        copyTranslationJob?.cancel()
        translationJob?.cancel()
        startJob?.cancel()
        try { translator?.close() } catch (_: Throwable) { }
        translator = null
        try { engine?.close() } catch (_: Throwable) { }
        engine = null
    }
}
