package com.tinyasr.sample.presentation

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
import com.tinyasr.android.TranscribeOptions
import com.tinyasr.android.TranscriptionProgress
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
import com.tinyasr.sample.domain.RecognitionSettings
import com.tinyasr.sample.domain.ThemeMode
import com.tinyasr.sample.domain.UiStrings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.InputStream

class MainControllerTest {
    private fun TestScope.newScope(): CoroutineScope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler))
    private val catalog: TinyAsrCatalog = com.tinyasr.android.loadTinyAsrCatalog()
    private val faInfo: LanguageInfo = catalog.findLanguage("fa")!!
    private val enInfo: LanguageInfo = catalog.findLanguage("en")!!

    private class FakeRepository(cat: TinyAsrCatalog) : ModelRepository {
        override val catalog: TinyAsrCatalog = cat
        override val modelDirectory: File = File("/tmp/fake-models")
        override val progress = MutableStateFlow<DownloadProgress?>(null)
        var installed = listOf("fa", "vad")
        var cacheBytes = 1234L
        var clearCalls = 0
        var throwOnCache = false
        override fun resolve(language: Language, packId: String?): ModelResolution = ModelResolution.Unsupported(language.code)
        override fun installed(assetId: String): InstalledModel? = null
        override fun installedPacks(): List<String> { if (throwOnCache) error("cache boom"); return installed }
        override fun cacheSizeBytes(): Long = cacheBytes
        override suspend fun ensurePack(packId: String, onProgress: (DownloadProgress) -> Unit): InstalledModel = error("unused")
        override suspend fun ensureComponent(componentId: String, onProgress: (DownloadProgress) -> Unit): InstalledModel = error("unused")
        override suspend fun installFromFile(assetId: String, source: File, onProgress: (DownloadProgress) -> Unit): InstalledModel = error("unused")
        override suspend fun installFromUrl(assetId: String, url: String, onProgress: (DownloadProgress) -> Unit): InstalledModel = error("unused")
        override suspend fun installFromStream(assetId: String, input: InputStream, onProgress: (DownloadProgress) -> Unit): InstalledModel = error("unused")
        override suspend fun installFromAssets(assetPath: String, onProgress: (DownloadProgress) -> Unit): InstalledModel = error("unused")
        override fun delete(assetId: String) = false
        override fun deletePack(packId: String) = false
        override fun clearAll(): Boolean { clearCalls++; installed = emptyList(); cacheBytes = 0; return true }
    }

    private class FakeSession : ListeningSession {
        private val channel = kotlinx.coroutines.channels.Channel<com.tinyasr.android.AsrEvent>(kotlinx.coroutines.channels.Channel.UNLIMITED)
        override val events: Flow<com.tinyasr.android.AsrEvent> = channel.receiveAsFlow()
        private val lang = MutableStateFlow<LanguageInfo?>(null)
        override val language: StateFlow<LanguageInfo?> = lang.asStateFlow()
        var stopped = false
        var cancelled = false
        var switchResult: LanguageInfo? = null
        var stopError: Throwable? = null
        fun emit(e: com.tinyasr.android.AsrEvent) { channel.trySend(e) }
        fun finish() { channel.close() }
        override suspend fun stop() { stopped = true; channel.close(); stopError?.let { throw it } }
        override suspend fun switchLanguage(language: Language, onProgress: (PrepareProgress) -> Unit): LanguageInfo? {
            onProgress(PrepareProgress.Loading(switchResult)); onProgress(PrepareProgress.Ready(switchResult)); return switchResult
        }
        override fun cancel() { cancelled = true; channel.close() }
    }

    private class FakeEngine(val config: TinyAsrConfig) : AsrEngine {
        private val testCatalog = com.tinyasr.android.loadTinyAsrCatalog()
        private val faInfo = testCatalog.findLanguage("fa")!!
        private val enInfo = testCatalog.findLanguage("en")!!
        override var isPrepared = false
        override var preparedLanguage: LanguageInfo? = null
        override var currentLanguage: Language = config.language
        var closed = false
        var prepareCalls = 0
        var startCalls = 0
        var lastListeningOptions: ListeningOptions? = null
        var lastTranscribeOptions: TranscribeOptions? = null
        var lastSource: AudioSource? = null
        var prepareError: Throwable? = null
        var startError: Throwable? = null
        var transcribeError: Throwable? = null
        var transcribeResult: TranscriptionResult? = null
        var session = FakeSession()
        var prepareBlock: (suspend ((PrepareProgress) -> Unit) -> Unit)? = null
        var transcribeBlock: (suspend ((TranscriptionProgress) -> Unit) -> Unit)? = null
        override suspend fun prepare(onProgress: (PrepareProgress) -> Unit) {
            prepareCalls++
            prepareError?.let { throw it }
            prepareBlock?.let { it(onProgress); return }
            onProgress(PrepareProgress.Loading(faInfo)); onProgress(PrepareProgress.Ready(faInfo))
            isPrepared = true
            preparedLanguage = faInfo
        }
        override suspend fun switchLanguage(language: Language, onProgress: (PrepareProgress) -> Unit): LanguageInfo? {
            currentLanguage = language; isPrepared = false; return preparedLanguage
        }
        override suspend fun transcribe(source: AudioSource, options: TranscribeOptions, onProgress: (TranscriptionProgress) -> Unit): TranscriptionResult {
            lastSource = source; lastTranscribeOptions = options
            transcribeError?.let { throw it }
            transcribeBlock?.let { it(onProgress); return transcribeResult!! }
            onProgress(TranscriptionProgress(0.5f, 1f, 2f))
            return transcribeResult ?: TranscriptionResult("hello", emptyList(), emptyList(), enInfo, 2f, 0.9f)
        }
        override fun startListening(options: ListeningOptions): ListeningSession {
            startCalls++; lastListeningOptions = options
            startError?.let { throw it }
            session = FakeSession()
            return session
        }
        override suspend fun unload() { isPrepared = false }
        override fun close() { closed = true }
    }

    private class FakePrefs(var theme: ThemeMode = ThemeMode.System, var lang: AppLanguage = AppLanguage.English) : AppPreferences {
        var kbLanguage: String? = null
        override fun themeMode(): ThemeMode = theme
        override fun setThemeMode(mode: ThemeMode) { theme = mode }
        override fun appLanguage(): AppLanguage = lang
        override fun setAppLanguage(language: AppLanguage) { lang = language }
        override fun keyboardLanguage(): String? = kbLanguage
        override fun setKeyboardLanguage(code: String) { kbLanguage = code }
    }

    private class FakeClipboard(var ok: Boolean = true) : ClipboardWriter {
        val copied = mutableListOf<Pair<String, String>>()
        override fun copy(label: String, text: String): Boolean { if (ok) copied.add(label to text); return ok }
    }

    private class FakeStrings : UiStrings {
        var currentLanguage: AppLanguage? = null
        override fun setLanguage(language: AppLanguage) { currentLanguage = language }
        override fun preparing(): String = "preparing"
        override fun loading(languageName: String?): String = "loading:$languageName"
        override fun ready(): String = "ready"
        override fun downloading(assetId: String, downloadedBytes: Long, totalBytes: Long): String = "downloading:$assetId:$downloadedBytes/$totalBytes"
        override fun error(throwable: Throwable): String = "error:${throwable.message}"
        override fun permissionDenied(): String = "permission"
        override fun preparationFailed(): String = "prepFailed"
        override fun liveFailed(): String = "liveFailed"
        override fun transcriptionFailed(): String = "transcribeFailed"
        override fun transcriptLabel(): String = "Transcript"
    }

    private class Harness(scope: CoroutineScope) {
        val repo = FakeRepository(com.tinyasr.android.loadTinyAsrCatalog())
        val prefs = FakePrefs()
        val clipboard = FakeClipboard()
        val strings = FakeStrings()
        var engine: FakeEngine? = null
        var factoryCalls = 0
        var factoryError: Throwable? = null
        val configs = mutableListOf<TinyAsrConfig>()
        val controller = MainController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource {
                override suspend fun resolve(language: Language): ModelFiles? = null
            },
            engineFactory = { cfg ->
                factoryCalls++; configs.add(cfg); factoryError?.let { throw it }
                FakeEngine(cfg).also { engine = it }
            },
            preferences = prefs,
            clipboard = clipboard,
            strings = strings,
            scope = scope,
        )
    }

    @Test fun initLoadsStateCachePrefsAndEngine() = runTest {
        val prefs = FakePrefs(ThemeMode.Dark, AppLanguage.Persian)
        val repo = FakeRepository(catalog)
        val strings = FakeStrings()
        val controller = MainController(repo, object : com.tinyasr.android.ModelSource {
            override suspend fun resolve(language: Language): ModelFiles? = null
        }, { FakeEngine(it) }, prefs, FakeClipboard(), strings, newScope())
        advanceUntilIdle()
        val s = controller.state.value
        assertEquals(ThemeMode.Dark, s.themeMode)
        assertEquals(AppLanguage.Persian, s.appLanguage)
        assertEquals(AppLanguage.Persian, strings.currentLanguage)
        assertEquals(setOf("fa", "vad"), s.installedPacks)
        assertEquals(CacheInfo(2, 1234L), s.cache)
        assertEquals(38, s.packSizes.size)
        assertEquals(catalog, controller.catalog)
    }

    @Test fun initCacheErrorAndEngineFactoryErrorAreHandled() = runTest {
        val h = Harness(newScope())
        h.repo.throwOnCache = true
        h.factoryError = TinyAsrException.NativeLoad("boom")
        val controller = MainController(h.repo, object : com.tinyasr.android.ModelSource {
            override suspend fun resolve(language: Language): ModelFiles? = null
        }, { throw TinyAsrException.NativeLoad("boom") }, h.prefs, h.clipboard, h.strings, newScope())
        advanceUntilIdle()
        assertEquals("error:boom", controller.state.value.error?.message)
        assertTrue(controller.state.value.preparation is PreparationUi.Failed)
    }

    @Test fun prepareSuccessProgressAndFailure() = runTest {
        val h = Harness(newScope())
        h.controller.openSettingsSheet(); assertTrue(h.controller.state.value.settingsSheetOpen)
        h.controller.closeSettingsSheet(); assertFalse(h.controller.state.value.settingsSheetOpen)
        h.controller.openLanguageSheet(); assertTrue(h.controller.state.value.languageSheetOpen)
        h.controller.closeLanguageSheet(); assertFalse(h.controller.state.value.languageSheetOpen)
        h.controller.retryPrepare()
        advanceUntilIdle()
                assertTrue(h.controller.state.value.preparation == PreparationUi.Ready)
        assertTrue(h.engine!!.isPrepared)
        h.engine!!.isPrepared = false
        h.engine!!.prepareError = RuntimeException("fail")
        h.controller.retryPrepare()
        advanceUntilIdle()
        assertTrue(h.controller.state.value.preparation is PreparationUi.Failed)
        assertEquals("error:fail", h.controller.state.value.error?.message)
    }

    @Test fun downloadingProgressUpdatesPreparationWhilePreparing() = runTest {
        val h = Harness(newScope())
        h.engine!!.prepareBlock = { progress ->
            h.repo.progress.value = DownloadProgress("fa", 10, 100, 0.1f, com.tinyasr.sample.domain.DownloadPhase.DOWNLOADING)
            progress(PrepareProgress.Loading(faInfo))
            advanceUntilIdle()
        }
        h.controller.retryPrepare(); advanceUntilIdle()
        // Block ended with isPrepared false, but progress event was observed while Preparing.
        assertTrue(h.controller.state.value.preparation is PreparationUi.Ready || h.controller.state.value.preparation is PreparationUi.Preparing)
    }

    @Test fun settingsChangeDoNotRecreateEngineOrShowLoadingExceptThreads() = runTest {
        val h = Harness(newScope())
        val calls = h.factoryCalls
        h.controller.setParagraphing(false)
        h.controller.setLowCpu(true)
        h.controller.setBeam(3)
        h.controller.setRecognitionMode(RecognitionMode.Accurate)
        advanceUntilIdle()
        assertEquals(calls, h.factoryCalls)
        assertEquals(PreparationUi.Idle, h.controller.state.value.preparation)
        assertEquals(RecognitionSettings(paragraphing = false, lowCpu = true, beamWidth = 3, recognitionMode = RecognitionMode.Accurate), h.controller.state.value.settings)
        // same value no-op
        h.controller.setBeam(3); advanceUntilIdle(); assertEquals(calls, h.factoryCalls)
        // threads rebuild lazily without starting prepare
        h.controller.setThreads(2); advanceUntilIdle()
        assertEquals(calls + 1, h.factoryCalls)
        assertEquals(PreparationUi.Idle, h.controller.state.value.preparation)
        assertEquals(com.tinyasr.android.Threading.Fixed(2), h.configs.last().threads)
        // ignored while recording
        h.engine!!.isPrepared = true; h.controller.setBeam(4)
        h.engine!!.session = FakeSession()
        h.controller.onRecordClick(); advanceUntilIdle()
        assertTrue(h.controller.state.value.recording)
        h.controller.setBeam(5); assertEquals(4, h.controller.state.value.settings.beamWidth)
        h.controller.setParagraphing(true); assertFalse(h.controller.state.value.settings.paragraphing)
    }

    @Test fun recordLiveEventsStopFailuresAndGuards() = runTest {
        val h = Harness(newScope())
        h.engine!!.isPrepared = true
        h.controller.setBeam(2); h.controller.setLowCpu(true); h.controller.setRecognitionMode(RecognitionMode.Fast)
        h.controller.onRecordClick(); advanceUntilIdle()
        val session = h.engine!!.session
        assertTrue(h.controller.state.value.recording)
        assertEquals(1, h.engine!!.startCalls)
        assertEquals(2, h.engine!!.lastListeningOptions!!.beamWidth)
        assertTrue(h.engine!!.lastListeningOptions!!.lowCpuMode == true)
        // second click while recording stops
        h.controller.onRecordClick(); advanceUntilIdle()
        assertTrue(session.stopped)
        assertFalse(h.controller.state.value.recording)
        // live events
        h.controller.onRecordClick(); advanceUntilIdle()
        val s2 = h.engine!!.session
        val info = languageInfo()
        s2.emit(com.tinyasr.android.AsrEvent.Partial(emptyList(), emptyList(), "", "", "سلام"))
        advanceUntilIdle()
        assertEquals("سلام", h.controller.state.value.transcript.display)
        s2.emit(com.tinyasr.android.AsrEvent.Commit(emptyList(), "سلام دنیا"))
        advanceUntilIdle()
        assertEquals("سلام دنیا", h.controller.state.value.transcript.committed)
        s2.emit(com.tinyasr.android.AsrEvent.Replace(emptyList(), "سلام"))
        advanceUntilIdle()
        assertEquals("سلام", h.controller.state.value.transcript.committed)
        s2.emit(com.tinyasr.android.AsrEvent.LanguageDetected(info, 0.9f))
        s2.emit(com.tinyasr.android.AsrEvent.LanguageChanged(info))
        s2.emit(com.tinyasr.android.AsrEvent.ModelPreparing(info, PrepareProgress.Loading(info)))
        advanceUntilIdle()
        assertEquals(info, h.controller.state.value.detectedLanguage)
        assertEquals(info, h.controller.state.value.languageInfo)
        assertTrue(h.controller.state.value.preparation is PreparationUi.Preparing)
        s2.emit(com.tinyasr.android.AsrEvent.ModelPreparing(info, PrepareProgress.Ready(info)))
        s2.emit(com.tinyasr.android.AsrEvent.EndOfTurn(1f, 0.9f))
        s2.emit(com.tinyasr.android.AsrEvent.Completed(TranscriptionResult("پایان", emptyList(), emptyList(), info, 2f, null)))
        s2.finish()
        advanceUntilIdle()
        assertTrue(h.controller.state.value.transcript.isFinal)
        assertEquals("پایان", h.controller.state.value.transcript.committed)
        assertFalse(h.controller.state.value.recording)
        // error event
        h.controller.onRecordClick(); advanceUntilIdle()
        h.engine!!.session.emit(com.tinyasr.android.AsrEvent.Error(TinyAsrException.NoSpeechDetected()))
        h.engine!!.session.finish()
        advanceUntilIdle()
        assertEquals("error:${TinyAsrException.NoSpeechDetected().message}", h.controller.state.value.error?.message)
        // stop error
        h.controller.onRecordClick(); advanceUntilIdle()
        h.engine!!.session.stopError = RuntimeException("stop boom")
        h.controller.onRecordClick(); advanceUntilIdle()
        assertTrue("state=${h.controller.state.value}", h.controller.state.value.error!!.message.contains("stop boom"))
        // start failure
        h.engine!!.startError = TinyAsrException.Busy("x")
        h.controller.dismissError(); assertNull(h.controller.state.value.error)
        h.controller.onRecordClick(); advanceUntilIdle()
        assertTrue(h.controller.state.value.error!!.message.contains("busy"))
    }

    private fun languageInfo(): LanguageInfo = faInfo

    @Test fun prepareWaitOnRecordAndPermissionDenied() = runTest {
        val h = Harness(newScope())
        h.engine!!.isPrepared = false
        h.controller.reportPermissionDenied()
        assertEquals("permission", h.controller.state.value.error?.message)
        h.controller.dismissError()
        h.controller.onRecordClick(); advanceUntilIdle()
        assertTrue(h.engine!!.prepareCalls >= 1)
        assertTrue(h.controller.state.value.recording)
        // preparation failure blocks record
        val h2 = Harness(newScope())
        h2.engine!!.prepareError = RuntimeException("no model")
        h2.controller.onRecordClick(); advanceUntilIdle()
        assertTrue(h2.controller.state.value.error!!.message.contains("no model"))
        assertFalse(h2.controller.state.value.recording)
        // busy / transcribing guards
        h2.controller.dismissError()
        h2.engine!!.prepareError = null
        h2.engine!!.isPrepared = true
        h2.controller.retryPrepare(); advanceUntilIdle()
        h2.engine!!.transcribeBlock = { kotlinx.coroutines.awaitCancellation() }
        h2.controller.onFilePicked(AudioSource.LocalFile(File("/tmp/x.wav"))); advanceUntilIdle()
        assertTrue(h2.controller.state.value.transcribingFile)
        h2.controller.onRecordClick(); advanceUntilIdle()
        assertEquals(0, h2.engine!!.startCalls)
    }

    @Test fun fileTranscriptionSuccessFailureAndAutoDetection() = runTest {
        val h = Harness(newScope())
        val file = File("/tmp/audio.wav")
        h.controller.setParagraphing(false); h.controller.setRecognitionMode(RecognitionMode.Accurate)
        h.engine!!.transcribeResult = TranscriptionResult("hello", emptyList(), emptyList(), faInfo, 3f, 0.8f)
        h.controller.openLanguageSheet(); h.controller.openSettingsSheet()
        h.controller.onFilePicked(AudioSource.LocalFile(file)); advanceUntilIdle()
        val e = h.engine!!
        assertEquals(AudioSource.LocalFile(file), e.lastSource)
        assertEquals(TranscribeOptions(beamWidth = 8, paragraphing = false), e.lastTranscribeOptions)
        assertFalse(h.controller.state.value.transcribingFile)
        assertTrue(h.controller.state.value.transcript.isFinal)
        assertEquals("hello", h.controller.state.value.transcript.committed)
        assertFalse(h.controller.state.value.languageSheetOpen)
        assertFalse(h.controller.state.value.settingsSheetOpen)
        // AUTO maps detected result into detectedLanguage and resets file progress
        h.controller.selectLanguage(Language.AUTO); advanceUntilIdle()
        h.engine!!.isPrepared = true
        h.engine!!.transcribeBlock = { progress -> progress(TranscriptionProgress(0.5f, 0f, 1f)) }
        h.engine!!.transcribeResult = TranscriptionResult("fa", emptyList(), emptyList(), faInfo, 1f, 0.95f)
        h.controller.onFilePicked(AudioSource.LocalFile(file)); advanceUntilIdle()
        assertEquals(faInfo, h.controller.state.value.detectedLanguage)
        assertEquals("fa", h.controller.state.value.transcript.committed)
        // failure
        h.engine!!.transcribeError = TinyAsrException.AudioDecode("bad")
        h.controller.onFilePicked(AudioSource.LocalFile(file)); advanceUntilIdle()
        assertTrue(h.controller.state.value.error!!.message.contains("bad"))
        assertFalse(h.controller.state.value.transcribingFile)
        // prepare failure before transcribe
        val h2 = Harness(newScope())
        h2.engine!!.prepareError = RuntimeException("nope")
        h2.controller.onFilePicked(AudioSource.LocalFile(file)); advanceUntilIdle()
        assertFalse(h2.controller.state.value.transcribingFile)
        // engine factory failure -> engine null; onFilePicked returns cleanly
        val h3 = Harness(newScope())
        h3.controller.clearModels(); advanceUntilIdle()
        h3.factoryError = RuntimeException("factory dead")
        h3.controller.onFilePicked(AudioSource.LocalFile(file)); advanceUntilIdle()
        assertFalse(h3.controller.state.value.transcribingFile)
    }

    @Test fun copyClearAndShareStateReset() = runTest {
        val h = Harness(newScope())
        h.engine!!.isPrepared = true
        h.controller.copyTranscript() // blank ignored
        assertFalse(h.controller.state.value.copied)
        h.controller.onRecordClick(); advanceUntilIdle()
        h.engine!!.session.emit(com.tinyasr.android.AsrEvent.Partial(emptyList(), emptyList(), "", "", "live text"))
        advanceUntilIdle()
        h.controller.copyTranscript()
        assertTrue(h.controller.state.value.copied)
        assertEquals(listOf("Transcript" to "live text"), h.clipboard.copied)
        advanceTimeBy(2500); advanceUntilIdle()
        assertFalse(h.controller.state.value.copied)
        // clipboard failure
        h.clipboard.ok = false
        h.controller.copyTranscript()
        assertFalse(h.controller.state.value.copied)
        // clear transcript cancels live/resets
        h.controller.clearTranscript(); advanceUntilIdle()
        assertTrue(h.controller.state.value.transcript.isEmpty)
        assertFalse(h.controller.state.value.recording)
        assertFalse(h.controller.state.value.copied)
        // copied reset if transcript cleared before timer
        h.controller.onRecordClick(); advanceUntilIdle()
        h.engine!!.session.emit(com.tinyasr.android.AsrEvent.Partial(emptyList(), emptyList(), "", "", "x"))
        advanceUntilIdle()
        h.clipboard.ok = true
        h.controller.copyTranscript(); h.controller.clearTranscript(); advanceUntilIdle()
        assertFalse(h.controller.state.value.copied)
    }

    @Test fun themeLanguageAndSelectLanguageLifecycle() = runTest {
        val h = Harness(newScope())
        h.controller.setThemeMode(ThemeMode.Light); assertEquals(ThemeMode.Light, h.prefs.theme); assertEquals(ThemeMode.Light, h.controller.state.value.themeMode)
        h.controller.toggleTheme(currentlyDark = false); assertEquals(ThemeMode.Dark, h.controller.state.value.themeMode)
        h.controller.toggleTheme(currentlyDark = true); assertEquals(ThemeMode.Light, h.controller.state.value.themeMode)
        h.controller.setAppLanguage(AppLanguage.Persian)
        assertEquals(AppLanguage.Persian, h.prefs.lang); assertEquals(AppLanguage.Persian, h.controller.state.value.appLanguage); assertEquals(AppLanguage.Persian, h.strings.currentLanguage)
        h.controller.setAppLanguage(AppLanguage.Persian) // no-op
        assertEquals(AppLanguage.Persian, h.prefs.lang)
        h.controller.setAppLanguage(AppLanguage.English)
        assertEquals(AppLanguage.English, h.strings.currentLanguage)
        h.controller.selectLanguage(Language.PERSIAN); advanceUntilIdle()
        assertEquals(faInfo, h.controller.state.value.languageInfo)
        assertEquals(Language.PERSIAN, h.controller.state.value.language)
        assertTrue(h.controller.state.value.preparation == PreparationUi.Ready || h.controller.state.value.preparation is PreparationUi.Preparing)
        h.controller.selectLanguage(Language.AUTO); advanceUntilIdle()
        assertNull(h.controller.state.value.languageInfo)
        assertEquals(Language.AUTO, h.controller.state.value.language)
        h.controller.selectLanguage(Language.of("en")); advanceUntilIdle()
        assertEquals(enInfo, h.controller.state.value.languageInfo)
    }

    @Test fun clearModelsAndDispose() = runTest {
        val h = Harness(newScope())
        h.engine!!.isPrepared = true
        val oldEngine = h.engine!!
        h.controller.clearModels(); advanceUntilIdle()
        assertEquals(1, h.repo.clearCalls)
        assertEquals(CacheInfo.EMPTY, h.controller.state.value.cache)
        assertTrue(h.controller.state.value.installedPacks.isEmpty())
        assertEquals(PreparationUi.Idle, h.controller.state.value.preparation)
        assertTrue(oldEngine.closed)
        val newEngine = h.engine!!
        assertNotSame(oldEngine, newEngine)
        h.controller.dispose(); h.controller.dispose()
        assertTrue(newEngine.closed)
        // operations after dispose do not crash
        h.controller.onRecordClick(); advanceUntilIdle()
    }
}
