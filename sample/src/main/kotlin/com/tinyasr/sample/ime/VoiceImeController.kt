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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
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
    /** Replaces [expected] immediately before a collapsed cursor with [replacement] when it matches. */
    fun replaceBeforeCursor(expected: String, replacement: String): Boolean = false
    /** Deletes the word before the cursor (used by swipe-backspace); falls back to backspace when false. */
    fun deleteWord(): Boolean = false
    /** Moves the cursor by [steps] characters (negative left) for spacebar cursor drag. */
    fun moveCursor(steps: Int) {}
    /** Deletes [expected] immediately before the cursor iff it still matches (keyboard-inserted span). */
    fun deleteInsertedText(expected: String): Boolean = false
    fun sendSpace()
    /** Sends Enter; returns true when the field editor action was performed instead of inserting text. */
    fun sendEnter(): Boolean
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
    fun close(): String = "Close"
    fun noLanguagesFound(): String = "No languages found"
    fun done(): String = "Done"
    fun zwnj(): String = "Zero-width non-joiner"
    fun actionSearch(): String = "Search"
    fun actionSend(): String = "Send"
    fun actionNext(): String = "Next"
    fun actionDone(): String = "Done"
    fun actionGo(): String = "Go"
    fun actionPrevious(): String = "Previous"
    fun switchKeyboard(): String = "Switch keyboard"
    fun paste(): String = "Paste from clipboard"
    fun emoji(): String = "Emoji"
    fun localizedName(bcp47: String): String? = null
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
    val typingLayout: ImeTypingLayout = ImeTypingLayout.English,
    val editorAction: ImeEditorAction = ImeEditorAction.Default,
    val inputKind: ImeInputKind = ImeInputKind.Text,
    val suggestions: List<String> = emptyList(),
    /** Background translate-pack download/verification while idle (toolbar shows progress). */
    val prefetching: Boolean = false,
)

/** Visual typing layout of the keyboard (independent from the recognition language). */
enum class ImeTypingLayout { English, Persian }

/** Editor action advertised by the focused field (Enter key adapts and performs it). */
enum class ImeEditorAction { Default, None, Go, Search, Send, Next, Done, Previous }

