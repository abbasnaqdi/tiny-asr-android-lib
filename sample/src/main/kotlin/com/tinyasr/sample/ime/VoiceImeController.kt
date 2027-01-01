package com.tinyasr.sample.ime

import com.tinyasr.android.AsrEvent
import com.tinyasr.android.Language
import com.tinyasr.android.ListeningOptions
import com.tinyasr.android.ListeningSession
import com.tinyasr.android.ModelSource
import com.tinyasr.android.PrepareProgress
import com.tinyasr.android.RecognitionMode
import com.tinyasr.android.TinyAsrCatalog
import com.tinyasr.android.TinyAsrConfig
import com.tinyasr.android.TinyAsrException
import com.tinyasr.android.TinyTranslateCatalog
import com.tinyasr.android.TranslateConfig
import com.tinyasr.android.TranslateModelSource
import com.tinyasr.android.TranslateOptions
import com.tinyasr.android.Threading
import com.tinyasr.sample.domain.AppPreferences
import com.tinyasr.sample.domain.AsrEngine
import com.tinyasr.sample.domain.ClipboardWriter
import com.tinyasr.sample.domain.ModelRepository
import com.tinyasr.sample.domain.Transcript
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

/** Input-connection boundary used by the voice keyboard (implemented by the IME service). */
interface ImeInput {
    fun setComposing(text: String)
    fun finishComposing()
    fun commitText(text: String)
    fun deleteBackward()
    /** Deletes [expected] immediately before the cursor iff it still matches (keyboard-inserted span). */
    fun deleteInsertedText(expected: String): Boolean = false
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
    fun statusTranslating(): String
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
    fun capsLock(): String
    fun letters(): String
    fun symbols(): String
    fun switchLayout(): String
    fun languageButtonLabel(): String
    fun numbersKey(): String
    fun translate(): String
    fun translateSpeechDesc(): String
    fun translateOnDesc(): String
    fun translateOffDesc(): String
    fun translateTargetTitle(): String
    fun translateAutoTarget(): String
    fun translateTargetButtonLabel(): String
    fun options(): String
    fun numberRow(): String
    fun keyboardOptionsTitle(): String
    fun layoutEnglish(): String
    fun layoutPersian(): String
    fun refresh() {}
    fun translationSameLanguage(): String = "Source and target languages must be different"
}

data class VoiceImeState(
    val listening: Boolean = false,
    val preparing: Boolean = false,
    val translating: Boolean = false,
    val status: String = "",
    val statusIsError: Boolean = false,
    val transcript: String = "",
    val copied: Boolean = false,
    val language: Language = Language.AUTO,
    val detectedLanguage: Language? = null,
    val permissionNeeded: Boolean = false,
    val translateEnabled: Boolean = false,
    /** Explicit target language code persisted by the user, or null for automatic (opposite of source). */
    val translateTarget: Language? = null,
    /** Effective translation target for the current source language (null if unknown). */
    val resolvedTarget: Language? = null,
    val numberRow: Boolean = true,
    val translationAvailable: Boolean = false,
    val presentationRevision: Int = 0,
)

/** Pure target resolution: explicit target wins; otherwise fa<->en, else English unless source is English. */
internal fun resolveImeTranslateTarget(source: Language?, configured: Language?): Language? {
    if (configured != null) return configured
    if (source == null || source == Language.AUTO) return null
    return when (source.code) {
        Language.PERSIAN.code -> Language.ENGLISH
        Language.ENGLISH.code -> Language.PERSIAN
        else -> Language.ENGLISH
    }
}

/**
 * Voice-typing keyboard controller (MVVM/UDF, pure Kotlin).
 *
 * One warm ASR engine (Fast preset) and one lazy warm translator engine are kept between sessions.
 * Dictation composes text into the focused field; when translation is enabled, completed speech is
 * translated (beam 4 default high accuracy) and replaces the composing span. Manual keys, space,
 * enter and backspace cancel active dictation so editing always works.
 */
