package com.tinyasr.sample

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.tinyasr.android.AsrEvent
import com.tinyasr.android.DownloadPhase
import com.tinyasr.android.Language
import com.tinyasr.android.ListeningOptions
import com.tinyasr.android.ListeningSession
import com.tinyasr.android.PrepareProgress
import com.tinyasr.android.Threading
import com.tinyasr.android.TinyAsr
import com.tinyasr.android.TinyAsrConfig
import com.tinyasr.android.TinyAsrException
import com.tinyasr.android.TranscribeOptions
import com.tinyasr.android.create
import com.tinyasr.android.createModelManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

class SampleViewModelFactory(
    private val app: Application,
    private val modelDirectory: File? = null,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = SampleViewModel(app, modelDirectory) as T
}

class SampleViewModel(
    application: Application,
    private val modelDirectory: File? = null,
) : AndroidViewModel(application) {
    private val app = application.applicationContext
    private val _state = MutableStateFlow(SampleUiState())
    val state: StateFlow<SampleUiState> = _state.asStateFlow()

    private var engine: TinyAsr? = null
    private var live: ListeningSession? = null
    private var liveJob: Job? = null
    private var prepareJob: Job? = null
    private var transcribeJob: Job? = null

    init {
        val manager = createModelManagerFor(_state.value)
        _state.update {
            it.copy(
                packSizes = manager.catalog.packs.associate { p -> p.id to p.gzipBytes },
                installedPacks = manager.installedPacks().toSet(),
                cache = CacheInfo(manager.installedPacks().size, manager.cacheSizeBytes()),
            )
        }
        engine = createEngine(_state.value)
    }

    private fun createModelManagerFor(s: SampleUiState) = TinyAsr.createModelManager(app, configFor(s))

    private fun configFor(s: SampleUiState): TinyAsrConfig = TinyAsrConfig(
        language = s.language,
        paragraphing = s.settings.paragraphing,
        lowCpuMode = s.settings.lowCpu,
        beamWidth = s.settings.beamWidth,
        threads = if (s.settings.threads > 0) Threading.Fixed(s.settings.threads) else Threading.Auto,
        modelDirectory = modelDirectory,
    )

    private fun createEngine(s: SampleUiState): TinyAsr = TinyAsr.create(app, configFor(s))

    private fun recreateEngine(keepPrepared: Boolean, prepare: Boolean) {
        val s = _state.value
        try { engine?.close() } catch (_: Throwable) { }
        engine = try { createEngine(s) } catch (e: TinyAsrException) {
            val msg = friendlyErrorMessage(e)
            _state.update { it.copy(preparation = PreparationUi.Failed(msg), error = UiError(msg)) }
            null
        }
        if (!keepPrepared) _state.update { it.copy(preparation = PreparationUi.Idle) }
        if (prepare) startPrepare()
    }

    private fun refreshCache() {
        try {
            val manager = TinyAsr.createModelManager(app, configFor(_state.value))
            val packs = manager.installedPacks()
            _state.update {
                it.copy(
                    installedPacks = packs.toSet(),
                    cache = CacheInfo(packs.size, manager.cacheSizeBytes()),
                    packSizes = manager.catalog.packs.associate { p -> p.id to p.gzipBytes },
                )
            }
        } catch (_: Exception) { }
    }

    private fun describePrepare(p: PrepareProgress?): Pair<String, Float?> = when (p) {
        is PrepareProgress.Downloading -> {
            val name = when (p.assetId) {
                "vad" -> "Voice activity model"
                "tinylid" -> "Language detection model"
                "tinypar" -> "Paragraph model"
                else -> "Language model"
            }
            "Downloading $name · ${formatBytes(p.bytesDownloaded)} / ${formatBytes(p.totalBytes)}" to p.fraction
        }
        is PrepareProgress.Loading -> "Loading ${p.language?.nativeName ?: "language detector"}…" to null
        is PrepareProgress.Ready -> "Ready" to 1f
        null -> "Preparing…" to null
    }

    private fun startPrepare() {
        val eng = engine ?: return
        prepareJob?.cancel()
        _state.update { it.copy(preparation = PreparationUi.Preparing("Preparing…", null), error = null) }
        prepareJob = viewModelScope.launch {
            try {
                eng.prepare { p ->
                    val (text, fraction) = describePrepare(p)
                    _state.update { it.copy(preparation = PreparationUi.Preparing(text, fraction)) }
                }
                _state.update { it.copy(preparation = PreparationUi.Ready) }
                refreshCache()
            } catch (e: CancellationException) {
                throw e
            } catch (e: TinyAsrException) {
                val msg = friendlyErrorMessage(e)
                _state.update { it.copy(preparation = PreparationUi.Failed(msg), error = UiError(msg)) }
            } catch (e: Exception) {
                val msg = e.message ?: "Preparation failed"
                _state.update { it.copy(preparation = PreparationUi.Failed(msg), error = UiError(msg)) }
            }
        }
    }

    private suspend fun ensurePrepared(): Boolean {
        val eng = engine ?: return false
        prepareJob?.join()
        if (_state.value.preparation is PreparationUi.Failed) return false
        if (eng.isPrepared && _state.value.preparation == PreparationUi.Ready) return true
        _state.update { it.copy(preparation = PreparationUi.Preparing("Preparing…", null), error = null) }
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
        } catch (e: TinyAsrException) {
            val msg = friendlyErrorMessage(e)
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
        _state.update { it.copy(error = UiError("Microphone permission is needed to record.")) }
    }

    fun selectLanguage(language: Language) {
        cancelLive()
        cancelTranscribe()
        prepareJob?.cancel()
        val info = if (language == Language.AUTO) null else engine?.catalog?.findLanguage(language.code) ?: try {
            TinyAsr.createModelManager(app, configFor(_state.value)).catalog.findLanguage(language.code)
        } catch (_: Exception) { null }
        _state.update {
            it.copy(
                language = language,
                languageInfo = info,
                detectedLanguage = null,
                languageSheetOpen = false,
                transcript = TranscriptUi(),
                error = null,
                transcribingFile = false,
                fileProgress = null,
            )
        }
        recreateEngine(keepPrepared = false, prepare = true)
    }

    fun clearTranscript() {
        cancelLive()
        cancelTranscribe()
        _state.update { it.copy(transcript = TranscriptUi(), detectedLanguage = null, error = null, transcribingFile = false, fileProgress = null) }
    }

    fun onRecordClick() {
        if (_state.value.recording) {
            stopRecording()
            return
        }
        if (_state.value.transcribingFile || _state.value.preparation is PreparationUi.Preparing || live != null) return
        viewModelScope.launch {
            if (!ensurePrepared()) return@launch
            val eng = engine ?: return@launch
            try {
                val settings = _state.value.settings
                val session = eng.startListening(
                    ListeningOptions(
                        lowCpuMode = settings.lowCpu,
                        beamWidth = settings.beamWidth.takeIf { it > 0 },
                    )
                )
                live = session
                _state.update { it.copy(recording = true, transcript = TranscriptUi(), detectedLanguage = null, error = null) }
                liveJob?.cancel()
                liveJob = viewModelScope.launch { collectLive(session) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: TinyAsrException) {
                _state.update { it.copy(error = UiError(friendlyErrorMessage(e))) }
            }
        }
    }

    private fun stopRecording() {
        val session = live ?: return
        _state.update { it.copy(recording = false) }
        viewModelScope.launch {
            try {
                session.stop()
                liveJob?.join()
            } catch (e: CancellationException) {
                throw e
            } catch (e: TinyAsrException) {
                _state.update { it.copy(error = UiError(friendlyErrorMessage(e))) }
            }
        }
    }

    private suspend fun collectLive(session: ListeningSession) {
        try {
            session.events.collect { ev ->
                when (ev) {
                    is AsrEvent.Partial -> _state.update {
                        it.copy(transcript = TranscriptUi(committed = it.transcript.committed, partial = ev.text, isFinal = false))
                    }
                    is AsrEvent.Commit -> _state.update {
                        it.copy(transcript = TranscriptUi(committed = ev.text, partial = "", isFinal = false))
                    }
                    is AsrEvent.Replace -> _state.update {
                        it.copy(transcript = TranscriptUi(committed = ev.text, partial = "", isFinal = false))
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
                    is AsrEvent.Completed -> _state.update {
                        it.copy(
                            transcript = TranscriptUi(committed = ev.result.text, partial = "", isFinal = true),
                            detectedLanguage = if (it.language == Language.AUTO) ev.result.language else it.detectedLanguage,
                            preparation = PreparationUi.Ready,
                        )
                    }
                    is AsrEvent.Error -> _state.update {
                        it.copy(
                            error = UiError(friendlyErrorMessage(ev.error)),
                            preparation = if (it.preparation is PreparationUi.Preparing) PreparationUi.Idle else it.preparation,
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(error = UiError(e.message ?: "Live transcription failed")) }
        } finally {
            if (live === session) live = null
            _state.update {
                it.copy(
                    recording = false,
                    preparation = if (it.preparation is PreparationUi.Preparing) PreparationUi.Ready else it.preparation,
                )
            }
        }
    }

    fun onFilePicked(uri: Uri) {
        cancelLive()
        transcribeJob?.cancel()
        _state.update {
            it.copy(
                transcribingFile = true,
                fileProgress = 0f,
                transcript = TranscriptUi(),
                detectedLanguage = null,
                error = null,
                languageSheetOpen = false,
                settingsSheetOpen = false,
            )
        }
        transcribeJob = viewModelScope.launch {
            try {
                if (!ensurePrepared()) {
                    _state.update { it.copy(transcribingFile = false, fileProgress = null) }
                    return@launch
                }
                val eng = engine ?: run {
                    _state.update { it.copy(transcribingFile = false, fileProgress = null) }
                    return@launch
                }
                val res = eng.transcribe(uri, TranscribeOptions(paragraphing = _state.value.settings.paragraphing)) { p ->
                    _state.update { it.copy(fileProgress = p.fraction) }
                }
                _state.update {
                    it.copy(
                        transcribingFile = false,
                        fileProgress = null,
                        transcript = TranscriptUi(committed = res.text, partial = "", isFinal = true),
                        languageInfo = if (it.language == Language.AUTO) it.languageInfo else (engine?.catalog?.findLanguage(res.language.code) ?: it.languageInfo),
                        detectedLanguage = if (it.language == Language.AUTO) res.language else it.detectedLanguage,
                        preparation = PreparationUi.Ready,
                    )
                }
                refreshCache()
            } catch (e: CancellationException) {
                throw e
            } catch (e: TinyAsrException) {
                _state.update { it.copy(transcribingFile = false, fileProgress = null, error = UiError(friendlyErrorMessage(e))) }
            } catch (e: Exception) {
                _state.update { it.copy(transcribingFile = false, fileProgress = null, error = UiError(e.message ?: "Transcription failed")) }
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

    private fun updateSetting(transform: (SettingsUi) -> SettingsUi) {
        val s = _state.value
        if (s.recording || s.transcribingFile) return
        val next = transform(s.settings)
        if (next == s.settings) return
        cancelLive()
        prepareJob?.cancel()
        _state.update { it.copy(settings = next) }
        recreateEngine(keepPrepared = false, prepare = true)
    }

    fun setParagraphing(value: Boolean) = updateSetting { it.copy(paragraphing = value) }
    fun setLowCpu(value: Boolean) = updateSetting { it.copy(lowCpu = value) }
    fun setBeam(value: Int) = updateSetting { it.copy(beamWidth = value.coerceIn(0, 8)) }
    fun setThreads(value: Int) = updateSetting { it.copy(threads = value.coerceIn(0, 8)) }

    fun clearModels() {
        cancelLive()
        cancelTranscribe()
        prepareJob?.cancel()
        try { engine?.close() } catch (_: Throwable) { }
        engine = null
        try { TinyAsr.createModelManager(app, configFor(_state.value)).clearAll() } catch (_: Exception) { }
        _state.update {
            it.copy(
                preparation = PreparationUi.Idle,
                cache = CacheInfo.EMPTY,
                installedPacks = emptySet(),
                error = null,
                detectedLanguage = null,
            )
        }
        recreateEngine(keepPrepared = true, prepare = false)
    }

    override fun onCleared() {
        cancelLive()
        transcribeJob?.cancel()
        prepareJob?.cancel()
        try { engine?.close() } catch (_: Throwable) { }
        engine = null
        super.onCleared()
    }
}