/** Coarse input type used for editor layout/action decisions. */
enum class ImeInputKind { Text, Number, Phone, Email, Uri, Password }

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
    extraDictionaryWords: Collection<String> = emptyList(),
) {
    val catalog: TinyAsrCatalog get() = repository.catalog
    val translateCatalog: TinyTranslateCatalog? get() = repository.translateCatalog
    private val initialLanguage: Language = preferences.keyboardLanguage()
        ?.let { code -> if (code == "auto") Language.AUTO else Language.of(code) }
        ?.takeIf { it == Language.AUTO || repository.catalog.findLanguage(it.code) != null }
        ?: Language.AUTO
    private fun parseLayout(code: String?): ImeTypingLayout? = when (code) {
        "persian" -> ImeTypingLayout.Persian
        "english" -> ImeTypingLayout.English
        else -> null
    }
    private val initialLayout: ImeTypingLayout = parseLayout(preferences.keyboardLayout())
        ?: if (initialLanguage == Language.PERSIAN) ImeTypingLayout.Persian else ImeTypingLayout.English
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
            typingLayout = initialLayout,
        )
    )
    val state: StateFlow<VoiceImeState> = _state.asStateFlow()

    private var engine: AsrEngine? = null
    private var translator: TranslatorEngine? = null
    private var live: ListeningSession? = null
    private var liveJob: Job? = null
    private var startJob: Job? = null
    private var stopJob: Job? = null
    private var copyJob: Job? = null
    private var activeSessionId = 0L
    private var committed = ""
    private var partial = ""
    private var disposed = false
    private var cachedAsrGeneration: Long = repository.modelGeneration()
    private var cachedTranslatorGeneration: Long = cachedAsrGeneration
    private var metadataGeneration: Long = cachedAsrGeneration
    private var insertedText = ""
    private var sessionInsertedBase = ""
    private var currentWord = ""
    private var previousWord = ""
    private var displayed = ""
    private var prefillJob: Job? = null
    @Volatile private var prefillingTranslation = false
    private var prefillKey: String? = null
    private val suggestionEngine = SuggestionEngine(preferences.userDictionary(), extraDictionaryWords)

    init {
        refreshSuggestions()
        scope.launch {
            repository.progress.collect { p ->
                if (p != null && (_state.value.preparing || _state.value.listening || _state.value.translating || prefillingTranslation)) {
                    _state.update { it.copy(status = strings.statusDownloading(p.assetId, p.bytesDownloaded, p.totalBytes), statusIsError = false) }
                }
            }
        }
    }

    private fun isPersianTyping(): Boolean =
        _state.value.typingLayout == ImeTypingLayout.Persian || _state.value.language == Language.PERSIAN

    private fun refreshSuggestions() {
        val list = suggestionEngine.suggestions(currentWord, isPersianTyping(), 3, previousWord.ifEmpty { null })
        if (_state.value.suggestions != list) _state.update { it.copy(suggestions = list) }
    }

    private fun learnCurrentWord() {
        if (currentWord.isNotEmpty() && suggestionEngine.learn(currentWord, isPersianTyping())) {
            preferences.setUserDictionary(suggestionEngine.exportUserWords())
        }
    }

    private fun resetWord(learn: Boolean = true) {
        if (learn) learnCurrentWord()
        if (currentWord.isNotEmpty()) previousWord = currentWord
        currentWord = ""
        refreshSuggestions()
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
                activeSessionId++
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

    /** Replaces the text shown for the active dictation span without relying on fragile composing spans. */
    private fun showText(text: String) {
        if (displayed.isNotEmpty() && input.replaceBeforeCursor(displayed, text)) {
            displayed = text
            return
        }
        if (text.isNotEmpty()) input.commitText(text)
        displayed = text
    }

    private fun start() {
        if (disposed || _state.value.listening || _state.value.preparing || _state.value.translating) return
        invalidateAsrIfChanged()
        if (!hasMicPermission()) {
            _state.update { it.copy(permissionNeeded = true, status = strings.statusPermission(), statusIsError = false) }
            return
        }
        // Invalidate and stop any previous session still finishing (e.g. quick stop→start tap).
        stopJob?.cancel()
        stopJob = null
        live?.let { previous ->
            live = null
            liveJob?.cancel()
            liveJob = null
            try { previous.cancel() } catch (_: Throwable) { }
        }
        val sid = ++activeSessionId
        val language = _state.value.language
        _state.update { it.copy(preparing = true, permissionNeeded = false, status = strings.statusPreparing(), copied = false, statusIsError = false, detectedLanguage = if (language == Language.AUTO) null else it.detectedLanguage) }
        startJob = scope.launch {
            var created: ListeningSession? = null
            try {
                val eng = ensureEngine(language)
                // Wait for any cancelled previous live pipeline to free its native session/resampler
                // before preparing/switching models on the shared engine.
                eng.awaitSessionClosed()
                currentCoroutineContext().ensureActive()
                prepareEngine(eng, language)
                currentCoroutineContext().ensureActive()
                if (disposed || sid != activeSessionId) return@launch
                val session = eng.startListening(ListeningOptions())
                created = session
                // Cancellation can arrive while the non-suspending startListening call runs: never
                // leave a live microphone session behind after cancel/hide/dispose.
                currentCoroutineContext().ensureActive()
                if (disposed || sid != activeSessionId) {
                    runCatching { session.cancel() }
                    return@launch
                }
                live = session
                committed = ""
                partial = ""
                displayed = ""
                currentWord = ""
                previousWord = ""
                refreshSuggestions()
                sessionInsertedBase = insertedText
                // Close any prior composing span without calling setComposingText(""), which can
                // delete the previous word on real EditableInputConnections.
                input.finishComposing()
                _state.update { withResolvedTarget(it.copy(preparing = false, listening = true, transcript = "", copied = false, status = strings.statusListening(), statusIsError = false)) }
                liveJob?.cancel()
                liveJob = scope.launch { collect(session, sid) }
            } catch (e: CancellationException) {
                created?.let { runCatching { it.cancel() } }
                if (created != null && live === created) live = null
                throw e
            } catch (e: Throwable) {
                if (sid == activeSessionId) {
                    _state.update { it.copy(preparing = false, listening = false, translating = false, status = strings.statusError(strings.error(e)), statusIsError = true) }
                }
            }
        }
    }

    private fun translationPrefetchPair(s: VoiceImeState): Pair<Language, Language>? {
        if (!s.translateEnabled) return null
        val source = effectiveSource(s) ?: when (s.typingLayout) {
            ImeTypingLayout.Persian -> Language.PERSIAN
            ImeTypingLayout.English -> Language.ENGLISH
        }
        val target = resolveImeTranslateTarget(source, s.translateTarget) ?: return null
        if (target.code == source.code || translateCatalog?.resolvePair(source, target) == null) return null
        return source to target
    }

    /** Starts downloading/verifying the active translate direction in the background when translate is on. */
    private fun startTranslationPrefetch() {
        if (disposed) return
        val pair = translationPrefetchPair(_state.value) ?: return
        val key = "${pair.first.code}->${pair.second.code}"
        if (prefillKey == key && prefillJob?.isActive == true) return
        prefillJob?.cancel()
        prefillKey = key
        prefillingTranslation = true
        _state.update { it.copy(prefetching = true) }
        prefillJob = scope.launch {
            var failed: Throwable? = null
            try {
                translateModelSource.resolve(pair.first, pair.second)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                failed = e
            } finally {
                prefillingTranslation = false
            }
            if (disposed || prefillKey != key) return@launch
            val s = _state.value
            if (!s.translateEnabled) {
                _state.update { it.copy(prefetching = false) }
                return@launch
            }
            val busyNow = s.listening || s.preparing || s.translating
            if (failed != null) {
                if (!busyNow) {
                    _state.update { it.copy(prefetching = false, status = strings.statusError(strings.error(failed)), statusIsError = true) }
                } else {
                    _state.update { it.copy(prefetching = false) }
                }
            } else if (!busyNow && !s.statusIsError) {
                _state.update { it.copy(prefetching = false, status = strings.statusIdle(), statusIsError = false) }
            } else {
                _state.update { it.copy(prefetching = false) }
            }
        }
    }

    private fun stopTranslationPrefetch() {
        prefillJob?.cancel()
        prefillJob = null
        prefillKey = null
        prefillingTranslation = false
        if (!disposed && _state.value.prefetching) _state.update { it.copy(prefetching = false) }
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
        try {
            tr.switchPair(source, target)
        } catch (e: Throwable) {
            // A failed pair switch/download must not leave a half-prepared warm translator behind;
            // otherwise later translation attempts can keep failing until the process restarts.
            if (translator === tr) {
                runCatching { tr.close() }
                translator = null
            }
            throw e
        }
        return tr.translate(text, TranslateOptions(beamWidth = 4))
    }

    private suspend fun collect(session: ListeningSession, sid: Long) {
        try {
            session.events.collect { ev ->
                if (disposed || sid != activeSessionId || live !== session) return@collect
                when (ev) {
                    is AsrEvent.Partial -> {
                        partial = ev.text
                        val display = Transcript.join(committed, partial)
                        showText(display)
                        _state.update { it.copy(transcript = display, copied = false) }
                    }
                    is AsrEvent.Commit -> {
                        committed = ev.text
                        partial = ""
                        showText(committed)
                        _state.update { it.copy(transcript = committed, copied = false) }
                    }
                    is AsrEvent.Replace -> {
                        committed = ev.text
                        partial = ""
                        showText(committed)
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
                    is AsrEvent.Completed -> handleCompleted(ev, session, sid)
                    is AsrEvent.Error -> {
                        val display = Transcript.join(committed, partial)
                        showText(display)
                        input.finishComposing()
                        displayed = ""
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
            if (sid == activeSessionId && live === session) {
                _state.update { it.copy(listening = false, preparing = false, translating = false, status = strings.statusError(strings.error(e)), statusIsError = true) }
            }
        } finally {
            if (sid == activeSessionId && live === session) {
                live = null
                liveJob = null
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

    private fun isCurrentSession(session: ListeningSession, sid: Long): Boolean =
        !disposed && sid == activeSessionId && live === session

    private suspend fun handleCompleted(ev: AsrEvent.Completed, session: ListeningSession, sid: Long) {
        if (!isCurrentSession(session, sid)) return
        val sourceText = ev.result.text
        committed = sourceText
        partial = ""
        showText(sourceText)
        val source = ev.result.language.language
        val s0 = _state.value
        val newLanguage = if (s0.language == Language.AUTO) s0.language else source
        val detected = if (s0.language == Language.AUTO) source else s0.detectedLanguage
        val base = withResolvedTarget(s0.copy(language = newLanguage, detectedLanguage = detected))
        val target = base.resolvedTarget
        val wantTranslate = base.translateEnabled && sourceText.isNotBlank()
        if (!wantTranslate) {
            input.finishComposing()
            displayed = ""
            insertedText = sessionInsertedBase + sourceText
            currentWord = ""
            previousWord = ""
            refreshSuggestions()
            _state.update { base.copy(transcript = sourceText, listening = false, preparing = false, translating = false, copied = false, status = strings.statusIdle(), statusIsError = false) }
            return
        }
        if (target == null || target.code == source.code || translateCatalog?.resolvePair(source, target) == null) {
            input.finishComposing()
            displayed = ""
            insertedText = sessionInsertedBase + sourceText
            val msg = if (target == null || target.code == source.code) strings.translationSameLanguage()
            else strings.error(TinyAsrException.UnsupportedLanguage(source.code))
            _state.update { base.copy(transcript = sourceText, listening = false, preparing = false, translating = false, copied = false, status = strings.statusError(msg), statusIsError = true) }
            return
        }
        _state.update { base.copy(transcript = sourceText, listening = false, preparing = false, translating = true, copied = false, status = strings.statusTranslating(), statusIsError = false) }
        try {
            val translated = translateText(sourceText, source, target)
            currentCoroutineContext().ensureActive()
            if (!isCurrentSession(session, sid)) return
            committed = translated
            showText(translated)
            input.finishComposing()
            displayed = ""
            insertedText = sessionInsertedBase + translated
            currentWord = ""
            previousWord = ""
            _state.update { it.copy(transcript = translated, translating = false, listening = false, preparing = false, copied = false, status = strings.statusIdle(), statusIsError = false, suggestions = suggestionEngine.suggestions("", isPersianTyping(), 3)) }
        } catch (e: CancellationException) {
            input.finishComposing()
            throw e
        } catch (e: Throwable) {
            if (!isCurrentSession(session, sid)) return
            showText(sourceText)
            input.finishComposing()
            displayed = ""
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
            stopJob?.cancel()
            stopJob = null
            if (_state.value.preparing) _state.update { it.copy(preparing = false, status = strings.statusIdle(), statusIsError = false) }
            return
        }
        val job = liveJob
        val sid = activeSessionId
        _state.update { it.copy(listening = false, status = strings.statusIdle(), statusIsError = false) }
        stopJob?.cancel()
        stopJob = scope.launch {
            try {
                if (commit) {
                    session.stop()
                    job?.join()
                } else {
                    session.cancel()
                    job?.cancel()
                    if (sid == activeSessionId && live === session) {
                        live = null
                        liveJob = null
                        _state.update { it.copy(listening = false, preparing = false, translating = false, status = strings.statusIdle(), statusIsError = false) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (sid == activeSessionId && live === session) {
                    _state.update { it.copy(status = strings.statusError(strings.error(e)), statusIsError = true) }
                }
            }
        }
    }

    fun clear() {
        cancelLive()
        stopTranslationPrefetch()
        copyJob?.cancel()
        copyJob = null
        // Drop any active composing span first, then remove the committed keyboard-inserted suffix
        // only if it still sits right before the cursor (never delete unrelated user text).
        input.finishComposing()
        if (displayed.isNotEmpty()) {
            input.replaceBeforeCursor(displayed, "")
            displayed = ""
        }
        if (insertedText.isNotEmpty()) {
            input.deleteInsertedText(insertedText)
            insertedText = ""
        }
        sessionInsertedBase = ""
        committed = ""
        partial = ""
        currentWord = ""
        previousWord = ""
        refreshSuggestions()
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
        val nextLayout = when (language) {
            Language.PERSIAN -> ImeTypingLayout.Persian
            Language.AUTO -> _state.value.typingLayout
            else -> ImeTypingLayout.English
        }
        if (nextLayout != _state.value.typingLayout) {
            preferences.setKeyboardLayout(if (nextLayout == ImeTypingLayout.Persian) "persian" else "english")
        }
        previousWord = ""
        _state.update {
            withResolvedTarget(it.copy(
                language = language,
                detectedLanguage = if (language == Language.AUTO) null else language,
                typingLayout = nextLayout,
                status = strings.statusIdle(), statusIsError = false,
            ))
        }
        refreshSuggestions()
        if (_state.value.translateEnabled) startTranslationPrefetch()
    }

    /** Persists the user's explicit typing layout (Latin/Persian) independent from auto-detected speech language. */
    fun setTypingLayout(layout: ImeTypingLayout) {
        if (disposed) return
        preferences.setKeyboardLayout(if (layout == ImeTypingLayout.Persian) "persian" else "english")
        previousWord = ""
        _state.update { it.copy(typingLayout = layout) }
        refreshSuggestions()
        if (_state.value.translateEnabled) startTranslationPrefetch()
    }

    /** Advertises the focused field's editor action/input type so Enter and default pages can adapt. */
    fun setEditorInfo(action: ImeEditorAction, kind: ImeInputKind) {
        if (disposed) return
        _state.update { it.copy(editorAction = action, inputKind = kind) }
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
        if (enabled) startTranslationPrefetch() else stopTranslationPrefetch()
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
        if (_state.value.translateEnabled) startTranslationPrefetch()
    }

    fun setNumberRow(enabled: Boolean) {
        if (disposed) return
        preferences.setKeyboardNumberRow(enabled)
        _state.update { it.copy(numberRow = enabled) }
    }

    private fun abortDictationForEdit() {
        val active = _state.value.listening || _state.value.preparing || _state.value.translating ||
            live != null || stopJob?.isActive == true
        if (!active) return
        val display = Transcript.join(committed, partial)
        cancelLive()
        input.finishComposing()
        displayed = ""
        insertedText = sessionInsertedBase + display
        _state.update { it.copy(listening = false, preparing = false, translating = false, status = strings.statusIdle(), statusIsError = false) }
    }

    /** Manual letter/symbol typing: stops active dictation/translation, keeps composed text and commits the key. */
    fun type(text: String) {
        if (disposed) return
        abortDictationForEdit()
        input.commitText(text)
        insertedText += text
        sessionInsertedBase = insertedText
        if (text.length == 1 && Character.isLetter(text[0])) {
            currentWord += text
        } else if (text.isNotEmpty() && text.all { Character.isLetter(it) }) {
            currentWord = text
        } else {
            resetWord(learn = true)
        }
        refreshSuggestions()
    }

    /** Pastes the current primary clipboard text at the cursor (cancelling active dictation). */
    fun paste() {
        if (disposed) return
        val text = clipboard.read()?.trim()?.take(20_000) ?: return
        if (text.isEmpty()) return
        abortDictationForEdit()
        input.commitText(text)
        insertedText += text
        sessionInsertedBase = insertedText
        currentWord = ""
        previousWord = ""
        refreshSuggestions()
    }

    /** Deletes the word before the cursor (swipe-backspace gesture); falls back to backspace. */
    fun deleteWord() {
        if (disposed) return
        abortDictationForEdit()
        if (input.deleteWord()) {
            currentWord = ""
            insertedText = dropLastWord(insertedText)
            sessionInsertedBase = insertedText
            val cur = _state.value.transcript
            if (cur.isNotEmpty()) _state.update { it.copy(transcript = dropLastWord(cur), copied = false) }
            refreshSuggestions()
        } else {
            backspace()
        }
    }

    /** Moves the field cursor by [steps] characters (negative = left) for the spacebar drag gesture. */
    fun moveCursor(steps: Int) {
        if (disposed || steps == 0) return
        abortDictationForEdit()
        input.moveCursor(steps)
        currentWord = ""
        refreshSuggestions()
    }

    private fun dropLastWord(text: String): String {
        var end = text.length
        while (end > 0 && text[end - 1].isWhitespace()) end--
        var start = end
        while (start > 0 && !text[start - 1].isWhitespace()) start--
        return if (start == end) text.substring(0, end) else text.substring(0, start)
    }

    /** Replaces the current word with [word] (suggestion chip) and appends a space. */
    fun applySuggestion(word: String) {
        if (disposed || word.isBlank()) return
        abortDictationForEdit()
        val suffix = word.trim() + " "
        val replaced = currentWord.isNotEmpty() && input.replaceBeforeCursor(currentWord, suffix)
        if (replaced) {
            insertedText = insertedText.dropLast(currentWord.length) + suffix
        } else {
            input.commitText(suffix)
            insertedText += suffix
        }
        sessionInsertedBase = insertedText
        if (suggestionEngine.learn(word, isPersianTyping())) {
            preferences.setUserDictionary(suggestionEngine.exportUserWords())
        }
        previousWord = SuggestionEngine.normalizeWord(word).orEmpty()
        currentWord = ""
        refreshSuggestions()
    }

    /** Backspace always works: cancels live dictation/translation first, finishes composing, then deletes one char. */
    fun backspace() {
        if (disposed) return
        abortDictationForEdit()
        input.deleteBackward()
        if (currentWord.isNotEmpty()) {
            val drop = if (currentWord.length >= 2 && Character.isLowSurrogate(currentWord.last()) && Character.isHighSurrogate(currentWord[currentWord.length - 2])) 2 else 1
            currentWord = currentWord.dropLast(drop)
        }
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
        refreshSuggestions()
    }

    fun space() {
        if (disposed) return
        abortDictationForEdit()
        if (currentWord.isNotEmpty()) {
            val correction = suggestionEngine.autoCorrect(currentWord, isPersianTyping())
            if (correction != null && correction != currentWord && input.replaceBeforeCursor(currentWord, correction)) {
                insertedText = insertedText.dropLast(currentWord.length) + correction
                currentWord = correction
            }
        }
        resetWord(learn = true)
        input.sendSpace()
        insertedText += " "
        sessionInsertedBase = insertedText
        refreshSuggestions()
    }

    fun enter() {
        if (disposed) return
        abortDictationForEdit()
        resetWord(learn = true)
        previousWord = ""
        refreshSuggestions()
        val performed = input.sendEnter()
        if (performed) {
            // Editor action submitted/navigated; don't track a phantom newline span.
            insertedText = ""
            sessionInsertedBase = ""
            _state.update { it.copy(transcript = "", copied = false) }
        } else {
            insertedText += "\n"
            sessionInsertedBase = insertedText
        }
    }

    /** Reloads persisted keyboard preferences when the IME view is shown again (e.g. changed in app settings). */
    fun refreshPreferences() {
        if (disposed || _state.value.listening || _state.value.preparing || _state.value.translating) return
        val permitted = hasMicPermission()
        val storedLang = preferences.keyboardLanguage()
            ?.let { code -> if (code == "auto") Language.AUTO else Language.of(code) }
            ?.takeIf { it == Language.AUTO || repository.catalog.findLanguage(it.code) != null }
            ?: _state.value.language
        val storedLayout = parseLayout(preferences.keyboardLayout())
            ?: when (storedLang) {
                Language.PERSIAN -> ImeTypingLayout.Persian
                Language.ENGLISH -> ImeTypingLayout.English
                else -> _state.value.typingLayout
            }
        val storedTarget = preferences.keyboardTranslateTarget()
            ?.takeIf { it.isNotBlank() }
            ?.let { code -> translateCatalog?.language(code)?.let { Language.of(it.code) } }
        _state.update {
            val permissionNeeded = it.permissionNeeded && !permitted
            withResolvedTarget(it.copy(
                language = storedLang,
                detectedLanguage = if (storedLang == Language.AUTO) it.detectedLanguage else storedLang,
                typingLayout = storedLayout,
                translateEnabled = preferences.keyboardTranslateEnabled(),
                translateTarget = storedTarget,
                numberRow = preferences.keyboardNumberRow(),
                translationAvailable = translateCatalog != null,
                permissionNeeded = permissionNeeded,
                status = when {
                    permissionNeeded -> strings.statusPermission()
                    it.statusIsError -> it.status
                    else -> strings.statusIdle()
                },
                presentationRevision = it.presentationRevision + 1,
            ))
        }
        if (_state.value.translateEnabled) startTranslationPrefetch()
    }

    /**
     * Focus moved to another text field: drop stale inserted-span tracking and stop any dictation
     * so speech from the previous field can never leak into the new one and Clear cannot delete
     * unrelated text in the new field.
     */
    fun onInputTargetChanged() {
        if (disposed) return
        cancelLive()
        input.finishComposing()
        displayed = ""
        insertedText = ""
        sessionInsertedBase = ""
        committed = ""
        partial = ""
        currentWord = ""
        previousWord = ""
        _state.update {
            it.copy(
                listening = false, preparing = false, translating = false,
                transcript = "", copied = false,
                suggestions = suggestionEngine.suggestions("", isPersianTyping(), 3),
                status = if (it.permissionNeeded) strings.statusPermission() else strings.statusIdle(),
                statusIsError = false,
            )
        }
    }

    /** Re-renders locale/theme strings without touching persisted state (e.g. configuration change). */
    fun refreshPresentation() {
        if (disposed) return
        _state.update { it.copy(presentationRevision = it.presentationRevision + 1) }
    }

    fun languageLabel(language: Language = _state.value.language): String = strings.languageLabel(language)

    private fun cancelPendingBeforeHide() {
        if (_state.value.preparing) {
            startJob?.cancel()
            startJob = null
            activeSessionId++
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
        displayed = ""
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
        displayed = ""
        insertedText = sessionInsertedBase + Transcript.join(committed, partial)
        _state.update { it.copy(listening = false, preparing = false, translating = false, status = strings.statusIdle(), statusIsError = false) }
    }

    private fun cancelLive() {
        activeSessionId++
        val session = live
        live = null
        if (session != null) {
            try { session.cancel() } catch (_: Throwable) { }
        }
        liveJob?.cancel()
        liveJob = null
        startJob?.cancel()
        startJob = null
        stopJob?.cancel()
        stopJob = null
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        cancelLive()
        stopTranslationPrefetch()
        copyJob?.cancel()
        copyJob = null
        try { engine?.close() } catch (_: Throwable) { }
        engine = null
        try { translator?.close() } catch (_: Throwable) { }
        translator = null
    }
}