class VoiceImeController(
    private val repository: ModelRepository,
    private val modelSource: ModelSource,
    private val translateModelSource: TranslateModelSource,
    private val engineFactory: (TinyAsrConfig) -> AsrEngine,
    private val translatorFactory: (TranslateConfig) -> TranslatorEngine,
    private val preferences: AppPreferences,
    private val clipboard: ClipboardWriter,
    private val strings: ImeStrings,
    private val input: ImeInput,
    private val scope: CoroutineScope,
    private val hasMicPermission: () -> Boolean,
) {
    val catalog: TinyAsrCatalog get() = repository.catalog
    val translateCatalog: TinyTranslateCatalog? get() = repository.translateCatalog
    private val initialLanguage: Language = preferences.keyboardLanguage()
        ?.let { code -> if (code == "auto") Language.AUTO else Language.of(code) }
        ?.takeIf { it == Language.AUTO || repository.catalog.findLanguage(it.code) != null }
        ?: Language.AUTO
    private val initialTranslateTarget: Language? = preferences.keyboardTranslateTarget()
        ?.takeIf { it.isNotBlank() }
        ?.let { code -> translateCatalog?.language(code)?.let { Language.of(it.code) } }
    private val _state = MutableStateFlow(
        VoiceImeState(
            status = strings.statusIdle(),
            language = initialLanguage,
            translateEnabled = preferences.keyboardTranslateEnabled(),
            translateTarget = initialTranslateTarget,
            resolvedTarget = resolveImeTranslateTarget(initialLanguage, initialTranslateTarget),
            numberRow = preferences.keyboardNumberRow(),
            translationAvailable = translateCatalog != null,
        )
    )
    val state: StateFlow<VoiceImeState> = _state.asStateFlow()

    private var engine: AsrEngine? = null
    private var translator: TranslatorEngine? = null
    private var live: ListeningSession? = null
    private var liveJob: Job? = null
    private var startJob: Job? = null
    private var copyJob: Job? = null
    private var committed = ""
    private var partial = ""
    private var disposed = false
    private var cachedAsrGeneration: Long = repository.modelGeneration()
    private var cachedTranslatorGeneration: Long = cachedAsrGeneration
    private var metadataGeneration: Long = cachedAsrGeneration
    private var insertedText = ""
    private var sessionInsertedBase = ""

    init {
        scope.launch {
            repository.progress.collect { p ->
                if (p != null && (_state.value.preparing || _state.value.listening || _state.value.translating)) {
                    _state.update { it.copy(status = strings.statusDownloading(p.assetId, p.bytesDownloaded, p.totalBytes), statusIsError = false) }
                }
            }
        }
    }

    private fun effectiveSource(s: VoiceImeState = _state.value): Language? {
        val l = s.language
        return if (l == Language.AUTO) s.detectedLanguage else l
    }

    private fun withResolvedTarget(s: VoiceImeState): VoiceImeState =
        s.copy(resolvedTarget = resolveImeTranslateTarget(effectiveSource(s), s.translateTarget))

    private fun ensureEngine(language: Language): AsrEngine {
        var eng = engine
        if (eng == null) {
            eng = engineFactory(
                TinyAsrConfig(
                    language = language,
                    modelSource = modelSource,
                    recognitionMode = RecognitionMode.Fast,
                    paragraphing = false,
                    beamWidth = 0,
                    lowCpuMode = false,
                    threads = Threading.Auto,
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
        if (!eng.isPrepared) throw TinyAsrException.ModelMissing(language.code)
    }

    private fun onPrepareProgress(p: PrepareProgress) {
        when (p) {
            is PrepareProgress.Loading -> _state.update { it.copy(preparing = true, status = strings.statusPreparing(), statusIsError = false) }
            is PrepareProgress.Ready -> _state.update { it.copy(preparing = true, status = strings.statusPreparing(), statusIsError = false) }
        }
    }

    fun onMicClick() {
        when {
            _state.value.listening -> stop(commit = true)
            _state.value.preparing -> {
                startJob?.cancel()
                startJob = null
                _state.update { it.copy(preparing = false, status = strings.statusIdle(), statusIsError = false) }
            }
            _state.value.translating -> cancelTranslation()
            else -> start()
        }
    }

    private fun refreshMetadataIfNeeded(generation: Long) {
        if (generation != metadataGeneration) {
            metadataGeneration = generation
            repository.refreshModelMetadata()
        }
    }

    /** Drops only the warm translator when shared model files changed (keeps an active ASR session intact). */
    private fun invalidateTranslatorIfChanged() {
        val generation = repository.modelGeneration()
        if (generation == cachedTranslatorGeneration) return
        refreshMetadataIfNeeded(generation)
        cachedTranslatorGeneration = generation
        try { translator?.close() } catch (_: Throwable) { }
        translator = null
    }

    /** Drops warm ASR + translator engines at session boundaries if model files changed elsewhere. */
    private fun invalidateAsrIfChanged() {
        val generation = repository.modelGeneration()
        if (generation == cachedAsrGeneration) return
        refreshMetadataIfNeeded(generation)
        cachedAsrGeneration = generation
        cachedTranslatorGeneration = generation
        try { engine?.close() } catch (_: Throwable) { }
        engine = null
        try { translator?.close() } catch (_: Throwable) { }
        translator = null
    }

    private fun start() {
        if (disposed || _state.value.listening || _state.value.preparing || _state.value.translating) return
        invalidateAsrIfChanged()
        if (!hasMicPermission()) {
            _state.update { it.copy(permissionNeeded = true, status = strings.statusPermission(), statusIsError = false) }
            return
        }
        val language = _state.value.language
        _state.update { it.copy(preparing = true, permissionNeeded = false, status = strings.statusPreparing(), copied = false, statusIsError = false, detectedLanguage = if (language == Language.AUTO) null else it.detectedLanguage) }
        startJob = scope.launch {
            try {
                val eng = ensureEngine(language)
                prepareEngine(eng, language)
                if (disposed) return@launch
                val session = eng.startListening(ListeningOptions())
                live = session
                committed = ""
                partial = ""
                sessionInsertedBase = insertedText
                input.setComposing("")
                _state.update { withResolvedTarget(it.copy(preparing = false, listening = true, transcript = "", copied = false, status = strings.statusListening(), statusIsError = false)) }
                liveJob?.cancel()
                liveJob = scope.launch { collect(session) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.update { it.copy(preparing = false, listening = false, translating = false, status = strings.statusError(strings.error(e)), statusIsError = true) }
            }
        }
    }

    private suspend fun translateText(text: String, source: Language, target: Language): String {
        invalidateTranslatorIfChanged()
        val tc = translateCatalog ?: throw TinyAsrException.ModelMissing("translation")
        if (tc.resolvePair(source, target) == null) {
            val bad = if (tc.resolve(source) == null) source.code else target.code
            throw TinyAsrException.UnsupportedLanguage(bad)
        }
        var tr = translator
        if (tr == null) {
            tr = translatorFactory(
                TranslateConfig(
                    sourceLanguage = source,
                    targetLanguage = target,
                    modelSource = translateModelSource,
                    threads = Threading.Auto,
                )
            )
            translator = tr
        }
        tr.switchPair(source, target)
        return tr.translate(text, TranslateOptions(beamWidth = 4))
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
                    is AsrEvent.LanguageDetected -> {
                        _state.update { withResolvedTarget(it.copy(detectedLanguage = ev.language.language)) }
                    }
                    is AsrEvent.LanguageChanged -> {
                        _state.update { withResolvedTarget(it.copy(language = ev.language.language, detectedLanguage = ev.language.language)) }
                    }
                    is AsrEvent.ModelPreparing -> {
                        when (ev.progress) {
                            is PrepareProgress.Loading, null -> _state.update { it.copy(status = strings.statusPreparing(), statusIsError = false) }
                            is PrepareProgress.Ready -> _state.update { it.copy(status = if (it.listening) strings.statusListening() else strings.statusPreparing(), statusIsError = false) }
                        }
                    }
                    is AsrEvent.EndOfTurn -> Unit
                    is AsrEvent.Completed -> handleCompleted(ev)
                    is AsrEvent.Error -> {
                        val display = Transcript.join(committed, partial)
                        input.setComposing(display)
                        input.finishComposing()
                        insertedText = sessionInsertedBase + display
                        _state.update {
                            withResolvedTarget(it.copy(
                                listening = false, preparing = false, translating = false,
                                status = strings.statusError(strings.error(ev.error)), statusIsError = true,
                            ))
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            _state.update { it.copy(listening = false, preparing = false, translating = false, status = strings.statusError(strings.error(e)), statusIsError = true) }
        } finally {
            if (live === session) {
                live = null
                _state.update {
                    val transient = it.status == strings.statusListening() || it.status == strings.statusPreparing() || it.status == strings.statusTranslating()
                    it.copy(
                        listening = false,
                        preparing = false,
                        translating = false,
                        status = if (transient) strings.statusIdle() else it.status,
                    )
                }
            }
        }
    }

    private suspend fun handleCompleted(ev: AsrEvent.Completed) {
        val sourceText = ev.result.text
        committed = sourceText
        partial = ""
        input.setComposing(sourceText)
        val source = ev.result.language.language
        val s0 = _state.value
        val newLanguage = if (s0.language == Language.AUTO) s0.language else source
        val detected = if (s0.language == Language.AUTO) source else s0.detectedLanguage
        val base = withResolvedTarget(s0.copy(language = newLanguage, detectedLanguage = detected))
        val target = base.resolvedTarget
        val wantTranslate = base.translateEnabled && sourceText.isNotBlank()
        if (!wantTranslate) {
            input.finishComposing()
            insertedText = sessionInsertedBase + sourceText
            _state.update { base.copy(transcript = sourceText, listening = false, preparing = false, translating = false, copied = false, status = strings.statusIdle(), statusIsError = false) }
            return
        }
        if (target == null || target.code == source.code || translateCatalog?.resolvePair(source, target) == null) {
            input.finishComposing()
            insertedText = sessionInsertedBase + sourceText
            val msg = if (target == null || target.code == source.code) strings.translationSameLanguage()
            else strings.error(TinyAsrException.UnsupportedLanguage(source.code))
            _state.update { base.copy(transcript = sourceText, listening = false, preparing = false, translating = false, copied = false, status = strings.statusError(msg), statusIsError = true) }
            return
        }
        _state.update { base.copy(transcript = sourceText, listening = false, preparing = false, translating = true, copied = false, status = strings.statusTranslating(), statusIsError = false) }
        try {
            val translated = translateText(sourceText, source, target)
            if (disposed) return
            committed = translated
            input.setComposing(translated)
            input.finishComposing()
            insertedText = sessionInsertedBase + translated
            _state.update { it.copy(transcript = translated, translating = false, listening = false, preparing = false, copied = false, status = strings.statusIdle(), statusIsError = false) }
        } catch (e: CancellationException) {
            input.finishComposing()
            throw e
        } catch (e: Throwable) {
            input.finishComposing()
            committed = sourceText
            insertedText = sessionInsertedBase + sourceText
            _state.update { it.copy(transcript = sourceText, translating = false, listening = false, preparing = false, copied = false, status = strings.statusError(strings.error(e)), statusIsError = true) }
        }
    }

    fun stop(commit: Boolean = true) {
        val session = live
        if (session == null) {
            startJob?.cancel()
            startJob = null
            if (_state.value.preparing) _state.update { it.copy(preparing = false, status = strings.statusIdle(), statusIsError = false) }
            return
        }
        _state.update { it.copy(listening = false, status = strings.statusIdle(), statusIsError = false) }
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
                _state.update { it.copy(status = strings.statusError(strings.error(e)), statusIsError = true) }
            }
        }
    }

    fun clear() {
        cancelLive()
        copyJob?.cancel()
        copyJob = null
        // Drop any active composing span first, then remove the committed keyboard-inserted suffix
        // only if it still sits right before the cursor (never delete unrelated user text).
        input.setComposing("")
        input.finishComposing()
        if (insertedText.isNotEmpty()) {
            input.deleteInsertedText(insertedText)
            insertedText = ""
        }
        sessionInsertedBase = ""
        committed = ""
        partial = ""
        _state.update { it.copy(transcript = "", copied = false, listening = false, preparing = false, translating = false, status = strings.statusIdle(), statusIsError = false, detectedLanguage = null) }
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
        if (_state.value.listening || _state.value.preparing || _state.value.translating) return
        if (language != Language.AUTO && repository.catalog.findLanguage(language.code) == null) return
        preferences.setKeyboardLanguage(if (language == Language.AUTO) "auto" else language.code)
        _state.update {
            withResolvedTarget(it.copy(
                language = language,
                detectedLanguage = if (language == Language.AUTO) null else language,
                status = strings.statusIdle(), statusIsError = false,
            ))
        }
    }

    fun cycleLanguage() {
        val next = when (_state.value.language) {
            Language.AUTO -> Language.ENGLISH
            Language.ENGLISH -> Language.PERSIAN
            else -> Language.AUTO
        }
        selectLanguage(next)
    }

    fun setTranslateEnabled(enabled: Boolean) {
        if (disposed) return
        if (enabled && translateCatalog == null) return
        preferences.setKeyboardTranslateEnabled(enabled)
        _state.update { withResolvedTarget(it.copy(translateEnabled = enabled)) }
    }

    fun toggleTranslate() = setTranslateEnabled(!_state.value.translateEnabled)

    fun setTranslateTarget(code: String?) {
        if (disposed) return
        val target: Language? = if (code.isNullOrBlank() || code.equals("auto", true)) null else {
            val info = translateCatalog?.language(code) ?: return
            Language.of(info.code)
        }
        preferences.setKeyboardTranslateTarget(target?.code)
        _state.update { withResolvedTarget(it.copy(translateTarget = target)) }
    }

    fun setNumberRow(enabled: Boolean) {
        if (disposed) return
        preferences.setKeyboardNumberRow(enabled)
        _state.update { it.copy(numberRow = enabled) }
    }

    /** Manual letter/symbol typing: stops active dictation/translation, keeps composed text and commits the key. */
    fun type(text: String) {
        if (disposed) return
        if (_state.value.listening || _state.value.preparing || _state.value.translating) {
            cancelLive()
            input.finishComposing()
            insertedText = sessionInsertedBase + Transcript.join(committed, partial)
            _state.update { it.copy(listening = false, preparing = false, translating = false, status = strings.statusIdle(), statusIsError = false) }
        }
        input.commitText(text)
        insertedText += text
        sessionInsertedBase = insertedText
    }

    /** Backspace always works: cancels live dictation/translation first, finishes composing, then deletes one char. */
    fun backspace() {
        if (disposed) return
        if (_state.value.listening || _state.value.preparing || _state.value.translating) {
            cancelLive()
            input.finishComposing()
            insertedText = sessionInsertedBase + Transcript.join(committed, partial)
            _state.update { it.copy(listening = false, preparing = false, translating = false, status = strings.statusIdle(), statusIsError = false) }
        }
        input.deleteBackward()
        if (insertedText.isNotEmpty()) {
            val drop = if (insertedText.length >= 2 && Character.isLowSurrogate(insertedText.last()) && Character.isHighSurrogate(insertedText[insertedText.length - 2])) 2 else 1
            insertedText = insertedText.dropLast(drop)
            sessionInsertedBase = insertedText
        }
        val cur = _state.value.transcript
        if (cur.isNotEmpty()) {
            val drop = if (cur.length >= 2 && Character.isLowSurrogate(cur.last()) && Character.isHighSurrogate(cur[cur.length - 2])) 2 else 1
            _state.update { it.copy(transcript = cur.dropLast(drop), copied = false) }
        }
    }

    fun space() {
        if (disposed) return
        if (_state.value.listening || _state.value.preparing || _state.value.translating) {
            cancelLive()
            input.finishComposing()
            insertedText = sessionInsertedBase + Transcript.join(committed, partial)
            _state.update { it.copy(listening = false, preparing = false, translating = false, status = strings.statusIdle(), statusIsError = false) }
        }
        input.sendSpace()
        insertedText += " "
        sessionInsertedBase = insertedText
    }

    fun enter() {
        if (disposed) return
        if (_state.value.listening || _state.value.preparing || _state.value.translating) {
            cancelLive()
            input.finishComposing()
            insertedText = sessionInsertedBase + Transcript.join(committed, partial)
            _state.update { it.copy(listening = false, preparing = false, translating = false, status = strings.statusIdle(), statusIsError = false) }
        }
        input.sendEnter()
        insertedText += "\n"
        sessionInsertedBase = insertedText
    }

    /** Reloads persisted keyboard preferences when the IME view is shown again (e.g. changed in app settings). */
    fun refreshPreferences() {
        if (disposed || _state.value.listening || _state.value.preparing || _state.value.translating) return
        val storedLang = preferences.keyboardLanguage()
            ?.let { code -> if (code == "auto") Language.AUTO else Language.of(code) }
            ?.takeIf { it == Language.AUTO || repository.catalog.findLanguage(it.code) != null }
            ?: _state.value.language
        val storedTarget = preferences.keyboardTranslateTarget()
            ?.takeIf { it.isNotBlank() }
            ?.let { code -> translateCatalog?.language(code)?.let { Language.of(it.code) } }
        _state.update {
            withResolvedTarget(it.copy(
                language = storedLang,
                detectedLanguage = if (storedLang == Language.AUTO) it.detectedLanguage else storedLang,
                translateEnabled = preferences.keyboardTranslateEnabled(),
                translateTarget = storedTarget,
                numberRow = preferences.keyboardNumberRow(),
                translationAvailable = translateCatalog != null,
                presentationRevision = it.presentationRevision + 1,
            ))
        }
    }

    fun languageLabel(language: Language = _state.value.language): String = strings.languageLabel(language)

    private fun cancelPendingBeforeHide() {
        if (_state.value.preparing) {
            startJob?.cancel()
            startJob = null
            _state.update { it.copy(preparing = false, status = strings.statusIdle(), statusIsError = false) }
        }
        if (_state.value.translating) cancelTranslation()
    }

    fun hide() {
        cancelPendingBeforeHide()
        if (_state.value.listening) stop(commit = true)
        input.hideKeyboard()
    }

    fun openApp() {
        cancelLive()
        input.finishComposing()
        _state.update { it.copy(listening = false, preparing = false, translating = false, status = strings.statusIdle(), statusIsError = false) }
        input.openApp()
    }

    fun onInputViewHidden() {
        cancelPendingBeforeHide()
        if (_state.value.listening) stop(commit = true)
    }

    private fun cancelTranslation() {
        cancelLive()
        input.finishComposing()
        insertedText = sessionInsertedBase + Transcript.join(committed, partial)
        _state.update { it.copy(listening = false, preparing = false, translating = false, status = strings.statusIdle(), statusIsError = false) }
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
        try { translator?.close() } catch (_: Throwable) { }
        translator = null
    }
}
