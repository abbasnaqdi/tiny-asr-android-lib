package com.tinyasr.sample.ime

import com.tinyasr.android.AsrEvent
import com.tinyasr.android.Language
import com.tinyasr.android.LanguageInfo
import com.tinyasr.android.ListeningOptions
import com.tinyasr.android.ListeningSession
import com.tinyasr.android.ModelFiles
import com.tinyasr.android.PrepareProgress
import com.tinyasr.android.RecognitionMode
import com.tinyasr.android.TinyAsrCatalog
import com.tinyasr.android.TinyAsrConfig
import com.tinyasr.android.TinyAsrException
import com.tinyasr.android.TranscriptionResult
import com.tinyasr.sample.domain.AppLanguage
import com.tinyasr.sample.domain.AppPreferences
import com.tinyasr.sample.domain.AsrEngine
import com.tinyasr.sample.domain.AudioSource
import com.tinyasr.sample.domain.ClipboardWriter
import com.tinyasr.sample.domain.DownloadProgress
import com.tinyasr.sample.domain.InstalledModel
import com.tinyasr.sample.domain.ModelRepository
import com.tinyasr.sample.domain.ModelResolution
import com.tinyasr.sample.domain.ThemeMode
import com.tinyasr.sample.domain.Transcript
import com.tinyasr.sample.domain.TranslatorEngine
import com.tinyasr.android.TranslateConfig
import com.tinyasr.android.TranslateFiles
import com.tinyasr.android.TranslateModelSource
import com.tinyasr.android.TranslateOptions
import com.tinyasr.android.TranslatePair
import com.tinyasr.android.TinyTranslateCatalog
import com.tinyasr.android.loadTinyTranslateCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.InputStream

class VoiceImeControllerTest {
    private val catalog: TinyAsrCatalog = com.tinyasr.android.loadTinyAsrCatalog()
    private val faInfo: LanguageInfo = catalog.findLanguage("fa")!!

