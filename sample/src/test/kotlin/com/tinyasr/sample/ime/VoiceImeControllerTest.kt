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
    }

    private class FakeInput : ImeInput {
        val calls = mutableListOf<String>()
        var lastComposing: String? = null
        override fun setComposing(text: String) { lastComposing = text; calls.add("compose:$text") }
        override fun finishComposing() { calls.add("finish") }
        override fun commitText(text: String) { calls.add("commit:$text") }
        override fun deleteBackward() { calls.add("back") }
        override fun sendSpace() { calls.add("space") }
        override fun sendEnter() { calls.add("enter") }
        override fun hideKeyboard() { calls.add("hide") }
        override fun openApp() { calls.add("openApp") }
    }

    private class FakeClipboard(var ok: Boolean = true) : ClipboardWriter {
        val copies = mutableListOf<Pair<String, String>>()
        override fun copy(label: String, text: String): Boolean { if (ok) copies.add(label to text); return ok }
    }

    private class FakeStrings : ImeStrings {
        override fun statusIdle() = "idle"
        override fun statusListening() = "listening"
        override fun statusPreparing() = "preparing"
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
        override fun letters() = "Letters"
        override fun symbols() = "Symbols"
        override fun switchLayout() = "Switch layout"
        override fun languageButtonLabel() = "Voice language"
        override fun numbersKey() = "Numbers"
    }

    private class FakePrefs(var keyboardLang: String? = null) : AppPreferences {
        var theme = ThemeMode.System
        var appLang = AppLanguage.English
        override fun themeMode(): ThemeMode = theme
        override fun setThemeMode(mode: ThemeMode) { theme = mode }
        override fun appLanguage(): AppLanguage = appLang
        override fun setAppLanguage(language: AppLanguage) { appLang = language }
        override fun keyboardLanguage(): String? = keyboardLang
        override fun setKeyboardLanguage(code: String) { keyboardLang = code }
    }

    private class FakeSession : ListeningSession {
        private val ch = Channel<AsrEvent>(Channel.UNLIMITED)
        override val events: Flow<AsrEvent> = ch.receiveAsFlow()
        private val l = MutableStateFlow<LanguageInfo?>(null)
        override val language: StateFlow<LanguageInfo?> = l.asStateFlow()
        var stopped = false
        var cancelled = false
        var stopError: Throwable? = null
        fun emit(e: AsrEvent) { ch.trySend(e) }
        fun finish() { ch.close() }
        override suspend fun stop() { stopped = true; ch.close(); stopError?.let { throw it } }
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

    private class Harness(scope: CoroutineScope, val repo: ModelRepository, val catalog: TinyAsrCatalog) {
        val input = FakeInput()
        val clipboard = FakeClipboard()
        val strings = FakeStrings()
        val prefs = FakePrefs()
        var permission = true
        var engine: FakeEngine? = null
        var factoryCalls = 0
        val configs = mutableListOf<TinyAsrConfig>()
        var controller = VoiceImeController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource {
                override suspend fun resolve(language: Language): ModelFiles? = null
            },
            engineFactory = { cfg -> factoryCalls++; configs.add(cfg); FakeEngine(cfg).also { engine = it } },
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
            engineFactory = { cfg -> factoryCalls++; configs.add(cfg); FakeEngine(cfg).also { engine = it } },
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
        assertEquals(1, h.input.calls.count { it == "compose:" })
        session.emit(AsrEvent.Partial(emptyList(), emptyList(), "", "", "سلام"))
        advanceUntilIdle()
        assertEquals("سلام", h.controller.state.value.transcript)
        assertEquals("سلام", h.input.lastComposing)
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
        }, { throw RuntimeException("factory") }, FakePrefs(), FakeClipboard(), strings, input, scope, { true })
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
            engineFactory = { cfg -> FakeEngine(cfg) },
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
        }, { cfg -> FakeEngine(cfg) }, FakePrefs(keyboardLang = "nope"), FakeClipboard(), FakeStrings(), FakeInput(), newScope(), { true })
        assertEquals(Language.AUTO, bad.state.value.language)
    }

}
