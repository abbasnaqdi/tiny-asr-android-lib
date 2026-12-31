package com.tinyasr.sample.ime

import com.tinyasr.android.AsrEvent
import com.tinyasr.android.Language
import com.tinyasr.android.ListeningOptions
import com.tinyasr.android.ListeningSession
import com.tinyasr.android.ModelSource
import com.tinyasr.android.PrepareProgress
import com.tinyasr.android.TinyAsrCatalog
import com.tinyasr.android.RecognitionMode
import com.tinyasr.android.TinyAsrConfig
import com.tinyasr.sample.domain.AppPreferences
import com.tinyasr.sample.domain.AsrEngine
import com.tinyasr.sample.domain.ClipboardWriter
import com.tinyasr.sample.domain.ModelRepository
import com.tinyasr.sample.domain.Transcript
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Input-connection boundary used by the voice keyboard (implemented by the IME service). */
interface ImeInput {
    fun setComposing(text: String)
    fun finishComposing()
    fun commitText(text: String)
    fun deleteBackward()
    fun sendSpace()
    fun sendEnter()
    fun hideKeyboard()
    fun openApp()
}

/** Localized strings needed by the IME controller. */
interface ImeStrings {
    fun statusIdle(): String
    fun statusListening(): String
    fun statusPreparing(): String
    fun statusDownloading(assetId: String, downloaded: Long, total: Long): String
    fun statusPermission(): String
    fun statusError(message: String): String
    fun error(throwable: Throwable): String
    fun empty(): String
    fun copy(): String
    fun copied(): String
    fun clear(): String
    fun micStart(): String
    fun micStop(): String
    fun space(): String
    fun backspace(): String
    fun enter(): String
    fun hide(): String
    fun languageLabel(language: Language): String
    fun openApp(): String
    fun transcriptLabel(): String
    fun languageTitle(): String
    fun searchLanguages(): String
    fun automaticTitle(): String
    fun shift(): String
    fun letters(): String
    fun symbols(): String
    fun switchLayout(): String
    fun languageButtonLabel(): String
    fun numbersKey(): String
}

data class VoiceImeState(
    val listening: Boolean = false,
    val preparing: Boolean = false,
    val status: String = "",
    val transcript: String = "",
    val copied: Boolean = false,
    val language: Language = Language.AUTO,
    val permissionNeeded: Boolean = false,
)

/**
 * Voice-typing keyboard controller (MVVM/UDF, pure Kotlin).
 *
 * Performance notes: no Compose, one reusable [AsrEngine] kept warm between sessions, Fast preset
 * (greedy beam 1 + low-CPU live decoding), paragraphing off, event-driven text updates only, and no
 * work on key presses beyond delegating to [ImeInput].
 */