    private fun TestScope.newScope(): CoroutineScope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler))

    private class FakeRepository(cat: TinyAsrCatalog) : ModelRepository {
        override val catalog: TinyAsrCatalog = cat
        override val translateCatalog: TinyTranslateCatalog? = loadTinyTranslateCatalog()
        override val modelDirectory: File = File("/tmp/ime-models")
        override val progress = MutableStateFlow<DownloadProgress?>(null)
        override fun resolve(language: Language, packId: String?): ModelResolution = ModelResolution.Unsupported(language.code)
        override fun installed(assetId: String): InstalledModel? = null
        override fun installedPacks(): List<String> = emptyList()
        override fun cacheSizeBytes(): Long = 0
        override suspend fun ensurePack(packId: String, onProgress: (DownloadProgress) -> Unit): InstalledModel = error("unused")
        override suspend fun ensureComponent(componentId: String, onProgress: (DownloadProgress) -> Unit): InstalledModel = error("unused")
        override suspend fun installFromFile(assetId: String, source: File, onProgress: (DownloadProgress) -> Unit): InstalledModel = error("unused")
        override suspend fun installFromUrl(assetId: String, url: String, onProgress: (DownloadProgress) -> Unit): InstalledModel = error("unused")
        override suspend fun installFromStream(assetId: String, input: InputStream, onProgress: (DownloadProgress) -> Unit): InstalledModel = error("unused")
        override suspend fun installFromAssets(assetPath: String, onProgress: (DownloadProgress) -> Unit): InstalledModel = error("unused")
        override fun delete(assetId: String) = false
        override fun deletePack(packId: String) = false
        override fun clearAll() = false
        var generation = 0L
        var refreshCalls = 0
        override fun modelGeneration(): Long = generation
        override fun refreshModelMetadata() { refreshCalls++ }
    }

    private class FakeInput : ImeInput {
        val calls = mutableListOf<String>()
        var lastComposing: String? = null
        var field = ""
        private var composingActive = false
        private var composingBase = 0
        override fun setComposing(text: String) {
            if (!composingActive) { composingBase = field.length; composingActive = true }
            field = field.substring(0, composingBase.coerceAtMost(field.length)) + text
            lastComposing = text; calls.add("compose:$text")
        }
        override fun finishComposing() { composingActive = false; calls.add("finish") }
        override fun commitText(text: String) {
            if (composingActive) finishComposing()
            field += text
            calls.add("commit:$text")
        }
        override fun deleteBackward() {
            if (field.isNotEmpty()) {
                val n = if (field.length >= 2 && Character.isLowSurrogate(field.last()) && Character.isHighSurrogate(field[field.length - 2])) 2 else 1
                field = field.dropLast(n)
            }
            calls.add("back")
        }
        override fun deleteInsertedText(expected: String): Boolean {
            calls.add("deleteInserted:$expected")
            if (expected.isEmpty()) return false
            if (!field.endsWith(expected)) return false
            field = field.dropLast(expected.length)
            return true
        }
        override fun replaceBeforeCursor(expected: String, replacement: String): Boolean {
            calls.add("replace:$expected->$replacement")
            if (expected.isEmpty() || !field.endsWith(expected)) return false
            field = field.dropLast(expected.length) + replacement
            return true
        }
        override fun deleteWord(): Boolean {
            calls.add("deleteWord")
            var end = field.length
            while (end > 0 && field[end - 1].isWhitespace()) end--
            var start = end
            while (start > 0 && !field[start - 1].isWhitespace()) start--
            if (start == end) return false
            field = field.substring(0, start)
            return true
        }
        override fun moveCursor(steps: Int) { calls.add("move:$steps") }
        override fun sendSpace() { field += " "; calls.add("space") }
        var editorActionPerformed = false
        override fun sendEnter(): Boolean {
            calls.add("enter")
            if (editorActionPerformed) { calls.add("editorAction"); return true }
            field += "\n"
            return false
        }
        override fun hideKeyboard() { calls.add("hide") }
        override fun openApp() { calls.add("openApp") }
    }

    private class FakeClipboard(var ok: Boolean = true) : ClipboardWriter {
        val copies = mutableListOf<Pair<String, String>>()
        var readText: String? = null
        override fun copy(label: String, text: String): Boolean { if (ok) copies.add(label to text); return ok }
        override fun read(): String? = readText
    }

    private class FakeStrings : ImeStrings {
        var idle = "idle"
        override fun statusIdle() = idle
        override fun statusListening() = "listening"
        override fun statusPreparing() = "preparing"
        override fun statusTranslating() = "translating"
        override fun statusDownloading(assetId: String, downloaded: Long, total: Long) = "downloading:$assetId:$downloaded/$total"
        override fun statusPermission() = "permission"
        override fun statusError(message: String) = "error:$message"
        override fun error(throwable: Throwable) = throwable.message ?: "err"
        override fun empty() = "empty"
        override fun copy() = "copy"
        override fun copied() = "copied"
        override fun clear() = "clear"
        override fun micStart() = "micStart"
        override fun micStop() = "micStop"
        override fun space() = "space"
        override fun backspace() = "backspace"
        override fun enter() = "enter"
        override fun hide() = "hide"
        override fun languageLabel(language: Language) = when (language) {
            Language.AUTO -> "auto"; Language.ENGLISH -> "en"; Language.PERSIAN -> "fa"; else -> language.code
        }
        override fun openApp() = "open"
        override fun transcriptLabel() = "Transcript"
        override fun languageTitle() = "Language"
        override fun searchLanguages() = "Search"
        override fun automaticTitle() = "Automatic"
        override fun shift() = "Shift"
        override fun capsLock() = "Caps lock"
        override fun letters() = "Letters"
        override fun symbols() = "Symbols"
        override fun switchLayout() = "Switch layout"
        override fun languageButtonLabel() = "Voice language"
        override fun numbersKey() = "Numbers"
        override fun translate() = "Translate"
        override fun translateSpeechDesc() = "Translate speech"
        override fun translateOnDesc() = "Translate on"
        override fun translateOffDesc() = "Translate off"
        override fun translateTargetTitle() = "Translate to"
        override fun translateAutoTarget() = "Auto target"
        override fun translateTargetButtonLabel() = "Target"
        override fun options() = "Options"
        override fun numberRow() = "Number row"
        override fun keyboardOptionsTitle() = "Keyboard options"
        override fun layoutEnglish() = "English"
        override fun layoutPersian() = "Persian"
    }

    private class FakePrefs(var keyboardLang: String? = null) : AppPreferences {
        var theme = ThemeMode.System
        var appLang = AppLanguage.English
        var kbTranslate = false
        var kbTranslateTarget: String? = null
        var kbNumberRow = true
        var kbLayout: String? = null
        var dict = emptySet<String>()
        override fun keyboardLayout(): String? = kbLayout
        override fun setKeyboardLayout(layout: String) { kbLayout = layout }
        override fun userDictionary(): Set<String> = dict
        override fun setUserDictionary(words: Set<String>) { dict = words }
        override fun themeMode(): ThemeMode = theme
        override fun setThemeMode(mode: ThemeMode) { theme = mode }
        override fun appLanguage(): AppLanguage = appLang
        override fun setAppLanguage(language: AppLanguage) { appLang = language }
        override fun keyboardLanguage(): String? = keyboardLang
        override fun setKeyboardLanguage(code: String) { keyboardLang = code }
        override fun keyboardTranslateEnabled(): Boolean = kbTranslate
        override fun setKeyboardTranslateEnabled(enabled: Boolean) { kbTranslate = enabled }
        override fun keyboardTranslateTarget(): String? = kbTranslateTarget
        override fun setKeyboardTranslateTarget(code: String?) { kbTranslateTarget = code }
        override fun keyboardNumberRow(): Boolean = kbNumberRow
        override fun setKeyboardNumberRow(enabled: Boolean) { kbNumberRow = enabled }
    }

    private class FakeSession : ListeningSession {
        private val ch = Channel<AsrEvent>(Channel.UNLIMITED)
        override val events: Flow<AsrEvent> = ch.receiveAsFlow()
        private val l = MutableStateFlow<LanguageInfo?>(null)
        override val language: StateFlow<LanguageInfo?> = l.asStateFlow()
        var stopped = false
        var cancelled = false
        var stopError: Throwable? = null
        var stopBlock: (suspend () -> Unit)? = null
        fun emit(e: AsrEvent) { ch.trySend(e) }
        fun finish() { ch.close() }
        override suspend fun stop() {
            stopped = true
            stopBlock?.invoke()
            ch.close()
            stopError?.let { throw it }
        }
        override suspend fun switchLanguage(language: Language, onProgress: (PrepareProgress) -> Unit): LanguageInfo? = null
        override fun cancel() { cancelled = true; ch.close() }
    }

    private class FakeEngine(val config: TinyAsrConfig) : AsrEngine {
        override var isPrepared = false
        override var preparedLanguage: LanguageInfo? = null
        override var currentLanguage: Language = config.language
        var closed = false
        var prepareCalls = 0
        var switchCalls = 0
        var startCalls = 0
        var session = FakeSession()
        var prepareError: Throwable? = null
        var prepareBlock: (suspend ((PrepareProgress) -> Unit) -> Unit)? = null
        var startError: Throwable? = null
        var switchBlock: (suspend (Language, (PrepareProgress) -> Unit) -> Unit)? = null
        override suspend fun prepare(onProgress: (PrepareProgress) -> Unit) {
            prepareCalls++
            prepareError?.let { throw it }
            prepareBlock?.let { it(onProgress); return }
            onProgress(PrepareProgress.Loading(null)); onProgress(PrepareProgress.Ready(null))
            isPrepared = true
        }
        override suspend fun switchLanguage(language: Language, onProgress: (PrepareProgress) -> Unit): LanguageInfo? {
            switchCalls++
            switchBlock?.let { it(language, onProgress); return null }
            currentLanguage = language; isPrepared = false; return null
        }
        override suspend fun transcribe(source: AudioSource, options: com.tinyasr.android.TranscribeOptions, onProgress: (com.tinyasr.android.TranscriptionProgress) -> Unit): TranscriptionResult = error("unused")
        override fun startListening(options: ListeningOptions): ListeningSession {
            startCalls++
            startError?.let { throw it }
            session = FakeSession()
            return session
        }
        override suspend fun unload() {}
        override fun close() { closed = true }
    }

    private class FakeTranslator(override val catalog: TinyTranslateCatalog) : TranslatorEngine {
        val pairs = mutableListOf<String>()
        val calls = mutableListOf<String>()
        var out = "translated"
        var translateError: Throwable? = null
        var switchError: Throwable? = null
        var translateBlock: (suspend (String) -> String)? = null
        var closed = false
        override var isPrepared = false
        override var preparedPair: TranslatePair? = null
        override suspend fun prepare() { isPrepared = true }
        override suspend fun switchPair(source: Language, target: Language) {
            switchError?.let { throw it }
            pairs.add("${source.code}->${target.code}")
            preparedPair = catalog.resolvePair(source, target)
            isPrepared = true
        }
        override suspend fun translate(text: String, options: TranslateOptions): String {
            calls.add("$text|${options.beamWidth}")
            translateBlock?.let { return it(text) }
            translateError?.let { throw it }
            return out
        }
        override suspend fun unload() { isPrepared = false; preparedPair = null }
        override fun close() { closed = true }
    }

    private val nullTranslateSource = object : TranslateModelSource {
        override suspend fun resolve(source: Language, target: Language): TranslateFiles? = null
    }

    private class Harness(scope: CoroutineScope, val repo: ModelRepository, val catalog: TinyAsrCatalog) {
        val input = FakeInput()
        val clipboard = FakeClipboard()
        val strings = FakeStrings()
        val prefs = FakePrefs()
        var permission = true
        var engine: FakeEngine? = null
        var translator: FakeTranslator? = null
        var factoryCalls = 0
        var translatorFactoryCalls = 0
        val configs = mutableListOf<TinyAsrConfig>()
        val translateConfigs = mutableListOf<TranslateConfig>()
        var controller = VoiceImeController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource {
                override suspend fun resolve(language: Language): ModelFiles? = null
            },
            translateModelSource = object : TranslateModelSource {
                override suspend fun resolve(source: Language, target: Language): TranslateFiles? = null
            },
            engineFactory = { cfg -> factoryCalls++; configs.add(cfg); FakeEngine(cfg).also { engine = it } },
            translatorFactory = { cfg -> translatorFactoryCalls++; translateConfigs.add(cfg); FakeTranslator(loadTinyTranslateCatalog()).also { translator = it } },
            preferences = prefs,
            clipboard = clipboard,
            strings = strings,
            input = input,
            scope = scope,
            hasMicPermission = { permission },
        )
    }

    private fun Harness.restart(scope: CoroutineScope, repo: ModelRepository, catalog: TinyAsrCatalog) {
        controller.dispose()
        controller = VoiceImeController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            translateModelSource = object : TranslateModelSource { override suspend fun resolve(source: Language, target: Language): TranslateFiles? = null },
            engineFactory = { cfg -> factoryCalls++; configs.add(cfg); FakeEngine(cfg).also { engine = it } },
            translatorFactory = { cfg -> translatorFactoryCalls++; translateConfigs.add(cfg); FakeTranslator(loadTinyTranslateCatalog()).also { translator = it } },
            preferences = prefs,
            clipboard = clipboard,
            strings = strings,
            input = input,
            scope = scope,
            hasMicPermission = { permission },
        )
    }

    @Test fun initialAndPermissionFlow() = runTest {
        val h = Harness(newScope(), FakeRepository(catalog), catalog)
        assertEquals("idle", h.controller.state.value.status)
        assertEquals(Language.AUTO, h.controller.state.value.language)
        assertEquals("auto", h.controller.languageLabel())
        assertEquals("en", h.controller.languageLabel(Language.ENGLISH))
        h.permission = false
        h.controller.onMicClick(); advanceUntilIdle()
        assertTrue(h.controller.state.value.permissionNeeded)
        assertEquals("permission", h.controller.state.value.status)
        assertEquals(0, h.factoryCalls)
        // permission granted, engine writes
        h.permission = true
        h.controller.onMicClick(); advanceUntilIdle()
        assertTrue(h.controller.state.value.listening)
        assertEquals("listening", h.controller.state.value.status)
        val eng = h.engine!!
        assertEquals(RecognitionMode.Fast, eng.config.recognitionMode)
        assertFalse(eng.config.paragraphing)
        assertEquals(Language.AUTO, eng.config.language)
        assertEquals(1, eng.prepareCalls)
        assertEquals(0, eng.switchCalls)
        assertEquals(1, eng.startCalls)
        assertEquals(1, h.factoryCalls)
        assertTrue(h.controller.state.value.listening)
        // second click stops
        h.controller.onMicClick(); advanceUntilIdle()
        assertFalse(h.controller.state.value.listening)
        assertTrue(eng.session.stopped)
        assertEquals("idle", h.controller.state.value.status)
    }

    @Test fun engineReuseSwitchLanguageAndPrepareFailure() = runTest {
        val h = Harness(newScope(), FakeRepository(catalog), catalog)
        h.controller.onMicClick(); advanceUntilIdle()
        val eng = h.engine!!
        val firstSession = eng.session
        firstSession.finish(); advanceUntilIdle()
        // explicit english: switchLanguage called, then prepare because switch sets isPrepared=false
        h.controller.onMicClick(); advanceUntilIdle() // stop? state listening false after finish? maybe status idle but controller listening true until finish; stop first
        // ensure stopped
        h.controller.onMicClick(); advanceUntilIdle()
        h.controller.cycleLanguage(); assertEquals(Language.ENGLISH, h.controller.state.value.language)
        h.controller.onMicClick(); advanceUntilIdle()
        val eng2 = h.engine
        assertSame(eng2, eng)
        assertEquals(1, eng.switchCalls)
        assertEquals(Language.ENGLISH, eng.currentLanguage)
        assertTrue(eng.isPrepared)
        // switch block progress callbacks
        h.controller.onMicClick(); advanceUntilIdle() // stop current
        h.controller.cycleLanguage(); assertEquals(Language.PERSIAN, h.controller.state.value.language)
        eng.switchBlock = { _, progress ->
            progress(PrepareProgress.Loading(faInfo))
            assertEquals("preparing", h.controller.state.value.status)
            progress(PrepareProgress.Ready(faInfo))
        }
        h.controller.onMicClick(); advanceUntilIdle()
        assertEquals(2, eng.switchCalls)
        // prepare failure
        h.controller.onMicClick(); advanceUntilIdle() // stop
        h.controller.cycleLanguage(); assertEquals(Language.AUTO, h.controller.state.value.language)
        eng.switchBlock = null
        eng.prepareError = RuntimeException("prep")
        // force not prepared after switch
        h.controller.onMicClick(); advanceUntilIdle()
        assertTrue(h.controller.state.value.status.startsWith("error:prep"))
        assertFalse(h.controller.state.value.listening)
        assertFalse(h.controller.state.value.preparing)
    }

    @Test fun prepareBlockProgressAndCancelDuringPrepare() = runTest {
        val h = Harness(newScope(), FakeRepository(catalog), catalog)
        h.engine?.let { }
        // engine created only on mic click; set factory via config? start and use prepareBlock on resulting engine
        // create via first click but block prepared after creation impossible; instead use custom engine created through first quick session.
        h.controller.onMicClick(); advanceUntilIdle()
        h.controller.onMicClick(); advanceUntilIdle() // stop
        val eng = h.engine!!
        eng.isPrepared = false
        eng.prepareBlock = { progress ->
            progress(PrepareProgress.Loading(null))
            assertEquals("preparing", h.controller.state.value.status)
            kotlinx.coroutines.awaitCancellation()
        }
        h.controller.onMicClick(); advanceUntilIdle()
        assertTrue(h.controller.state.value.preparing)
        assertEquals("preparing", h.controller.state.value.status)
        // tapping mic cancels preparing
        h.controller.onMicClick(); advanceUntilIdle()
        assertFalse(h.controller.state.value.preparing)
        assertEquals("idle", h.controller.state.value.status)
        // repository progress updates status while preparing
        eng.prepareBlock = { progress ->
            progress(PrepareProgress.Loading(null))
            (h.controller as Any) // no-op
            kotlinx.coroutines.awaitCancellation()
        }
        // Repository progress while preparing: use fresh controller with repo flow
        val repo = FakeRepository(catalog)
        h.restart(newScope(), repo, catalog)
        h.controller.onMicClick(); advanceUntilIdle()
        h.controller.stop(); advanceUntilIdle()
        val eng3 = h.engine!!
        eng3.isPrepared = false
        eng3.prepareBlock = { progress ->
            progress(PrepareProgress.Loading(null))
            repo.progress.value = DownloadProgress("fa", 50, 100, 0.5f, com.tinyasr.sample.domain.DownloadPhase.DOWNLOADING)
            kotlinx.coroutines.awaitCancellation()
        }
        h.controller.onMicClick(); advanceUntilIdle()
        assertTrue(h.controller.state.value.preparing)
        assertEquals("downloading:fa:50/100", h.controller.state.value.status)
        repo.progress.value = null
        h.controller.onMicClick(); advanceUntilIdle()
        assertFalse(h.controller.state.value.preparing)
    }

    @Test fun liveEventsUpdateComposingAndCommit() = runTest {
        val h = Harness(newScope(), FakeRepository(catalog), catalog)
        h.controller.onMicClick(); advanceUntilIdle()
        val session = h.engine!!.session
        assertTrue(h.input.calls.contains("finish"))
        session.emit(AsrEvent.Partial(emptyList(), emptyList(), "", "", "سلام"))
        advanceUntilIdle()
        assertEquals("سلام", h.controller.state.value.transcript)
        assertEquals("سلام", h.input.field)
        assertFalse(h.controller.state.value.copied)
        session.emit(AsrEvent.Commit(emptyList(), "سلام دنیا"))
        advanceUntilIdle()
        assertEquals("سلام دنیا", h.controller.state.value.transcript)
        session.emit(AsrEvent.Replace(emptyList(), "سلام"))
        advanceUntilIdle()
        assertEquals("سلام", h.controller.state.value.transcript)
        session.emit(AsrEvent.EndOfTurn(1f, 0.9f))
        session.emit(AsrEvent.LanguageDetected(faInfo, 0.9f))
        session.emit(AsrEvent.LanguageChanged(faInfo))
        advanceUntilIdle()
        assertEquals(Language.PERSIAN, h.controller.state.value.language)
        session.emit(AsrEvent.ModelPreparing(faInfo, PrepareProgress.Loading(faInfo)))
        advanceUntilIdle()
        assertEquals("preparing", h.controller.state.value.status)
        session.emit(AsrEvent.ModelPreparing(faInfo, PrepareProgress.Ready(faInfo)))
        advanceUntilIdle()
        // listening state remains true until completion? event ModelPreparing doesn't change listening; controller was listening true; status listening
        assertEquals("listening", h.controller.state.value.status)
        session.emit(AsrEvent.ModelPreparing(faInfo, null))
        advanceUntilIdle()
        assertEquals("preparing", h.controller.state.value.status)
        session.emit(AsrEvent.Completed(TranscriptionResult("پایان", emptyList(), emptyList(), faInfo, 2f, null)))
        session.finish()
        advanceUntilIdle()
        assertEquals("پایان", h.controller.state.value.transcript)
        assertFalse(h.controller.state.value.listening)
        assertEquals("idle", h.controller.state.value.status)
        assertTrue(h.input.calls.contains("finish"))
    }

    @Test fun autoLanguageStaysAutoOnCompletedAndErrorEventHandled() = runTest {
        val h = Harness(newScope(), FakeRepository(catalog), catalog)
        h.controller.onMicClick(); advanceUntilIdle()
        val session = h.engine!!.session
        session.emit(AsrEvent.Partial(emptyList(), emptyList(), "", "", "text"))
        session.emit(AsrEvent.LanguageChanged(faInfo))
        advanceUntilIdle()
        assertEquals(Language.PERSIAN, h.controller.state.value.language)
        // reset to auto through controller? cycle
        session.emit(AsrEvent.Error(TinyAsrException.NoSpeechDetected()))
        session.finish()
        advanceUntilIdle()
        assertTrue(h.controller.state.value.status.startsWith("error:"))
        assertFalse(h.controller.state.value.listening)
        // next session completes with AUTO -> language stays auto
        while (h.controller.state.value.language != Language.AUTO) h.controller.cycleLanguage()
        h.controller.onMicClick(); advanceUntilIdle()
        val s2 = h.engine!!.session
        s2.emit(AsrEvent.Completed(TranscriptionResult("ok", emptyList(), emptyList(), faInfo, 1f, 0.9f)))
        s2.finish(); advanceUntilIdle()
        assertEquals(Language.AUTO, h.controller.state.value.language)
        // error thrown by flow collection itself (non-TinyAsr)
        h.controller.onMicClick(); advanceUntilIdle()
        h.engine!!.session.emit(AsrEvent.Completed(TranscriptionResult("x", emptyList(), emptyList(), faInfo, 1f, null)))
        h.engine!!.session.finish(); advanceUntilIdle()
    }

    @Test fun stopCommitFalseClearAndCopy() = runTest {
        val h = Harness(newScope(), FakeRepository(catalog), catalog)
        h.controller.onMicClick(); advanceUntilIdle()
        val session = h.engine!!.session
        session.emit(AsrEvent.Partial(emptyList(), emptyList(), "", "", "hello"))
        advanceUntilIdle()
        // copy while listening
        h.controller.copy(); assertEquals(listOf("Transcript" to "hello"), h.clipboard.copies)
        assertTrue(h.controller.state.value.copied)
        advanceTimeBy(2500); advanceUntilIdle()
        assertFalse(h.controller.state.value.copied)
        // clipboard failure and blank ignored
        h.clipboard.ok = false; h.controller.copy(); assertFalse(h.controller.state.value.copied)
        // stop with commit=false cancels
        h.controller.stop(commit = false); advanceUntilIdle()
        assertTrue(session.cancelled)
        assertFalse(h.controller.state.value.listening)
        // stop error
        h.controller.onMicClick(); advanceUntilIdle()
        val s2 = h.engine!!.session
        s2.stopError = RuntimeException("stop bad")
        h.controller.stop(commit = true); advanceUntilIdle()
        assertTrue(h.controller.state.value.status.startsWith("error:stop bad"))
        // clear resets composing + transcript + copied
        h.controller.onMicClick(); advanceUntilIdle()
        val s3 = h.engine!!.session
        s3.emit(AsrEvent.Partial(emptyList(), emptyList(), "", "", "abc")); advanceUntilIdle()
        h.clipboard.ok = true
        h.controller.copy(); assertTrue(h.controller.state.value.copied)
        h.controller.clear(); advanceUntilIdle()
        assertEquals("", h.controller.state.value.transcript)
        assertFalse(h.controller.state.value.copied)
        assertEquals("idle", h.controller.state.value.status)
        assertTrue(h.input.calls.contains("finish"))
        assertFalse(h.controller.state.value.listening)
        // copy blank ignored
        h.controller.copy(); assertFalse(h.controller.state.value.copied)
        // stop when no live and preparing
        val h2 = Harness(newScope(), FakeRepository(catalog), catalog)
        h2.controller.stop(commit = true); advanceUntilIdle() // no-op
        h2.controller.onMicClick(); advanceUntilIdle()
        h2.controller.stop(); advanceUntilIdle() // stops live
        h2.controller.stop(); advanceUntilIdle() // no live no preparing
    }

    @Test fun languageCycleGuardsAndKeyActions() = runTest {
        val h = Harness(newScope(), FakeRepository(catalog), catalog)
        // cycle while idle
        h.controller.cycleLanguage(); assertEquals(Language.ENGLISH, h.controller.state.value.language)
        h.controller.cycleLanguage(); assertEquals(Language.PERSIAN, h.controller.state.value.language)
        h.controller.cycleLanguage(); assertEquals(Language.AUTO, h.controller.state.value.language)
        // actions delegate
        h.controller.backspace(); h.controller.space(); h.controller.enter()
        assertEquals(listOf("back", "space", "enter"), h.input.calls)
        // cycle ignored while listening
        h.controller.onMicClick(); advanceUntilIdle()
        h.controller.cycleLanguage(); assertEquals(Language.AUTO, h.controller.state.value.language)
        // hide stops and hides
        h.controller.hide(); advanceUntilIdle()
        assertTrue(h.engine!!.session.stopped)
        assertTrue(h.input.calls.contains("hide"))
        // openApp cancels live and opens
        h.controller.onMicClick(); advanceUntilIdle()
        val s = h.engine!!.session
        h.controller.openApp(); advanceUntilIdle()
        assertTrue(s.cancelled)
        assertEquals("openApp", h.input.calls.last())
        // input view hidden stops listening
        h.controller.onMicClick(); advanceUntilIdle()
        val s2 = h.engine!!.session
        h.controller.onInputViewHidden(); advanceUntilIdle()
        assertTrue(s2.stopped)
        // dispose closes engine and is idempotent
        h.controller.dispose(); h.controller.dispose()
        assertTrue(h.engine!!.closed)
        h.controller.onMicClick(); advanceUntilIdle()
        assertFalse(h.controller.state.value.listening)
    }

    @Test fun startErrorsAndFlowCollectionErrors() = runTest {
        val h = Harness(newScope(), FakeRepository(catalog), catalog)
        // engine startListening throws
        h.controller.onMicClick(); advanceUntilIdle()
        h.engine!!.isPrepared = true
        h.controller.onMicClick(); advanceUntilIdle() // stop first session
        // now set start error and click
        h.engine!!.startError = TinyAsrException.Busy("busy")
        // need prepared true so startListening called
        h.engine!!.isPrepared = true
        // preparation state is Idle but ensurePrepared calls prepare; reset prepareError none and check
        h.controller.onMicClick(); advanceUntilIdle()
        assertTrue(h.controller.state.value.status.startsWith("error:"))
        h.engine!!.startError = null
        // prepare error path with fresh controller
        val h2 = Harness(newScope(), FakeRepository(catalog), catalog)
        // engine created on first click; can't pre-set prepareError; use switch? Instead create via click, stop, then set.
        h2.controller.onMicClick(); advanceUntilIdle()
        val eng = h2.engine!!
        h2.controller.stop(); advanceUntilIdle()
        eng.isPrepared = false
        eng.prepareError = RuntimeException("prep fail")
        h2.controller.onMicClick(); advanceUntilIdle()
        assertTrue(h2.controller.state.value.status.startsWith("error:prep fail"))
        assertFalse(h2.controller.state.value.preparing)
        // engine factory error path (new controller with throwing factory)
        val scope = newScope()
        val repo = FakeRepository(catalog)
        val input = FakeInput()
        val strings = FakeStrings()
        val c3 = VoiceImeController(repo, object : com.tinyasr.android.ModelSource {
            override suspend fun resolve(language: Language): ModelFiles? = null
        }, nullTranslateSource, { throw RuntimeException("factory") }, { error("unused") }, FakePrefs(), FakeClipboard(), strings, input, scope, { true })
        c3.onMicClick(); advanceUntilIdle()
        assertTrue(c3.state.value.status.startsWith("error:factory"))
    }
    @Test fun fullLanguageSelectionPersistenceAndManualTyping() = runTest {
        val pref = FakePrefs(keyboardLang = "fa")
        val scope = newScope()
        val repo = FakeRepository(catalog)
        val input = FakeInput()
        val controller = VoiceImeController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            translateModelSource = nullTranslateSource,
            engineFactory = { cfg -> FakeEngine(cfg) },
            translatorFactory = { FakeTranslator(loadTinyTranslateCatalog()) },
            preferences = pref,
            clipboard = FakeClipboard(),
            strings = FakeStrings(),
            input = input,
            scope = scope,
            hasMicPermission = { true },
        )
        assertEquals(Language.PERSIAN, controller.state.value.language)
        assertEquals(94, controller.catalog.languages.size)
        // select any catalog language (e.g. German) and persist; AUTO persists "auto"
        controller.selectLanguage(Language.GERMAN)
        assertEquals(Language.GERMAN, controller.state.value.language)
        assertEquals("de", pref.keyboardLang)
        controller.selectLanguage(Language.AUTO)
        assertEquals("auto", pref.keyboardLang)
        // unsupported/invalid ignored
        controller.selectLanguage(Language.of("zz"))
        assertEquals(Language.AUTO, controller.state.value.language)
        // manual typing commits text; while listening it cancels dictation first
        controller.type("Hello")
        assertTrue(input.calls.contains("commit:Hello"))
        controller.onMicClick(); advanceUntilIdle()
        assertTrue(controller.state.value.listening)
        controller.type("!")
        assertFalse(controller.state.value.listening)
        assertEquals("idle", controller.state.value.status)
        assertTrue(input.calls.contains("commit:!"))
        // stored unknown falls back to AUTO
        val bad = VoiceImeController(repo, object : com.tinyasr.android.ModelSource {
            override suspend fun resolve(language: Language): ModelFiles? = null
        }, nullTranslateSource, { cfg -> FakeEngine(cfg) }, { FakeTranslator(loadTinyTranslateCatalog()) }, FakePrefs(keyboardLang = "nope"), FakeClipboard(), FakeStrings(), FakeInput(), newScope(), { true })
        assertEquals(Language.AUTO, bad.state.value.language)
    }

    @Test fun backspaceAlwaysCancelsDictationAndDeletes() = runTest {
        val h = Harness(newScope(), FakeRepository(catalog), catalog)
        h.controller.onMicClick(); advanceUntilIdle()
        val session = h.engine!!.session
        session.emit(AsrEvent.Partial(emptyList(), emptyList(), "", "", "سلام"))
        advanceUntilIdle()
        h.controller.backspace(); advanceUntilIdle()
        assertTrue(session.cancelled)
        assertFalse(h.controller.state.value.listening)
        assertEquals("idle", h.controller.state.value.status)
        assertEquals("سلا", h.controller.state.value.transcript)
        assertTrue(h.input.calls.contains("back"))
        assertTrue(h.input.calls.contains("finish"))
        // backspace while not listening still delegates
        val before = h.input.calls.size
        h.controller.backspace()
        assertEquals("back", h.input.calls.last())
        assertEquals(before + 1, h.input.calls.size)
        // surrogate pair removal
        h.controller.onMicClick(); advanceUntilIdle()
        h.engine!!.session.emit(AsrEvent.Partial(emptyList(), emptyList(), "", "", "😀"))
        advanceUntilIdle()
        h.controller.backspace(); advanceUntilIdle()
        assertEquals("", h.controller.state.value.transcript)
        // space/enter during listening cancel dictation as well
        h.controller.onMicClick(); advanceUntilIdle()
        val s2 = h.engine!!.session
        h.controller.space()
        assertTrue(s2.cancelled)
        assertFalse(h.controller.state.value.listening)
        h.controller.onMicClick(); advanceUntilIdle()
        val s3 = h.engine!!.session
        h.controller.enter()
        assertTrue(s3.cancelled)
        h.controller.clear()
    }

    @Test fun translationFlowPersistsBackspaceAndErrors() = runTest {
        val pref = FakePrefs(keyboardLang = "fa")
        val scope = newScope()
        val repo = FakeRepository(catalog)
        val input = FakeInput()
        val strings = FakeStrings()
        val engines = mutableListOf<FakeEngine>()
        val translators = mutableListOf<FakeTranslator>()
        val translateConfigs = mutableListOf<TranslateConfig>()
        val controller = VoiceImeController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            translateModelSource = object : TranslateModelSource {
                override suspend fun resolve(source: Language, target: Language): TranslateFiles? = null
            },
            engineFactory = { cfg -> FakeEngine(cfg).also { engines.add(it) } },
            translatorFactory = { cfg -> translateConfigs.add(cfg); FakeTranslator(loadTinyTranslateCatalog()).also { translators.add(it) } },
            preferences = pref,
            clipboard = FakeClipboard(),
            strings = strings,
            input = input,
            scope = scope,
            hasMicPermission = { true },
        )
        controller.setTranslateEnabled(true)
        assertTrue(pref.kbTranslate)
        // fa -> en
        controller.onMicClick(); advanceUntilIdle()
        val s1 = engines[0].session
        s1.emit(AsrEvent.Completed(TranscriptionResult("سلام دنیا", emptyList(), emptyList(), faInfo, 1f, null)))
        advanceUntilIdle()
        val tr = translators[0]
        assertEquals(listOf("fa->en"), tr.pairs)
        assertEquals(listOf("سلام دنیا|4"), tr.calls)
        assertEquals("translated", controller.state.value.transcript)
        assertEquals("translated", input.field)
        assertTrue(input.calls.contains("finish"))
        // en -> fa automatic opposite
        controller.selectLanguage(Language.ENGLISH)
        assertEquals(Language.PERSIAN, controller.state.value.resolvedTarget)
        val enInfo = catalog.findLanguage("en")!!
        tr.out = "سلام"
        controller.onMicClick(); advanceUntilIdle()
        engines[0].session.emit(AsrEvent.Completed(TranscriptionResult("Hello", emptyList(), emptyList(), enInfo, 1f, null)))
        advanceUntilIdle()
        assertEquals(listOf("fa->en", "en->fa"), tr.pairs)
        assertEquals("سلام", controller.state.value.transcript)
        // translation error falls back to source
        tr.translateError = RuntimeException("boom")
        controller.onMicClick(); advanceUntilIdle()
        engines[0].session.emit(AsrEvent.Completed(TranscriptionResult("Hi", emptyList(), emptyList(), enInfo, 1f, null)))
        advanceUntilIdle()
        assertEquals("Hi", controller.state.value.transcript)
        assertTrue(controller.state.value.status.startsWith("error:"))
        assertTrue(controller.state.value.statusIsError)
        assertFalse(controller.state.value.translating)
        tr.translateError = null
        // explicit target persists and resolves; invalid ignored; auto clears
        controller.setTranslateTarget("de")
        assertEquals("de", pref.kbTranslateTarget)
        assertEquals(Language.GERMAN, controller.state.value.resolvedTarget)
        controller.setTranslateTarget("nope")
        assertEquals(Language.GERMAN, controller.state.value.resolvedTarget)
        controller.setTranslateTarget(null)
        assertNull(pref.kbTranslateTarget)
        assertEquals(Language.PERSIAN, controller.state.value.resolvedTarget)
        // same source/target error status, source committed
        controller.selectLanguage(Language.PERSIAN)
        controller.setTranslateTarget("fa")
        controller.onMicClick(); advanceUntilIdle()
        engines[0].session.emit(AsrEvent.Completed(TranscriptionResult("متن", emptyList(), emptyList(), faInfo, 1f, null)))
        advanceUntilIdle()
        assertEquals("متن", controller.state.value.transcript)
        assertTrue(controller.state.value.statusIsError)
        controller.setTranslateTarget(null)
        // translation disabled leaves source, no translator factory call
        controller.setTranslateEnabled(false)
        assertFalse(pref.kbTranslate)
        val callsBefore = tr.calls.size
        controller.onMicClick(); advanceUntilIdle()
        engines[0].session.emit(AsrEvent.Completed(TranscriptionResult("خاموش", emptyList(), emptyList(), faInfo, 1f, null)))
        advanceUntilIdle()
        assertEquals("خاموش", controller.state.value.transcript)
        assertEquals(callsBefore, tr.calls.size)
        // language AUTO detects Persian -> auto target English and translate
        controller.setTranslateEnabled(true)
        controller.selectLanguage(Language.AUTO)
        controller.onMicClick(); advanceUntilIdle()
        engines[0].session.emit(AsrEvent.LanguageDetected(faInfo, 0.9f))
        advanceUntilIdle()
        assertEquals(Language.PERSIAN, controller.state.value.detectedLanguage)
        assertEquals(Language.ENGLISH, controller.state.value.resolvedTarget)
        tr.out = "Auto result"
        engines[0].session.emit(AsrEvent.Completed(TranscriptionResult("خودکار", emptyList(), emptyList(), faInfo, 1f, null)))
        advanceUntilIdle()
        assertEquals(Language.AUTO, controller.state.value.language)
        assertEquals("Auto result", controller.state.value.transcript)
        // number row persists
        controller.setNumberRow(false)
        assertFalse(pref.kbNumberRow)
        assertEquals(false, controller.state.value.numberRow)
        // translating cancellation via mic click
        tr.translateBlock = { kotlinx.coroutines.awaitCancellation() }
        controller.onMicClick(); advanceUntilIdle()
        engines[0].session.emit(AsrEvent.Completed(TranscriptionResult("لغو", emptyList(), emptyList(), faInfo, 1f, null)))
        advanceUntilIdle()
        assertTrue(controller.state.value.translating)
        assertEquals("translating", controller.state.value.status)
        controller.onMicClick(); advanceUntilIdle()
        assertFalse(controller.state.value.translating)
        assertEquals("idle", controller.state.value.status)
        // repository download progress while translating updates status
        tr.translateBlock = null; tr.out = "ok"
        controller.onMicClick(); advanceUntilIdle()
        engines[0].session.emit(AsrEvent.Completed(TranscriptionResult("دانلود", emptyList(), emptyList(), faInfo, 1f, null)))
        advanceUntilIdle()
        assertEquals("ok", controller.state.value.transcript)
        controller.dispose()
        assertTrue(tr.closed)
    }

    @Test fun persistedTranslationAndNumberRowLoadOnNewController() = runTest {
        val pref = FakePrefs(keyboardLang = "en").apply {
            kbTranslate = true
            kbTranslateTarget = "fa-IR"
            kbNumberRow = false
        }
        val controller = VoiceImeController(
            repository = FakeRepository(catalog),
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            translateModelSource = nullTranslateSource,
            engineFactory = { FakeEngine(it) },
            translatorFactory = { FakeTranslator(loadTinyTranslateCatalog()) },
            preferences = pref,
            clipboard = FakeClipboard(),
            strings = FakeStrings(),
            input = FakeInput(),
            scope = newScope(),
            hasMicPermission = { true },
        )
        assertTrue(controller.state.value.translateEnabled)
        assertEquals(Language.PERSIAN, controller.state.value.translateTarget)
        assertEquals(Language.PERSIAN, controller.state.value.resolvedTarget)
        assertFalse(controller.state.value.numberRow)
        controller.selectLanguage(Language.AUTO)
        assertEquals(Language.PERSIAN, controller.state.value.resolvedTarget)
        // invalid persisted target falls back to auto
        val bad = VoiceImeController(
            repository = FakeRepository(catalog),
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            translateModelSource = nullTranslateSource,
            engineFactory = { FakeEngine(it) },
            translatorFactory = { FakeTranslator(loadTinyTranslateCatalog()) },
            preferences = FakePrefs(keyboardLang = "fa").apply { kbTranslateTarget = "zz" },
            clipboard = FakeClipboard(),
            strings = FakeStrings(),
            input = FakeInput(),
            scope = newScope(),
            hasMicPermission = { true },
        )
        assertNull(bad.state.value.translateTarget)
        assertEquals(Language.ENGLISH, bad.state.value.resolvedTarget)
    }

    @Test fun refreshPreferencesTranslationErrorsAndProgress() = runTest {
        val pref = FakePrefs(keyboardLang = "fa").apply { kbTranslate = true; kbTranslateTarget = "en"; kbNumberRow = true }
        val scope = newScope()
        val repo = FakeRepository(catalog)
        val input = FakeInput()
        val clipboard = FakeClipboard()
        val strings = FakeStrings()
        val engines = mutableListOf<FakeEngine>()
        val translators = mutableListOf<FakeTranslator>()
        val controller = VoiceImeController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            translateModelSource = nullTranslateSource,
            engineFactory = { cfg -> FakeEngine(cfg).also { engines.add(it) } },
            translatorFactory = { FakeTranslator(loadTinyTranslateCatalog()).also { translators.add(it) } },
            preferences = pref,
            clipboard = clipboard,
            strings = strings,
            input = input,
            scope = scope,
            hasMicPermission = { true },
        )
        // copy ignored while blank
        controller.copy()
        assertFalse(controller.state.value.copied)
        // same source/target error leaves source text committed
        pref.kbTranslateTarget = "fa"
        controller.refreshPreferences()
        assertEquals(Language.PERSIAN, controller.state.value.translateTarget)
        assertEquals(Language.PERSIAN, controller.state.value.resolvedTarget)
        controller.onMicClick(); advanceUntilIdle()
        engines[0].session.emit(AsrEvent.Completed(TranscriptionResult("متن", emptyList(), emptyList(), faInfo, 1f, null)))
        advanceUntilIdle()
        assertTrue(controller.state.value.statusIsError)
        assertEquals("متن", controller.state.value.transcript)
        assertTrue(translators.isEmpty())
        // target en -> translate; progress status during download; copy translated + backspace works
        pref.kbTranslateTarget = "en"
        pref.kbNumberRow = false
        controller.refreshPreferences()
        assertFalse(controller.state.value.numberRow)
        val tr = FakeTranslator(loadTinyTranslateCatalog())
        // new controller with a controllable translator
        val c = VoiceImeController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            translateModelSource = nullTranslateSource,
            engineFactory = { cfg -> FakeEngine(cfg).also { engines.add(it) } },
            translatorFactory = { tr },
            preferences = pref,
            clipboard = clipboard,
            strings = strings,
            input = input,
            scope = scope,
            hasMicPermission = { true },
        )
        tr.out = "مرحبا"
        val gate = kotlinx.coroutines.CompletableDeferred<String>()
        tr.translateBlock = { gate.await() }
        c.onMicClick(); advanceUntilIdle()
        engines.last().session.emit(AsrEvent.Completed(TranscriptionResult("سلام", emptyList(), emptyList(), faInfo, 1f, null)))
        advanceUntilIdle()
        assertTrue(c.state.value.translating)
        repo.progress.value = DownloadProgress("tt_fa", 10, 100, 0.1f, com.tinyasr.sample.domain.DownloadPhase.DOWNLOADING)
        advanceUntilIdle()
        assertEquals("downloading:tt_fa:10/100", c.state.value.status)
        repo.progress.value = null
        gate.complete("مرحبا")
        advanceUntilIdle()
        assertEquals("مرحبا", c.state.value.transcript)
        c.copy(); assertEquals("Transcript" to "مرحبا", clipboard.copies.last())
        c.backspace(); assertEquals("مرحب", c.state.value.transcript)
        // translator switch error -> error status
        tr.translateBlock = null
        tr.switchError = RuntimeException("switch boom")
        c.onMicClick(); advanceUntilIdle()
        engines.last().session.emit(AsrEvent.Completed(TranscriptionResult("دوباره", emptyList(), emptyList(), faInfo, 1f, null)))
        advanceUntilIdle()
        assertTrue(c.state.value.status.startsWith("error:switch boom"))
        assertEquals("دوباره", c.state.value.transcript)
        tr.switchError = null
        // refresh ignored while listening
        c.onMicClick(); advanceUntilIdle()
        assertTrue("expected listening, state=${c.state.value}", c.state.value.listening)
        val langBefore = c.state.value.language
        pref.keyboardLang = "de"; pref.kbNumberRow = true
        c.refreshPreferences()
        assertEquals(langBefore, c.state.value.language)
        assertFalse(c.state.value.numberRow)
        c.clear()
        controller.dispose()
        c.dispose()
    }

    @Test fun modelGenerationChangeInvalidatesWarmAsrAndTranslatorEngines() = runTest {
        val pref = FakePrefs(keyboardLang = "fa").apply { kbTranslate = true; kbTranslateTarget = "en" }
        val repo = FakeRepository(catalog)
        val input = FakeInput()
        val engines = mutableListOf<FakeEngine>()
        val translators = mutableListOf<FakeTranslator>()
        val c = VoiceImeController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            translateModelSource = nullTranslateSource,
            engineFactory = { cfg -> FakeEngine(cfg).also { engines.add(it) } },
            translatorFactory = { FakeTranslator(loadTinyTranslateCatalog()).also { t ->
                t.out = if (translators.isEmpty()) "translated" else "new"
                translators.add(t)
            } },
            preferences = pref,
            clipboard = FakeClipboard(),
            strings = FakeStrings(),
            input = input,
            scope = newScope(),
            hasMicPermission = { true },
        )
        c.onMicClick(); advanceUntilIdle()
        engines[0].session.emit(AsrEvent.Completed(TranscriptionResult("سلام", emptyList(), emptyList(), faInfo, 1f, null)))
        advanceUntilIdle()
        assertEquals(1, engines.size); assertEquals(1, translators.size)
        assertEquals("translated", c.state.value.transcript)
        // Same generation -> engine/translator reused
        c.onMicClick(); advanceUntilIdle()
        assertEquals(1, engines.size); assertEquals(1, translators.size)
        c.stop(commit = false); advanceUntilIdle()
        // Model files updated -> old warm engines closed and recreated on next session
        repo.generation = 42
        c.onMicClick(); advanceUntilIdle()
        assertEquals(2, engines.size)
        assertTrue(engines[0].closed)
        assertFalse(engines[1].closed)
        assertTrue(translators[0].closed)
        engines[1].session.emit(AsrEvent.Completed(TranscriptionResult("سلام دوباره", emptyList(), emptyList(), faInfo, 1f, null)))
        advanceUntilIdle()
        assertEquals(2, translators.size)
        assertEquals("new", c.state.value.transcript)
        c.dispose()
        assertTrue(engines[1].closed)
        assertTrue(translators[1].closed)
    }

    @Test fun hideWhilePreparingCancelsMicStartInsteadOfRecordingInBackground() = runTest {
        val pref = FakePrefs(keyboardLang = "fa")
        val repo = FakeRepository(catalog)
        val engines = mutableListOf<FakeEngine>()
        val c = VoiceImeController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            translateModelSource = nullTranslateSource,
            engineFactory = { cfg -> FakeEngine(cfg).also { engines.add(it) } },
            translatorFactory = { FakeTranslator(loadTinyTranslateCatalog()) },
            preferences = pref,
            clipboard = FakeClipboard(),
            strings = FakeStrings(),
            input = FakeInput(),
            scope = newScope(),
            hasMicPermission = { true },
        )
        engines.clear()
        // Force an engine with a suspending prepare by creating one via a quick session first.
        c.onMicClick(); advanceUntilIdle()
        c.onMicClick(); advanceUntilIdle() // stop
        val eng = engines.single()
        eng.isPrepared = false
        eng.prepareBlock = { progress -> progress(PrepareProgress.Loading(null)); kotlinx.coroutines.awaitCancellation() }
        c.onMicClick(); advanceUntilIdle()
        assertTrue(c.state.value.preparing)
        val startsBefore = eng.startCalls
        c.hide(); advanceUntilIdle()
        assertFalse(c.state.value.preparing)
        assertFalse(c.state.value.listening)
        assertEquals("idle", c.state.value.status)
        assertEquals(startsBefore, eng.startCalls) // microphone never started after hide
        c.dispose()
    }

    @Test fun clearDeletesInsertedFieldTextOnlyWhenCursorStillAdjacent() = runTest {
        val pref = FakePrefs(keyboardLang = "fa").apply { kbTranslate = false }
        val repo = FakeRepository(catalog)
        val input = FakeInput()
        // Build with captured engine
        val engines = mutableListOf<FakeEngine>()
        val c = VoiceImeController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            translateModelSource = nullTranslateSource,
            engineFactory = { cfg -> FakeEngine(cfg).also { engines.add(it) } },
            translatorFactory = { FakeTranslator(loadTinyTranslateCatalog()) },
            preferences = pref,
            clipboard = FakeClipboard(),
            strings = FakeStrings(),
            input = input,
            scope = newScope(),
            hasMicPermission = { true },
        )
        c.onMicClick(); advanceUntilIdle()
        engines.single().session.emit(AsrEvent.Completed(TranscriptionResult("سلام", emptyList(), emptyList(), faInfo, 1f, null)))
        advanceUntilIdle()
        assertEquals("سلام", input.field)
        c.clear(); advanceUntilIdle()
        assertEquals("", input.field)
        assertTrue(input.calls.contains("deleteInserted:سلام"))
        // If the cursor moved / field changed after insertion, Clear must not delete unrelated text.
        c.onMicClick(); advanceUntilIdle()
        engines.single().session.emit(AsrEvent.Completed(TranscriptionResult("دنیا", emptyList(), emptyList(), faInfo, 1f, null)))
        advanceUntilIdle()
        assertEquals("دنیا", input.field)
        input.field = "دنیا!" // user typed/moved elsewhere
        c.clear(); advanceUntilIdle()
        assertEquals("دنیا!", input.field)
        assertEquals("", c.state.value.transcript)
        c.dispose()
    }

    @Test fun inputTargetChangeResetsComposingSpanTrackingAndRefreshUpdatesStatus() = runTest {
        val pref = FakePrefs(keyboardLang = "fa")
        val repo = FakeRepository(catalog)
        val input = FakeInput()
        val strings = FakeStrings()
        val engines = mutableListOf<FakeEngine>()
        val c = VoiceImeController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            translateModelSource = nullTranslateSource,
            engineFactory = { cfg -> FakeEngine(cfg).also { engines.add(it) } },
            translatorFactory = { FakeTranslator(loadTinyTranslateCatalog()) },
            preferences = pref,
            clipboard = FakeClipboard(),
            strings = strings,
            input = input,
            scope = newScope(),
            hasMicPermission = { true },
        )
        c.onMicClick(); advanceUntilIdle()
        assertTrue(c.state.value.listening)
        engines.single().session.emit(AsrEvent.Partial(emptyList(), emptyList(), "", "", "سلام"))
        advanceUntilIdle()
        assertTrue(c.state.value.transcript.contains("سلام"))
        // Switching fields cancels dictation, drops stale span tracking, and moves to idle.
        c.onInputTargetChanged(); advanceUntilIdle()
        assertFalse(c.state.value.listening)
        assertEquals("", c.state.value.transcript)
        // Simulate new field content that happens to look like previous output; Clear must only drop
        // text typed after the switch.
        input.field = "old field text"
        c.type("x")
        assertEquals("old field textx", input.field)
        c.clear()
        assertEquals("old field text", input.field)
        // Locale refresh also relocalizes transient status text.
        strings.idle = "آماده"
        c.refreshPreferences()
        assertEquals("آماده", c.state.value.status)
        c.dispose()
    }

    @Test fun generationChangeDuringTranslationInvalidatesOnlyTranslatorThenAsrAtNextSession() = runTest {
        val pref = FakePrefs(keyboardLang = "fa").apply { kbTranslate = true; kbTranslateTarget = "en" }
        val repo = FakeRepository(catalog)
        val input = FakeInput()
        val strings = FakeStrings()
        val engines = mutableListOf<FakeEngine>()
        val translators = mutableListOf<FakeTranslator>()
        val c = VoiceImeController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            translateModelSource = nullTranslateSource,
            engineFactory = { cfg -> FakeEngine(cfg).also { engines.add(it) } },
            translatorFactory = { cfg -> FakeTranslator(loadTinyTranslateCatalog()).also { translators.add(it) } },
            preferences = pref,
            clipboard = FakeClipboard(),
            strings = strings,
            input = input,
            scope = newScope(),
            hasMicPermission = { true },
        )
        c.onMicClick(); advanceUntilIdle()
        val eng = engines.single()
        // Bump external generation while a session is active; translation completes on this session
        repo.generation = 9
        eng.session.emit(AsrEvent.Completed(TranscriptionResult("سلام", emptyList(), emptyList(), faInfo, 1f, null)))
        advanceUntilIdle()
        assertEquals(1, repo.refreshCalls)
        assertFalse("ASR engine closed mid-session", eng.closed)
        assertEquals("translated", c.state.value.transcript)
        assertEquals(1, translators.size)
        // Next session closes the old ASR engine and does not double-refresh metadata
        c.onMicClick(); advanceUntilIdle()
        assertEquals(1, repo.refreshCalls)
        assertEquals(2, engines.size)
        assertTrue(eng.closed)
        assertTrue(translators[0].closed)
        // Same-language target yields the localized same-language message
        c.stop(commit = false); advanceUntilIdle()
        pref.kbTranslateTarget = "fa"
        c.refreshPreferences()
        c.onMicClick(); advanceUntilIdle()
        engines.last().session.emit(AsrEvent.Completed(TranscriptionResult("متن", emptyList(), emptyList(), faInfo, 1f, null)))
        advanceUntilIdle()
        assertTrue(c.state.value.status.startsWith("error:"))
        assertTrue(c.state.value.status.contains("different"))
        assertTrue(input.field.endsWith("متن"))
        c.dispose()
    }


    @Test fun cancelOrHideDuringNonCooperativePrepareNeverStartsCapture() = runTest {
        var gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val engines = mutableListOf<FakeEngine>()
        val input = FakeInput()
        val c = VoiceImeController(
            repository = FakeRepository(catalog),
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            translateModelSource = nullTranslateSource,
            engineFactory = { cfg ->
                FakeEngine(cfg).apply {
                    prepareBlock = { runCatching { gate.await() }; isPrepared = true }
                }.also { engines.add(it) }
            },
            translatorFactory = { FakeTranslator(loadTinyTranslateCatalog()) },
            preferences = FakePrefs(keyboardLang = "fa"),
            clipboard = FakeClipboard(),
            strings = FakeStrings(),
            input = input,
            scope = newScope(),
            hasMicPermission = { true },
        )
        c.onMicClick()
        advanceUntilIdle()
        assertTrue(c.state.value.preparing)
        assertEquals(1, engines.size)
        c.onMicClick() // cancel preparation
        gate.complete(Unit)
        advanceUntilIdle()
        assertFalse(c.state.value.preparing)
        assertFalse(c.state.value.listening)
        assertEquals("startListening must not run after cancel during prepare", 0, engines.single().startCalls)
        // Hide during preparation (window hidden path) also must never start capture.
        engines.single().isPrepared = false
        gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        c.onMicClick()
        advanceUntilIdle()
        assertTrue(c.state.value.preparing)
        c.hide()
        gate.complete(Unit)
        advanceUntilIdle()
        assertFalse(c.state.value.listening)
        assertEquals(0, engines.single().startCalls)
        assertTrue(input.calls.contains("hide"))
        c.dispose()
    }

    @Test fun stopThenQuickStartIgnoresStaleSessionEvents() = runTest {
        val h = Harness(newScope(), FakeRepository(catalog), catalog)
        h.controller.onMicClick(); advanceUntilIdle()
        val first = h.engine!!.session
        val stopGate = kotlinx.coroutines.CompletableDeferred<Unit>()
        first.stopBlock = { stopGate.await() }
        first.emit(AsrEvent.Partial(emptyList(), emptyList(), "", "", "one"))
        advanceUntilIdle()
        h.controller.onMicClick() // stop(commit=true), now waiting inside session.stop()
        advanceUntilIdle()
        assertFalse(h.controller.state.value.listening)
        h.controller.onMicClick() // quick start while old stop is in flight
        advanceUntilIdle()
        assertTrue(h.controller.state.value.listening)
        val second = h.engine!!.session
        assertNotSame(first, second)
        // A late completion from the superseded session must not overwrite the new session.
        first.emit(AsrEvent.Completed(TranscriptionResult("stale", emptyList(), emptyList(), faInfo, 1f, null)))
        advanceUntilIdle()
        assertEquals("listening", h.controller.state.value.status)
        second.emit(AsrEvent.Partial(emptyList(), emptyList(), "", "", "two"))
        advanceUntilIdle()
        assertEquals("two", h.controller.state.value.transcript)
        assertTrue(h.controller.state.value.listening)
        second.emit(AsrEvent.Completed(TranscriptionResult("final", emptyList(), emptyList(), faInfo, 1f, null)))
        advanceUntilIdle()
        assertEquals("final", h.controller.state.value.transcript)
        assertTrue(h.input.field.endsWith("final"))
        stopGate.complete(Unit)
        advanceUntilIdle()
        assertTrue(h.controller.state.value.transcript == "final")
        h.controller.dispose()
    }

    @Test fun typingLayoutPersistsEditorActionsAndPermissionRefresh() = runTest {
        val pref = FakePrefs(keyboardLang = "fa").apply { kbLayout = "persian" }
        val input = FakeInput()
        val strings = FakeStrings()
        var permitted = false
        val c = VoiceImeController(
            repository = FakeRepository(catalog),
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            translateModelSource = nullTranslateSource,
            engineFactory = { cfg -> FakeEngine(cfg) },
            translatorFactory = { FakeTranslator(loadTinyTranslateCatalog()) },
            preferences = pref,
            clipboard = FakeClipboard(),
            strings = strings,
            input = input,
            scope = newScope(),
            hasMicPermission = { permitted },
        )
        assertEquals(ImeTypingLayout.Persian, c.state.value.typingLayout)
        c.setTypingLayout(ImeTypingLayout.English)
        assertEquals("english", pref.kbLayout)
        assertEquals(ImeTypingLayout.English, c.state.value.typingLayout)
        c.selectLanguage(Language.PERSIAN)
        assertEquals("persian", pref.kbLayout)
        assertEquals(ImeTypingLayout.Persian, c.state.value.typingLayout)
        c.selectLanguage(Language.of("de"))
        assertEquals("english", pref.kbLayout)
        assertEquals(ImeTypingLayout.English, c.state.value.typingLayout)
        // Editor action: non-default action clears span tracking so Clear won't delete host text.
        c.setEditorInfo(ImeEditorAction.Search, ImeInputKind.Number)
        assertEquals(ImeEditorAction.Search, c.state.value.editorAction)
        assertEquals(ImeInputKind.Number, c.state.value.inputKind)
        c.type("abc")
        input.editorActionPerformed = true
        c.enter()
        assertTrue(input.calls.contains("editorAction"))
        c.clear()
        assertEquals("abc", input.field) // submitted field content left untouched
        input.editorActionPerformed = false
        c.onInputTargetChanged()
        input.field = ""
        c.setEditorInfo(ImeEditorAction.Default, ImeInputKind.Text)
        c.type("xy")
        c.enter()
        c.clear()
        assertEquals("", input.field) // newline span from default Enter is tracked/deleted
        // Permission state clears when grant is observed on reopen.
        assertEquals("idle", c.state.value.status)
        c.onMicClick(); advanceUntilIdle()
        assertTrue(c.state.value.permissionNeeded)
        permitted = true
        val rev = c.state.value.presentationRevision
        c.refreshPreferences()
        assertFalse(c.state.value.permissionNeeded)
        assertEquals("idle", c.state.value.status)
        assertEquals(rev + 1, c.state.value.presentationRevision)
        c.dispose()
    }

    @Test fun suggestionsLearningSuggestionApplyAndAutoCorrect() = runTest {
        val pref = FakePrefs(keyboardLang = "en").apply { kbLayout = "english" }
        val input = FakeInput()
        val c = VoiceImeController(
            repository = FakeRepository(catalog),
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            translateModelSource = nullTranslateSource,
            engineFactory = { cfg -> FakeEngine(cfg) },
            translatorFactory = { FakeTranslator(loadTinyTranslateCatalog()) },
            preferences = pref,
            clipboard = FakeClipboard(),
            strings = FakeStrings(),
            input = input,
            scope = newScope(),
            hasMicPermission = { true },
        )
        assertTrue(c.state.value.suggestions.isNotEmpty())
        // Typing a prefix filters suggestions and learning persists the completed word.
        for (ch in "tim") c.type(ch.toString())
        assertTrue(c.state.value.suggestions.contains("time"))
        c.space()
        assertTrue("tim" in pref.dict)
        // Tapping a suggestion chip replaces the current word and appends a space.
        input.field = ""
        c.type("h"); c.type("e"); c.type("l")
        assertTrue(c.state.value.suggestions.any { it.startsWith("hel") })
        input.editorActionPerformed = false
        c.applySuggestion("hello")
        assertEquals("hello ", input.field)
        assertTrue(input.calls.any { it.startsWith("replace:hel->hello ") })
        assertTrue("hello" in pref.dict)
        // Space applies conservative typo correction before committing the space.
        for (ch in "teh") c.type(ch.toString())
        c.space()
        assertTrue(input.calls.any { it == "replace:teh->the" })
        assertTrue(input.field.endsWith("the "))
        // Persian layout switches suggestions and Persian typo correction.
        input.field = ""
        c.selectLanguage(Language.PERSIAN)
        assertTrue(c.state.value.suggestions.any { it == "سلام" })
        for (ch in "سلاام") c.type(ch.toString())
        c.space()
        assertTrue(input.calls.any { it == "replace:سلاام->سلام" })
        assertTrue(input.field.endsWith("سلام "))
        // Backspace edits the active word and refresh suggestions; Enter/clear reset word state.
        input.field = ""
        for (ch in "سلا") c.type(ch.toString())
        c.backspace()
        assertTrue(c.state.value.suggestions.isNotEmpty())
        c.enter()
        c.clear()
        assertTrue(c.state.value.suggestions.isNotEmpty())
        c.dispose()
    }

    @Test fun pasteDeleteWordMoveCursorAndCycleLanguage() = runTest {
        val pref = FakePrefs(keyboardLang = "en").apply { kbLayout = "english" }
        val input = FakeInput()
        val clipboard = FakeClipboard().apply { readText = "  pasted text  " }
        val engines = mutableListOf<FakeEngine>()
        val c = VoiceImeController(
            repository = FakeRepository(catalog),
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            translateModelSource = nullTranslateSource,
            engineFactory = { cfg -> FakeEngine(cfg).also { engines.add(it) } },
            translatorFactory = { FakeTranslator(loadTinyTranslateCatalog()) },
            preferences = pref,
            clipboard = clipboard,
            strings = FakeStrings(),
            input = input,
            scope = newScope(),
            hasMicPermission = { true },
        )
        c.paste()
        assertEquals("pasted text", input.field)
        clipboard.readText = "   "
        c.paste()
        assertEquals("pasted text", input.field)
        // Word deletion updates field, inserted span tracking and transcript state.
        input.field = "hello brave world"
        c.deleteWord()
        assertEquals("hello brave ", input.field)
        // Fallback to backspace when the real input cannot delete a word.
        input.field = "a"
        c.deleteWord()
        assertEquals("", input.field)
        // Cursor movement is forwarded to the input connection.
        c.moveCursor(-3)
        c.moveCursor(2)
        assertTrue(input.calls.containsAll(listOf("move:-3", "move:2")))
        // Cycling voice language updates persisted language, layout and suggestions.
        val before = c.state.value.language
        c.cycleLanguage()
        assertNotEquals(before, c.state.value.language)
        assertEquals("fa", pref.keyboardLang)
        assertEquals(Language.PERSIAN, c.state.value.language)
        assertTrue(c.state.value.suggestions.isNotEmpty())
        c.dispose()
    }

    @Test fun translationPrefetchRetryAfterFailedSwitchAndToggleDuringDictation() = runTest {
        val pref = FakePrefs(keyboardLang = "fa")
        val scope = newScope()
        val repo = FakeRepository(catalog)
        val input = FakeInput()
        val strings = FakeStrings()
        val engines = mutableListOf<FakeEngine>()
        val translators = mutableListOf<FakeTranslator>()
        val resolvePairs = mutableListOf<String>()
        var switchFailuresLeft = 0
        val controller = VoiceImeController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            translateModelSource = object : TranslateModelSource {
                override suspend fun resolve(source: Language, target: Language): TranslateFiles? {
                    resolvePairs.add("${source.code}->${target.code}")
                    if (switchFailuresLeft > 0) {
                        switchFailuresLeft--
                        throw IllegalStateException("mirror download failed")
                    }
                    return null
                }
            },
            engineFactory = { cfg -> FakeEngine(cfg).also { engines.add(it) } },
            translatorFactory = { FakeTranslator(loadTinyTranslateCatalog()).also { translators.add(it) } },
            preferences = pref,
            clipboard = FakeClipboard(),
            strings = strings,
            input = input,
            scope = scope,
            hasMicPermission = { true },
        )
        // Enabling translate prefetches the active fa->en direction immediately.
        switchFailuresLeft = 1
        controller.setTranslateEnabled(true)
        advanceUntilIdle()
        assertEquals(listOf("fa->en"), resolvePairs)
        assertTrue(controller.state.value.statusIsError)
        // Now a dictation succeeds after prefetch failure; switchPair itself fails once (download failure).
        translators.clear()
        switchFailuresLeft = 0
        controller.onMicClick(); advanceUntilIdle()
        val bad = FakeTranslator(loadTinyTranslateCatalog()).apply { switchError = IllegalStateException("download failed") }
        // Replace via a new controller-free path: simulate failure on the actual created translator by injecting error after factory.
        // We use a separate controller for deterministic failure injection below; here verify normal translation still works.
        engines.last().session.emit(AsrEvent.Completed(TranscriptionResult("سلام", emptyList(), emptyList(), faInfo, 1f, null)))
        advanceUntilIdle()
        assertEquals("translated", controller.state.value.transcript)
        controller.dispose()
        assertTrue(translators[0].closed)

        // Controller with translator switch failure: failed translator is closed and a fresh one is created next time.
        val input2 = FakeInput()
        val translators2 = mutableListOf<FakeTranslator>()
        val engines2 = mutableListOf<FakeEngine>()
        val controller2 = VoiceImeController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            translateModelSource = object : TranslateModelSource {
                override suspend fun resolve(source: Language, target: Language): TranslateFiles? = null
            },
            engineFactory = { cfg -> FakeEngine(cfg).also { engines2.add(it) } },
            translatorFactory = {
                FakeTranslator(loadTinyTranslateCatalog()).also { t ->
                    if (translators2.isEmpty()) t.switchError = IllegalStateException("download failed")
                    translators2 += t
                }
            },
            preferences = FakePrefs(keyboardLang = "fa").apply { kbTranslate = true },
            clipboard = FakeClipboard(),
            strings = strings,
            input = input2,
            scope = scope,
            hasMicPermission = { true },
        )
        controller2.onMicClick(); advanceUntilIdle()
        engines2[0].session.emit(AsrEvent.Completed(TranscriptionResult("متن اول", emptyList(), emptyList(), faInfo, 1f, null)))
        advanceUntilIdle()
        // Failed translation falls back to source text and closes the broken translator.
        assertEquals("متن اول", input2.field)
        assertTrue(controller2.state.value.statusIsError)
        assertEquals(1, translators2.size)
        assertTrue(translators2[0].closed)
        controller2.onMicClick(); advanceUntilIdle()
        engines2[0].session.emit(AsrEvent.Completed(TranscriptionResult("متن دوم", emptyList(), emptyList(), faInfo, 1f, null)))
        advanceUntilIdle()
        assertEquals(2, translators2.size)
        assertEquals("متن اولtranslated", input2.field)
        assertFalse(controller2.state.value.statusIsError)
        controller2.dispose()

        // Toggling translate ON while already listening applies to the in-flight session.
        val input3 = FakeInput()
        val engines3 = mutableListOf<FakeEngine>()
        val translators3 = mutableListOf<FakeTranslator>()
        val controller3 = VoiceImeController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            translateModelSource = object : TranslateModelSource { override suspend fun resolve(source: Language, target: Language): TranslateFiles? = null },
            engineFactory = { cfg -> FakeEngine(cfg).also { engines3.add(it) } },
            translatorFactory = { FakeTranslator(loadTinyTranslateCatalog()).also { translators3 += it } },
            preferences = FakePrefs(keyboardLang = "fa"),
            clipboard = FakeClipboard(),
            strings = strings,
            input = input3,
            scope = scope,
            hasMicPermission = { true },
        )
        controller3.onMicClick(); advanceUntilIdle()
        assertTrue(controller3.state.value.listening)
        controller3.setTranslateEnabled(true)
        advanceUntilIdle()
        engines3[0].session.emit(AsrEvent.Completed(TranscriptionResult("همزمان", emptyList(), emptyList(), faInfo, 1f, null)))
        advanceUntilIdle()
        assertEquals("translated", input3.field)
        assertFalse(controller3.state.value.statusIsError)
        controller3.dispose()
    }
}