class VoiceImeController(
    private val repository: ModelRepository,
    private val modelSource: ModelSource,
    private val engineFactory: (TinyAsrConfig) -> AsrEngine,
    private val preferences: AppPreferences,
    private val clipboard: ClipboardWriter,
    private val strings: ImeStrings,
    private val input: ImeInput,
    private val scope: CoroutineScope,
    private val hasMicPermission: () -> Boolean,
) {
    val catalog: TinyAsrCatalog get() = repository.catalog
    private val initialLanguage: Language = preferences.keyboardLanguage()
        ?.let { code -> if (code == "auto") Language.AUTO else Language.of(code) }
        ?.takeIf { it == Language.AUTO || repository.catalog.findLanguage(it.code) != null }
        ?: Language.AUTO
    private val _state = MutableStateFlow(VoiceImeState(status = strings.statusIdle(), language = initialLanguage))
    val state: StateFlow<VoiceImeState> = _state.asStateFlow()

    private var engine: AsrEngine? = null
    private var live: ListeningSession? = null
    private var liveJob: Job? = null
    private var startJob: Job? = null
    private var copyJob: Job? = null
    private var committed = ""
    private var partial = ""
    private var disposed = false

    init {
        scope.launch {
            repository.progress.collect { p ->
                if (p != null && (_state.value.preparing || _state.value.listening)) {
                    _state.update { it.copy(status = strings.statusDownloading(p.assetId, p.bytesDownloaded, p.totalBytes)) }
                }
            }
        }
    }

    private fun ensureEngine(language: Language): AsrEngine {
        var eng = engine
        if (eng == null) {
            eng = engineFactory(
                TinyAsrConfig(
                    language = language,
                    modelSource = modelSource,
                    // Performance: greedy full-context beam + low-CPU live re-decoding, no paragraph model.
                    recognitionMode = RecognitionMode.Fast,
                    paragraphing = false,
                    beamWidth = 0,
                    lowCpuMode = false,
                    threads = com.tinyasr.android.Threading.Auto,
                )
            )
            engine = eng
        }
        return eng
    }

    private suspend fun prepareEngine(eng: AsrEngine, language: Language) {
        if (eng.currentLanguage != language) {
            eng.switchLanguage(language) { p -> onPrepareProgress(p) }
        }
        if (!eng.isPrepared) {
            eng.prepare { p -> onPrepareProgress(p) }
        }
        if (!eng.isPrepared) throw com.tinyasr.android.TinyAsrException.ModelMissing(language.code)
    }

    private fun onPrepareProgress(p: PrepareProgress) {
        when (p) {
            is PrepareProgress.Loading -> _state.update { it.copy(preparing = true, status = strings.statusPreparing()) }
            is PrepareProgress.Ready -> _state.update { it.copy(preparing = true, status = strings.statusPreparing()) }
        }
    }

    fun onMicClick() {
        if (_state.value.listening) stop(commit = true)
        else if (_state.value.preparing) {
            startJob?.cancel()
            startJob = null
            _state.update { it.copy(preparing = false, status = strings.statusIdle()) }
        } else start()
    }

    private fun start() {
        if (disposed || _state.value.listening || _state.value.preparing) return
        if (!hasMicPermission()) {
            _state.update { it.copy(permissionNeeded = true, status = strings.statusPermission()) }
            return
        }
        val language = _state.value.language
        _state.update { it.copy(preparing = true, permissionNeeded = false, status = strings.statusPreparing(), copied = false) }
        startJob = scope.launch {
            try {
                val eng = ensureEngine(language)
                prepareEngine(eng, language)
                if (disposed) return@launch
                val session = eng.startListening(ListeningOptions())
                live = session
                committed = ""
                partial = ""
                input.setComposing("")
                _state.update { it.copy(preparing = false, listening = true, transcript = "", copied = false, status = strings.statusListening()) }
                liveJob?.cancel()
                liveJob = scope.launch { collect(session) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.update { it.copy(preparing = false, listening = false, status = strings.statusError(strings.error(e))) }
            }
        }
    }

    private suspend fun collect(session: ListeningSession) {
        try {
            session.events.collect { ev ->
                when (ev) {
                    is AsrEvent.Partial -> {
                        partial = ev.text
                        val display = Transcript.join(committed, partial)
                        input.setComposing(display)
                        _state.update { it.copy(transcript = display, copied = false) }
                    }
                    is AsrEvent.Commit -> {
                        committed = ev.text
                        partial = ""
                        input.setComposing(committed)
                        _state.update { it.copy(transcript = committed, copied = false) }
                    }
                    is AsrEvent.Replace -> {
                        committed = ev.text
                        partial = ""
                        input.setComposing(committed)
                        _state.update { it.copy(transcript = committed, copied = false) }
                    }
                    is AsrEvent.LanguageDetected -> Unit
                    is AsrEvent.LanguageChanged -> _state.update { it.copy(language = ev.language.language) }
                    is AsrEvent.ModelPreparing -> {
                        when (ev.progress) {
                            is PrepareProgress.Loading, null -> _state.update { it.copy(status = strings.statusPreparing()) }
                            is PrepareProgress.Ready -> _state.update { it.copy(status = if (it.listening) strings.statusListening() else strings.statusPreparing()) }
                        }
                    }
                    is AsrEvent.EndOfTurn -> Unit
                    is AsrEvent.Completed -> {
                        committed = ev.result.text
                        partial = ""
                        input.setComposing(committed)
                        input.finishComposing()
                        _state.update {
                            it.copy(transcript = committed, listening = false, preparing = false, copied = false, status = strings.statusIdle(),
                                language = if (it.language == Language.AUTO) it.language else ev.result.language.language)
                        }
                    }
                    is AsrEvent.Error -> {
                        input.setComposing(Transcript.join(committed, partial))
                        input.finishComposing()
                        _state.update {
                            it.copy(listening = false, preparing = false, status = strings.statusError(strings.error(ev.error)))
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            _state.update { it.copy(listening = false, preparing = false, status = strings.statusError(strings.error(e))) }
        } finally {
            if (live === session) live = null
            _state.update {
                it.copy(
                    listening = false,
                    preparing = false,
                    status = if (it.status == strings.statusListening() || it.status == strings.statusPreparing()) strings.statusIdle() else it.status,
                )
            }
        }
    }

    fun stop(commit: Boolean = true) {
        val session = live
        if (session == null) {
            startJob?.cancel()
            startJob = null
            if (_state.value.preparing) _state.update { it.copy(preparing = false, status = strings.statusIdle()) }
            return
        }
        _state.update { it.copy(listening = false, status = strings.statusIdle()) }
        scope.launch {
            try {
                if (commit) {
                    session.stop()
                    liveJob?.join()
                } else {
                    session.cancel()
                    liveJob?.cancel()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.update { it.copy(status = strings.statusError(strings.error(e))) }
            }
        }
    }

    fun clear() {
        cancelLive()
        copyJob?.cancel()
        input.setComposing("")
        input.finishComposing()
        committed = ""
        partial = ""
        _state.update { it.copy(transcript = "", copied = false, listening = false, preparing = false, status = strings.statusIdle()) }
    }

    fun copy() {
        val text = _state.value.transcript
        if (text.isBlank()) return
        if (!clipboard.copy(strings.transcriptLabel(), text)) return
        copyJob?.cancel()
        _state.update { it.copy(copied = true) }
        copyJob = scope.launch {
            delay(2_000)
            _state.update { it.copy(copied = false) }
        }
    }

    /** Selects any catalog language (or AUTO) for voice recognition; persisted for the next session. */
    fun selectLanguage(language: Language) {
        if (_state.value.listening || _state.value.preparing) return
        if (language != Language.AUTO && repository.catalog.findLanguage(language.code) == null) return
        preferences.setKeyboardLanguage(if (language == Language.AUTO) "auto" else language.code)
        _state.update { it.copy(language = language, status = strings.statusIdle()) }
    }

    fun cycleLanguage() {
        val next = when (_state.value.language) {
            Language.AUTO -> Language.ENGLISH
            Language.ENGLISH -> Language.PERSIAN
            else -> Language.AUTO
        }
        selectLanguage(next)
    }

    /** Manual letter/symbol typing: stops active dictation (keeping composed text) and commits the key. */
    fun type(text: String) {
        if (disposed) return
        if (_state.value.listening || _state.value.preparing) {
            cancelLive()
            input.finishComposing()
            _state.update { it.copy(listening = false, preparing = false, status = strings.statusIdle()) }
        }
        input.commitText(text)
    }

    fun languageLabel(language: Language = _state.value.language): String = strings.languageLabel(language)

    fun backspace() = input.deleteBackward()
    fun space() = input.sendSpace()
    fun enter() = input.sendEnter()
    fun hide() {
        if (_state.value.listening) stop(commit = true)
        input.hideKeyboard()
    }
    fun openApp() {
        cancelLive()
        input.openApp()
    }

    fun onInputViewHidden() {
        if (_state.value.listening) stop(commit = true)
    }

    private fun cancelLive() {
        val session = live
        live = null
        if (session != null) {
            try { session.cancel() } catch (_: Throwable) { }
        }
        liveJob?.cancel()
        liveJob = null
        startJob?.cancel()
        startJob = null
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        cancelLive()
        copyJob?.cancel()
        copyJob = null
        try { engine?.close() } catch (_: Throwable) { }
        engine = null
    }
}
