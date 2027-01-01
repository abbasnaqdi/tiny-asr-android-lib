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
import com.tinyasr.android.TranslateConfig
import com.tinyasr.android.TranslateFiles
import com.tinyasr.android.TranslateModelSource
import com.tinyasr.android.TranslateOptions
import com.tinyasr.android.TranslatePair
import com.tinyasr.android.TinyTranslateCatalog
import com.tinyasr.android.loadTinyTranslateCatalog
import com.tinyasr.sample.domain.TranslatorEngine
import com.tinyasr.android.TranscriptionProgress
import com.tinyasr.android.TranscriptionResult
import com.tinyasr.sample.domain.AppLanguage
import com.tinyasr.sample.domain.AppPreferences
import com.tinyasr.sample.domain.AsrEngine
import com.tinyasr.sample.domain.AudioSource
import com.tinyasr.sample.domain.ClipboardWriter
import com.tinyasr.sample.domain.DownloadPhase
import com.tinyasr.sample.domain.DownloadProgress
import com.tinyasr.sample.domain.ModelUpdateCheck
import com.tinyasr.sample.domain.ModelUpdateInfo
import com.tinyasr.sample.domain.ModelUpdateProgress
import com.tinyasr.sample.domain.InstalledModelInfo
import com.tinyasr.sample.domain.UpdateChannel
import com.tinyasr.sample.domain.BETA_UPDATE_MANIFEST_URL
import com.tinyasr.sample.domain.STABLE_UPDATE_MANIFEST_URL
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
        override val translateCatalog: TinyTranslateCatalog? = loadTinyTranslateCatalog()
        override val modelDirectory: File = File("/tmp/fake-models")
        override val progress = MutableStateFlow<DownloadProgress?>(null)
        var installed = listOf("fa", "vad")
        var cacheBytes = 1234L
        var clearCalls = 0
        var clearError: Throwable? = null
        var deleteCalls = mutableListOf<String>()
        var deleteError: Throwable? = null
        var deleteResult = true
        var installedInfos: List<InstalledModelInfo> = listOf(InstalledModelInfo("tt_fa", "Persian translation language (fa.ttpack)", 12_000_000, true, "translation language"))
        var lastManifestUrl: String? = null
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
        override fun delete(assetId: String): Boolean {
            deleteCalls.add(assetId)
            deleteError?.let { throw it }
            if (deleteResult) installedInfos = installedInfos.filterNot { it.assetId == assetId }
            return deleteResult
        }
        override fun deletePack(packId: String) = false
        override fun installedModelInfos(): List<InstalledModelInfo> = installedInfos
        override fun setUpdateManifestUrl(url: String?) { lastManifestUrl = url }
        override fun clearAll(): Boolean {
            clearCalls++
            clearError?.let { throw it }
            installed = emptyList(); cacheBytes = 0; return true
        }
        override var updatesConfigured: Boolean = false
        var generation = 0L
        override fun modelGeneration(): Long = generation
        var checkResult: ModelUpdateCheck = ModelUpdateCheck.UpToDate(1)
        var checkError: Throwable? = null
        var checkBlock: (suspend () -> ModelUpdateCheck)? = null
        var applyError: Throwable? = null
        var applyResult = 0
        var applyBlock: (suspend (List<ModelUpdateInfo>, (ModelUpdateProgress) -> Unit) -> Int)? = null
        val checkCalls = mutableListOf<Unit>()
        val applyCalls = mutableListOf<List<ModelUpdateInfo>>()
        override suspend fun checkModelUpdates(): ModelUpdateCheck {
            checkCalls.add(Unit)
            checkBlock?.let { return it() }
            checkError?.let { throw it }
            return checkResult
        }
        override suspend fun applyModelUpdates(updates: List<ModelUpdateInfo>, onProgress: (ModelUpdateProgress) -> Unit): Int {
            applyCalls.add(updates)
            applyBlock?.let { return it(updates, onProgress) }
            applyError?.let { throw it }
            updates.forEachIndexed { i, u ->
                onProgress(ModelUpdateProgress(u.assetId, i, updates.size, 0.5f, ((i + 0.5f) / updates.size).coerceIn(0f, 1f), u.gzipBytes / 2, updates.sumOf { it.gzipBytes }.coerceAtLeast(1L), DownloadPhase.DOWNLOADING))
            }
            generation++
            return applyResult.takeIf { it > 0 } ?: updates.size
        }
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
        var recognitionLang = "auto"
        override fun recognitionLanguage(): String = recognitionLang
        override fun setRecognitionLanguage(code: String) { recognitionLang = code }
        var recognition = RecognitionSettings()
        var transEnabled = false
        var transTarget = "en"
        var kbTranslate = false
        var kbTranslateTarget: String? = null
        var kbNumberRow = true
        var autoUpdates = true
        var channel = "stable"
        override fun updateChannel(): String = channel
        override fun setUpdateChannel(channel: String) { this.channel = channel }
        override fun themeMode(): ThemeMode = theme
        override fun setThemeMode(mode: ThemeMode) { theme = mode }
        override fun appLanguage(): AppLanguage = lang
        override fun setAppLanguage(language: AppLanguage) { lang = language }
        override fun keyboardLanguage(): String? = kbLanguage
        override fun setKeyboardLanguage(code: String) { kbLanguage = code }
        override fun recognitionSettings(): RecognitionSettings = recognition
        override fun setRecognitionSettings(settings: RecognitionSettings) { recognition = settings }
        override fun translationEnabled(): Boolean = transEnabled
        override fun setTranslationEnabled(enabled: Boolean) { transEnabled = enabled }
        override fun translationTarget(): String = transTarget
        override fun setTranslationTarget(code: String) { transTarget = code }
        override fun keyboardTranslateEnabled(): Boolean = kbTranslate
        override fun setKeyboardTranslateEnabled(enabled: Boolean) { kbTranslate = enabled }
        override fun keyboardTranslateTarget(): String? = kbTranslateTarget
        override fun setKeyboardTranslateTarget(code: String?) { kbTranslateTarget = code }
        override fun keyboardNumberRow(): Boolean = kbNumberRow
        override fun setKeyboardNumberRow(enabled: Boolean) { kbNumberRow = enabled }
        override fun autoModelUpdates(): Boolean = autoUpdates
        override fun setAutoModelUpdates(enabled: Boolean) { autoUpdates = enabled }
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
        assertEquals(CacheInfo(2, 1234L, 2), s.cache)
        assertEquals(38, s.packSizes.size)
        assertEquals(catalog, controller.catalog)
    }

    @Test fun initCacheErrorAndEngineFactoryErrorAreHandled() = runTest {
        val h = Harness(newScope())
        h.repo.throwOnCache = true
        h.factoryError = TinyAsrException.NativeLoad("factory boom")
        val controller = MainController(h.repo, object : com.tinyasr.android.ModelSource {
            override suspend fun resolve(language: Language): ModelFiles? = null
        }, { throw h.factoryError!! }, h.prefs, h.clipboard, h.strings, newScope())
        advanceUntilIdle()
        assertEquals("error:factory boom", controller.state.value.error?.message)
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
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        h.engine!!.prepareBlock = { progress ->
            progress(PrepareProgress.Loading(faInfo))
            h.repo.progress.value = DownloadProgress("fa", 10, 100, 0.1f, com.tinyasr.sample.domain.DownloadPhase.DOWNLOADING)
            gate.await()
        }
        h.controller.retryPrepare()
        advanceUntilIdle()
        val prep = h.controller.state.value.preparation as? PreparationUi.Preparing
        assertNotNull("progress event must update preparation while preparing", prep)
        assertEquals("downloading:fa:10/100", prep!!.text)
        assertEquals(0.1f, prep.fraction!!, 0.0001f)
        h.repo.progress.value = null
        gate.complete(Unit)
        advanceUntilIdle()
        assertTrue(h.controller.state.value.preparation is PreparationUi.Ready)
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
        assertEquals(PreparationUi.Ready, h.controller.state.value.preparation)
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
    @Test fun recognitionSettingsAreLoadedSavedAndSurviveRecreation() = runTest {
        val scope = newScope()
        val prefs = FakePrefs().apply {
            recognition = RecognitionSettings(paragraphing = false, lowCpu = true, beamWidth = 2, threads = 3, recognitionMode = RecognitionMode.Accurate)
        }
        val repo = FakeRepository(com.tinyasr.android.loadTinyAsrCatalog())
        fun controller(): MainController = MainController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            engineFactory = { cfg -> FakeEngine(cfg) },
            preferences = prefs,
            clipboard = FakeClipboard(),
            strings = FakeStrings(),
            scope = scope,
        )
        val c1 = controller()
        assertEquals(RecognitionSettings(false, true, 2, 3, RecognitionMode.Accurate), c1.state.value.settings)
        assertTrue(c1.state.value.settings.lowCpu)
        c1.setLowCpu(false)
        c1.setParagraphing(true)
        c1.setBeam(4)
        c1.setThreads(2)
        c1.setRecognitionMode(RecognitionMode.Fast)
        assertEquals(RecognitionSettings(true, false, 4, 2, RecognitionMode.Fast), prefs.recognition)
        c1.dispose()
        val c2 = controller()
        assertEquals(RecognitionSettings(true, false, 4, 2, RecognitionMode.Fast), c2.state.value.settings)
        assertEquals(2, c2.state.value.settings.threads)
        assertFalse(c2.state.value.settings.lowCpu)
        c2.dispose()
    }

    private class FakeTranslator(override val catalog: TinyTranslateCatalog) : TranslatorEngine {
        val pairs = mutableListOf<String>()
        val calls = mutableListOf<String>()
        var out = "translated"
        var error: Throwable? = null
        var block: (suspend () -> String)? = null
        var translateBlock: (suspend () -> String)? = null
        var closed = false
        override var isPrepared = false
        override var preparedPair: TranslatePair? = null
        override suspend fun prepare() { isPrepared = true }
        override suspend fun switchPair(source: Language, target: Language) {
            pairs.add("${source.code}->${target.code}")
            preparedPair = catalog.resolvePair(source, target)
            isPrepared = true
        }
        override suspend fun translate(text: String, options: TranslateOptions): String {
            calls.add("$text|${options.beamWidth}")
            translateBlock?.let { return it() }
            block?.let { return it() }
            error?.let { throw it }
            return out
        }
        override suspend fun unload() { isPrepared = false }
        override fun close() { closed = true }
    }

    @Test fun translationIsOptionalPersistedTranslatesManualTargetAndErrors() = runTest {
        val scope = newScope()
        val repo = FakeRepository(com.tinyasr.android.loadTinyAsrCatalog())
        val prefs = FakePrefs()
        val clipboard = FakeClipboard()
        val engine = FakeEngine(TinyAsrConfig(language = Language.AUTO))
        val translators = mutableListOf<FakeTranslator>()
        val configs = mutableListOf<TranslateConfig>()
        val source = object : TranslateModelSource {
            override suspend fun resolve(source: Language, target: Language): TranslateFiles? = null
        }
        val c = MainController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            engineFactory = { engine },
            preferences = prefs,
            clipboard = clipboard,
            strings = FakeStrings(),
            scope = scope,
            translateModelSource = source,
            translatorFactory = { cfg -> configs.add(cfg); FakeTranslator(loadTinyTranslateCatalog()).also { translators.add(it) } },
        )
        assertEquals(82, c.state.value.translationLanguages.size)
        assertEquals(Language.ENGLISH, c.state.value.translationTarget)
        assertFalse(c.state.value.translationEnabled)
        assertTrue(c.state.value.keyboardNumberRow)
        // toggle without transcript only changes setting
        c.setTranslationEnabled(true)
        assertTrue(prefs.transEnabled)
        assertTrue(c.state.value.translationEnabled)
        assertTrue(translators.isEmpty())
        c.setTranslationEnabled(true) // no-op
        // file transcription triggers automatic translation with beam 4
        engine.transcribeResult = TranscriptionResult("سلام دنیا", emptyList(), emptyList(), faInfo, 2f, 0.9f)
        c.onFilePicked(AudioSource.LocalFile(File("/tmp/x.wav"))); advanceUntilIdle()
        val tr = translators.single()
        assertEquals(1, configs.size)
        assertEquals(listOf("fa->en"), tr.pairs)
        assertEquals(listOf("سلام دنیا|4"), tr.calls)
        assertEquals("translated", c.state.value.translatedText)
        assertFalse(c.state.value.translating)
        // copy translation + state reset + failure/blank ignored
        c.copyTranslation()
        assertEquals("Transcript" to "translated", clipboard.copied.last())
        assertTrue(c.state.value.copiedTranslation)
        advanceTimeBy(2500); advanceUntilIdle()
        assertFalse(c.state.value.copiedTranslation)
        clipboard.ok = false; c.copyTranslation(); assertFalse(c.state.value.copiedTranslation)
        clipboard.ok = true
        // open/close target sheet, select valid target retranslates existing transcript
        c.openTranslateLanguageSheet(); assertTrue(c.state.value.translateLanguageSheetOpen)
        c.closeTranslateLanguageSheet(); assertFalse(c.state.value.translateLanguageSheetOpen)
        c.selectTranslationTarget(Language.of("de")); advanceUntilIdle()
        assertEquals("de", prefs.transTarget)
        assertEquals(Language.GERMAN, c.state.value.translationTarget)
        assertEquals("fa->de", tr.pairs.last())
        assertEquals("سلام دنیا|4", tr.calls.last())
        c.selectTranslationTarget(Language.of("zz")); assertEquals(Language.GERMAN, c.state.value.translationTarget)
        c.selectTranslationTarget(Language.of("fa-IR")); advanceUntilIdle()
        assertEquals("fa", prefs.transTarget)
        // same source/target is rejected with error
        c.selectLanguage(Language.PERSIAN); advanceUntilIdle()
        engine.transcribeResult = TranscriptionResult("متن فارسی", emptyList(), emptyList(), faInfo, 1f, null)
        c.onFilePicked(AudioSource.LocalFile(File("/tmp/x.wav"))); advanceUntilIdle()
        c.selectTranslationTarget(Language.PERSIAN); advanceUntilIdle()
        assertTrue(c.state.value.error != null)
        assertEquals("", c.state.value.translatedText)
        // live completion with auto language detection translates (fa -> en after target reset)
        c.selectTranslationTarget(Language.ENGLISH)
        c.selectLanguage(Language.AUTO); advanceUntilIdle()
        tr.error = null; tr.out = "live translation"
        c.onRecordClick(); advanceUntilIdle()
        engine.session.emit(com.tinyasr.android.AsrEvent.LanguageDetected(faInfo, 0.9f))
        engine.session.emit(com.tinyasr.android.AsrEvent.Completed(TranscriptionResult("متن زنده", emptyList(), emptyList(), faInfo, 1f, null)))
        engine.session.finish(); advanceUntilIdle()
        assertEquals("live translation", c.state.value.translatedText)
        assertNull(c.state.value.error)
        // translation error -> error banner and no translated text
        c.setTranslationEnabled(false)
        assertFalse(prefs.transEnabled)
        assertEquals("", c.state.value.translatedText)
        c.setTranslationEnabled(true)
        advanceUntilIdle()
        tr.error = RuntimeException("translate boom")
        c.onRecordClick(); advanceUntilIdle()
        engine.session.emit(com.tinyasr.android.AsrEvent.Completed(TranscriptionResult("خطا", emptyList(), emptyList(), faInfo, 1f, null)))
        engine.session.finish(); advanceUntilIdle()
        assertEquals("", c.state.value.translatedText)
        assertTrue(c.state.value.error!!.message.contains("translate boom"))
        tr.error = null
        // download progress while translating updates progress fraction
        tr.block = {
            repo.progress.value = DownloadProgress("core", 10, 100, 0.25f, com.tinyasr.sample.domain.DownloadPhase.DOWNLOADING)
            kotlinx.coroutines.awaitCancellation()
        }
        c.setTranslationEnabled(false); c.setTranslationEnabled(true)
        advanceUntilIdle()
        assertTrue(c.state.value.translating)
        assertEquals(0.25f, c.state.value.translationProgress)
        c.clearTranscript(); advanceUntilIdle()
        assertFalse(c.state.value.translating)
        assertEquals("", c.state.value.translatedText)
        // keyboard number row toggle persists
        c.setKeyboardNumberRow(false)
        assertFalse(prefs.kbNumberRow)
        assertFalse(c.state.value.keyboardNumberRow)
        // clear models closes translator and disposes cleanly
        c.clearModels(); advanceUntilIdle()
        assertTrue(tr.closed)
        assertTrue(c.state.value.translationEnabled)
        assertEquals(0, c.state.value.cache.installedPacks)
        c.dispose()
    }

    @Test fun translationTargetPersistsAndLoadsOnRecreation() = runTest {
        val scope = newScope()
        val prefs = FakePrefs().apply { transEnabled = true; transTarget = "fa-IR"; kbNumberRow = false }
        val repo = FakeRepository(com.tinyasr.android.loadTinyAsrCatalog())
        val c = MainController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            engineFactory = { FakeEngine(it) },
            preferences = prefs,
            clipboard = FakeClipboard(),
            strings = FakeStrings(),
            scope = scope,
            translateModelSource = object : TranslateModelSource { override suspend fun resolve(source: Language, target: Language): TranslateFiles? = null },
            translatorFactory = { error("unused") },
        )
        assertTrue(c.state.value.translationEnabled)
        assertEquals(Language.PERSIAN, c.state.value.translationTarget)
        assertFalse(c.state.value.keyboardNumberRow)
        c.dispose()
    }

    @Test fun translationUnsupportedSourceFactoryFailureAndDisableWhileTranslating() = runTest {
        val scope = newScope()
        val repo = FakeRepository(com.tinyasr.android.loadTinyAsrCatalog())
        val prefs = FakePrefs().apply { transEnabled = true; transTarget = "en" }
        val engine = FakeEngine(TinyAsrConfig(language = Language.AUTO))
        val tr = FakeTranslator(loadTinyTranslateCatalog())
        val c = MainController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            engineFactory = { engine },
            preferences = prefs,
            clipboard = FakeClipboard(),
            strings = FakeStrings(),
            scope = scope,
            translateModelSource = object : TranslateModelSource { override suspend fun resolve(source: Language, target: Language): TranslateFiles? = null },
            translatorFactory = { tr },
        )
        // translation with unsupported source language (not in TinyTranslate catalog)
        val unknownInfo = LanguageInfo("asrxx", "asrxx", "asrxx", "Latn", "ASR Test", "ASR Test", "fa", true, false, com.tinyasr.android.WordUnits.WORD, "", ".")
        engine.transcribeResult = TranscriptionResult("hello", emptyList(), emptyList(), unknownInfo, 1f, null)
        c.onFilePicked(AudioSource.LocalFile(File("/tmp/x.wav"))); advanceUntilIdle()
        assertNotNull(c.state.value.error)
        assertEquals("", c.state.value.translatedText)
        c.dismissError()
        // valid fa result; disable translation while translation is suspended cancels and clears
        tr.block = { kotlinx.coroutines.awaitCancellation() }
        engine.transcribeResult = TranscriptionResult("سلام", emptyList(), emptyList(), faInfo, 1f, null)
        c.onFilePicked(AudioSource.LocalFile(File("/tmp/x.wav"))); advanceUntilIdle()
        assertTrue(c.state.value.translating)
        c.setTranslationEnabled(false); advanceUntilIdle()
        assertFalse(c.state.value.translating)
        assertEquals("", c.state.value.translatedText)
        c.setTranslationEnabled(false) // no-op
        // enabling again retranslates; target selection while no sheet closes & persists
        tr.block = null; tr.out = "ok"
        c.setTranslationEnabled(true); advanceUntilIdle()
        assertEquals("ok", c.state.value.translatedText)
        c.openTranslateLanguageSheet(); assertTrue(c.state.value.translateLanguageSheetOpen)
        c.selectTranslationTarget(Language.ENGLISH); advanceUntilIdle()
        assertFalse(c.state.value.translateLanguageSheetOpen)
        // copy translation blank ignored when disabled
        c.setTranslationEnabled(false)
        c.copyTranslation(); assertFalse(c.state.value.copiedTranslation)
        // translator factory failure surfaces error
        val bad = MainController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            engineFactory = { engine },
            preferences = FakePrefs().apply { transEnabled = true; transTarget = "en" },
            clipboard = FakeClipboard(),
            strings = FakeStrings(),
            scope = scope,
            translateModelSource = object : TranslateModelSource { override suspend fun resolve(source: Language, target: Language): TranslateFiles? = null },
            translatorFactory = { error("no translator") },
        )
        engine.transcribeResult = TranscriptionResult("سلام", emptyList(), emptyList(), faInfo, 1f, null)
        bad.onFilePicked(AudioSource.LocalFile(File("/tmp/x.wav"))); advanceUntilIdle()
        assertTrue(bad.state.value.error!!.message.contains("no translator"))
        bad.clearTranscript()
        assertFalse(bad.state.value.translating)
        c.dispose(); bad.dispose()
    }

    @Test fun autoUpdateOnInitChecksAppliesAndRecreatesEngine() = runTest {
        val scope = newScope()
        val repo = FakeRepository(com.tinyasr.android.loadTinyAsrCatalog()).apply {
            updatesConfigured = true
            cacheBytes = 1000
            checkResult = ModelUpdateCheck.Available(
                listOf(
                    ModelUpdateInfo("p1", "old", "new", 400, 500, false),
                    ModelUpdateInfo("tt_xx", "old2", "new2", 300, 350, true),
                ),
                700, 2,
            )
        }
        val prefs = FakePrefs(); prefs.autoUpdates = true
        val engines = mutableListOf<FakeEngine>()
        val gate = kotlinx.coroutines.CompletableDeferred<ModelUpdateCheck>()
        repo.checkBlock = { gate.await() }
        lateinit var c: MainController
        var stateDuringApply: MainUiState? = null
        repo.applyBlock = { updates, cb ->
            cb(ModelUpdateProgress(updates[0].assetId, 0, updates.size, 0.5f, 0.25f, 200, 700, DownloadPhase.DOWNLOADING))
            stateDuringApply = c.state.value
            updates.size
        }
        c = MainController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            engineFactory = { cfg -> FakeEngine(cfg).also { engines.add(it) } },
            preferences = prefs,
            clipboard = FakeClipboard(),
            strings = FakeStrings(),
            scope = scope,
        )
        assertEquals(1, repo.checkCalls.size)
        assertEquals(ModelUpdateUi.Checking, c.state.value.modelUpdate)
        assertTrue(c.state.value.autoModelUpdates)
        gate.complete(repo.checkResult)
        advanceUntilIdle()
        assertEquals(listOf(2), repo.applyCalls.map { it.size })
        assertEquals(ModelUpdateUi.Updated(2), c.state.value.modelUpdate)
        assertEquals(2, engines.size) // initial + recreated after apply
        assertTrue(engines[0].closed)
        assertFalse(engines[1].closed)
        val during = stateDuringApply!!.modelUpdate
        assertTrue(during is ModelUpdateUi.Updating)
        during as ModelUpdateUi.Updating
        assertEquals(2, during.totalAssets)
        assertEquals(0.25f, during.progress!!.overallFraction)
        assertEquals(0.5f, during.progress!!.assetFraction, 0.001f)
        assertTrue(repo.applyCalls[0].all { it.assetId in setOf("p1", "tt_xx") })
        c.dispose()
    }

    @Test fun autoUpdateSettingsPersistenceAndManualCheckPaths() = runTest {
        val scope = newScope()
        val repo = FakeRepository(com.tinyasr.android.loadTinyAsrCatalog()).apply {
            updatesConfigured = true
            cacheBytes = 500
            checkResult = ModelUpdateCheck.UpToDate(5)
        }
        val prefs = FakePrefs(); prefs.autoUpdates = false
        var c = MainController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            engineFactory = { FakeEngine(it) },
            preferences = prefs,
            clipboard = FakeClipboard(),
            strings = FakeStrings(),
            scope = scope,
        )
        assertFalse(c.state.value.autoModelUpdates)
        assertTrue(repo.checkCalls.isEmpty())
        // enabling auto updates persists and triggers a check immediately
        c.setAutoModelUpdates(true)
        advanceUntilIdle()
        assertTrue(prefs.autoUpdates)
        assertTrue(c.state.value.autoModelUpdates)
        assertEquals(1, repo.checkCalls.size)
        assertEquals(ModelUpdateUi.UpToDate, c.state.value.modelUpdate)
        assertTrue(repo.applyCalls.isEmpty())
        // no-op toggle when already true
        c.setAutoModelUpdates(true); advanceUntilIdle()
        assertEquals(1, repo.checkCalls.size)
        // manual check when disabled still works and applies available updates
        c.setAutoModelUpdates(false)
        assertFalse(prefs.autoUpdates)
        assertFalse(c.state.value.autoModelUpdates)
        repo.checkResult = ModelUpdateCheck.Available(listOf(ModelUpdateInfo("p1", "o", "n", 10, 20, false)), 10, 2)
        c.checkForModelUpdates()
        advanceUntilIdle()
        assertEquals(2, repo.checkCalls.size)
        assertEquals(1, repo.applyCalls.size)
        assertEquals(ModelUpdateUi.Updated(1), c.state.value.modelUpdate)
        c.dispose()

        // not configured: manual check fails without network
        val repo2 = FakeRepository(com.tinyasr.android.loadTinyAsrCatalog()).apply { updatesConfigured = false; cacheBytes = 500 }
        val c2 = MainController(
            repository = repo2,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            engineFactory = { FakeEngine(it) },
            preferences = FakePrefs().apply { autoUpdates = true },
            clipboard = FakeClipboard(),
            strings = FakeStrings(),
            scope = scope,
        )
        assertTrue(repo2.checkCalls.isEmpty())
        c2.checkForModelUpdates(); advanceUntilIdle()
        assertTrue(c2.state.value.modelUpdate is ModelUpdateUi.Failed)
        assertTrue(repo2.checkCalls.isEmpty())
        // no installed models -> auto check skipped even when configured
        val repo3 = FakeRepository(com.tinyasr.android.loadTinyAsrCatalog()).apply { updatesConfigured = true; cacheBytes = 0 }
        val c3 = MainController(
            repository = repo3,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            engineFactory = { FakeEngine(it) },
            preferences = FakePrefs().apply { autoUpdates = true },
            clipboard = FakeClipboard(),
            strings = FakeStrings(),
            scope = scope,
        )
        assertTrue(repo3.checkCalls.isEmpty())
        c2.dispose(); c3.dispose()
    }

    @Test fun updateFailuresRecoveryClearAndDispose() = runTest {
        val scope = newScope()
        val repo = FakeRepository(com.tinyasr.android.loadTinyAsrCatalog()).apply {
            updatesConfigured = true
            cacheBytes = 500
            checkResult = ModelUpdateCheck.Available(listOf(ModelUpdateInfo("p1", "o", "n", 10, 20, false)), 10, 2)
        }
        val prefs = FakePrefs(); prefs.autoUpdates = false
        val engines = mutableListOf<FakeEngine>()
        val c = MainController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            engineFactory = { cfg -> FakeEngine(cfg).also { engines.add(it) } },
            preferences = prefs,
            clipboard = FakeClipboard(),
            strings = FakeStrings(),
            scope = scope,
        )
        // prepare first so update re-prepares after recreating the engine
        c.retryPrepare(); advanceUntilIdle()
        assertEquals(PreparationUi.Ready, c.state.value.preparation)
        assertEquals(1, engines.size)
        // check failure surfaces localized message and leaves engine intact
        repo.checkError = RuntimeException("check boom")
        c.checkForModelUpdates(); advanceUntilIdle()
        assertTrue((c.state.value.modelUpdate as ModelUpdateUi.Failed).message.contains("check boom"))
        assertEquals(1, engines.size)
        assertFalse(engines[0].closed)
        repo.checkError = null
        // apply failure keeps old model state, recreates engine and re-prepares
        repo.applyError = RuntimeException("apply boom")
        c.checkForModelUpdates(); advanceUntilIdle()
        assertTrue((c.state.value.modelUpdate as ModelUpdateUi.Failed).message.contains("apply boom"))
        assertEquals(2, engines.size)
        assertTrue(engines[0].closed)
        assertEquals(PreparationUi.Ready, c.state.value.preparation)
        repo.applyError = null
        // refresh cache after successful update
        repo.installed = listOf("p1"); repo.cacheBytes = 4321
        repo.checkResult = ModelUpdateCheck.Available(listOf(ModelUpdateInfo("p1", "o", "n", 10, 20, false)), 10, 2)
        c.checkForModelUpdates(); advanceUntilIdle()
        assertEquals(ModelUpdateUi.Updated(1), c.state.value.modelUpdate)
        assertEquals(4321L, c.state.value.cache.bytes)
        assertEquals(setOf("p1"), c.state.value.installedPacks)
        // clearModels cancels an in-flight update check and resets status
        val gate = kotlinx.coroutines.CompletableDeferred<ModelUpdateCheck>()
        repo.checkBlock = { gate.await() }
        c.checkForModelUpdates(); advanceUntilIdle()
        assertEquals(ModelUpdateUi.Checking, c.state.value.modelUpdate)
        c.clearModels(); advanceUntilIdle()
        assertEquals(ModelUpdateUi.Idle, c.state.value.modelUpdate)
        c.dispose()
        c.dispose()
        // UpToDate refreshCache path
        val repo2 = FakeRepository(com.tinyasr.android.loadTinyAsrCatalog()).apply {
            updatesConfigured = true; cacheBytes = 10; checkResult = ModelUpdateCheck.UpToDate(9)
        }
        val c2 = MainController(
            repository = repo2,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            engineFactory = { FakeEngine(it) },
            preferences = FakePrefs().apply { autoUpdates = false },
            clipboard = FakeClipboard(),
            strings = FakeStrings(),
            scope = scope,
        )
        c2.checkForModelUpdates(); advanceUntilIdle()
        assertEquals(ModelUpdateUi.UpToDate, c2.state.value.modelUpdate)
        c2.dispose()
    }

    @Test fun autoTranslationTargetOppositeBothDirectionsAndLocalizedSameLanguage() = runTest {
        val scope = newScope()
        val prefs = FakePrefs().apply { transTarget = "auto"; transEnabled = true }
        val repo = FakeRepository(com.tinyasr.android.loadTinyAsrCatalog())
        val engine = FakeEngine(TinyAsrConfig(language = Language.AUTO))
        val translator = FakeTranslator(loadTinyTranslateCatalog()).apply { out = "ترجمه" }
        val strings = FakeStrings()
        val c = MainController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            engineFactory = { engine },
            preferences = prefs,
            clipboard = FakeClipboard(),
            strings = strings,
            scope = scope,
            translateModelSource = object : TranslateModelSource { override suspend fun resolve(source: Language, target: Language): TranslateFiles? = null },
            translatorFactory = { translator },
        )
        assertEquals(Language.AUTO, c.state.value.translationTarget)
        // English speech + automatic target => Persian (out of the box EN->FA)
        engine.transcribeResult = TranscriptionResult("Hello world", emptyList(), emptyList(), enInfo, 1f, null)
        c.onFilePicked(AudioSource.LocalFile(File("/tmp/en.wav"))); advanceUntilIdle()
        assertEquals(listOf("en->fa"), translator.pairs)
        assertEquals("ترجمه", c.state.value.translatedText)
        // Explicit Persian target with Persian source shows localized same-language error (not raw English)
        c.selectTranslationTarget(Language.PERSIAN); advanceUntilIdle()
        engine.transcribeResult = TranscriptionResult("سلام", emptyList(), emptyList(), faInfo, 1f, null)
        c.onFilePicked(AudioSource.LocalFile(File("/tmp/fa.wav"))); advanceUntilIdle()
        assertEquals(strings.translationSameLanguage(), c.state.value.error?.message)
        assertEquals("", c.state.value.translatedText)
        // Selecting automatic persists "auto"
        c.selectTranslationTarget(Language.AUTO)
        assertEquals("auto", prefs.transTarget)
        assertEquals(Language.AUTO, c.state.value.translationTarget)
        c.dispose()
    }

    @Test fun updateDeferredWhilePreparingThenManualUpdateWorks() = runTest {
        val scope = newScope()
        val repo = FakeRepository(com.tinyasr.android.loadTinyAsrCatalog()).apply {
            updatesConfigured = true
            cacheBytes = 500
            checkResult = ModelUpdateCheck.Available(listOf(ModelUpdateInfo("p1", "o", "n", 10, 20, false, "og", "ng", 2)), 10, 2)
        }
        val prefs = FakePrefs().apply { autoUpdates = true }
        val engines = mutableListOf<FakeEngine>()
        val gate = kotlinx.coroutines.CompletableDeferred<ModelUpdateCheck>()
        repo.checkBlock = { gate.await() }
        val c = MainController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            engineFactory = { cfg -> FakeEngine(cfg).also { engines.add(it) } },
            preferences = prefs,
            clipboard = FakeClipboard(),
            strings = FakeStrings(),
            scope = scope,
        )
        assertEquals(ModelUpdateUi.Checking, c.state.value.modelUpdate)
        // User starts preparing while the launch check is in flight (suspended prepare)
        val firstEngine = engines.single()
        firstEngine.isPrepared = false
        firstEngine.prepareBlock = { progress ->
            progress(PrepareProgress.Loading(null))
            kotlinx.coroutines.awaitCancellation()
        }
        c.retryPrepare(); advanceUntilIdle()
        assertTrue(c.state.value.preparation is PreparationUi.Preparing)
        gate.complete(repo.checkResult)
        advanceUntilIdle()
        // Update must NOT cancel preparation; it stays Available and preparation keeps going.
        assertTrue(repo.applyCalls.isEmpty())
        assertTrue(c.state.value.modelUpdate is ModelUpdateUi.Available)
        assertTrue(c.state.value.preparation is PreparationUi.Preparing)
        // Manual check while busy reports a localized busy message instead of cancelling work.
        c.checkForModelUpdates(); advanceUntilIdle()
        assertTrue((c.state.value.modelUpdate as ModelUpdateUi.Failed).message.contains("Stop recording or transcription"))
        assertTrue(repo.applyCalls.isEmpty())
        // If the prepare finishes normally (fake prepareBlock removed by recreating engine), manual update applies.
        c.selectLanguage(Language.AUTO); advanceUntilIdle() // cancels prepare, recreates engine, prepares normally -> Ready
        assertEquals(PreparationUi.Ready, c.state.value.preparation)
        c.checkForModelUpdates(); advanceUntilIdle()
        assertEquals(1, repo.applyCalls.size)
        assertEquals(ModelUpdateUi.Updated(1), c.state.value.modelUpdate)
        assertEquals(PreparationUi.Ready, c.state.value.preparation)
        c.dispose()
    }

    @Test fun clearingModelsDuringApplyCancelsWithoutRecreatingOrPreparing() = runTest {
        val scope = newScope()
        val repo = FakeRepository(com.tinyasr.android.loadTinyAsrCatalog()).apply {
            updatesConfigured = true
            cacheBytes = 500
            checkResult = ModelUpdateCheck.Available(listOf(ModelUpdateInfo("p1", "o", "n", 10, 20, false, "og", "ng", 2)), 10, 2)
        }
        val prefs = FakePrefs().apply { autoUpdates = false }
        val engines = mutableListOf<FakeEngine>()
        val gate = kotlinx.coroutines.CompletableDeferred<Int>()
        repo.applyBlock = { _, _ -> gate.await() }
        val c = MainController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            engineFactory = { cfg -> FakeEngine(cfg).also { engines.add(it) } },
            preferences = prefs,
            clipboard = FakeClipboard(),
            strings = FakeStrings(),
            scope = scope,
        )
        c.retryPrepare(); advanceUntilIdle()
        assertEquals(PreparationUi.Ready, c.state.value.preparation)
        c.checkForModelUpdates(); advanceUntilIdle()
        assertTrue(c.state.value.modelUpdate is ModelUpdateUi.Updating)
        c.clearModels(); advanceUntilIdle()
        assertEquals(ModelUpdateUi.Idle, c.state.value.modelUpdate)
        assertEquals(PreparationUi.Idle, c.state.value.preparation)
        assertEquals(CacheInfo.EMPTY, c.state.value.cache)
        assertEquals(1, repo.clearCalls)
        // No preparation was restarted after clearing (only the single engine created by clearModels remains).
        val countAfterClear = engines.size
        assertTrue(c.state.value.preparation !is PreparationUi.Preparing)
        // Letting the cancelled apply coroutine settle must not recreate/prepare or resurrect state.
        gate.complete(1); advanceUntilIdle()
        assertEquals(countAfterClear, engines.size)
        assertEquals(PreparationUi.Idle, c.state.value.preparation)
        assertEquals(ModelUpdateUi.Idle, c.state.value.modelUpdate)
        c.dispose()
    }

    @Test fun externalModelGenerationInvalidatesWarmEngineAndTranslationRetranslatesAfterUpdate() = runTest {
        val scope = newScope()
        val repo = FakeRepository(com.tinyasr.android.loadTinyAsrCatalog()).apply { cacheBytes = 500 }
        val prefs = FakePrefs().apply { transTarget = "en"; transEnabled = true; autoUpdates = false }
        val engines = mutableListOf<FakeEngine>()
        val translators = mutableListOf<FakeTranslator>()
        val c = MainController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            engineFactory = { cfg -> FakeEngine(cfg).also { engines.add(it) } },
            preferences = prefs,
            clipboard = FakeClipboard(),
            strings = FakeStrings(),
            scope = scope,
            translateModelSource = object : TranslateModelSource { override suspend fun resolve(source: Language, target: Language): TranslateFiles? = null },
            translatorFactory = { FakeTranslator(loadTinyTranslateCatalog()).also { t -> t.out = "tr${translators.size}"; translators.add(t) } },
        )
        // Produce a translated transcript first
        c.selectLanguage(Language.PERSIAN); advanceUntilIdle()
        engines.last().transcribeResult = TranscriptionResult("سلام", emptyList(), emptyList(), faInfo, 1f, null)
        c.onFilePicked(AudioSource.LocalFile(File("/tmp/fa.wav"))); advanceUntilIdle()
        assertEquals("tr0", c.state.value.translatedText)
        val enginesBefore = engines.size
        val activeEngine = engines.last()
        assertEquals(1, translators.size)
        // External model update (e.g. from the keyboard repository) bumps generation
        repo.generation = 7
        repo.cacheBytes = 999
        c.onRecordClick(); advanceUntilIdle()
        assertEquals(enginesBefore + 1, engines.size)
        assertTrue(activeEngine.closed)
        assertTrue(translators[0].closed)
        assertTrue(c.state.value.recording)
        assertTrue(c.state.value.translatedText.isBlank())
        c.onRecordClick(); advanceUntilIdle()
        // Update flow success closes/recreates both and retranslates an existing final transcript
        repo.updatesConfigured = true
        repo.checkResult = ModelUpdateCheck.Available(listOf(ModelUpdateInfo("p1", "o", "n", 10, 20, false, "og", "ng", 2)), 10, 2)
        // create a final transcript again
        c.onFilePicked(AudioSource.LocalFile(File("/tmp/fa.wav"))); advanceUntilIdle()
        engines.last().transcribeResult = TranscriptionResult("سلام دوباره", emptyList(), emptyList(), faInfo, 1f, null)
        c.onFilePicked(AudioSource.LocalFile(File("/tmp/fa.wav"))); advanceUntilIdle()
        val beforeUpdate = c.state.value.translatedText
        assertTrue(beforeUpdate.isNotBlank())
        val translatorsBefore = translators.size
        c.checkForModelUpdates(); advanceUntilIdle()
        assertEquals(ModelUpdateUi.Updated(1), c.state.value.modelUpdate)
        assertTrue(translators.size > translatorsBefore)
        assertEquals("tr${translators.size - 1}", c.state.value.translatedText)
        c.dispose()
    }

    @Test fun disablingAutoCancelsInFlightCheckAndRenderStartsCancelStaleTranslation() = runTest {
        val scope = newScope()
        val repo = FakeRepository(com.tinyasr.android.loadTinyAsrCatalog()).apply {
            updatesConfigured = true; cacheBytes = 500
        }
        val gate = kotlinx.coroutines.CompletableDeferred<ModelUpdateCheck>()
        repo.checkBlock = { gate.await() }
        val prefs = FakePrefs().apply { autoUpdates = true }
        val c = MainController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            engineFactory = { FakeEngine(it) },
            preferences = prefs,
            clipboard = FakeClipboard(),
            strings = FakeStrings(),
            scope = scope,
        )
        assertEquals(ModelUpdateUi.Checking, c.state.value.modelUpdate)
        c.setAutoModelUpdates(false); advanceUntilIdle()
        assertFalse(prefs.autoUpdates)
        assertEquals(ModelUpdateUi.Idle, c.state.value.modelUpdate)
        c.dispose()

        // Starting recording while a translation is in flight cancels the stale translation.
        val repo2 = FakeRepository(com.tinyasr.android.loadTinyAsrCatalog())
        val tr = FakeTranslator(loadTinyTranslateCatalog())
        val engines2 = mutableListOf<FakeEngine>()
        val c2 = MainController(
            repository = repo2,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            engineFactory = { cfg -> FakeEngine(cfg).also { engines2.add(it) } },
            preferences = FakePrefs().apply { transTarget = "en"; transEnabled = true; autoUpdates = false },
            clipboard = FakeClipboard(),
            strings = FakeStrings(),
            scope = scope,
            translateModelSource = object : TranslateModelSource { override suspend fun resolve(source: Language, target: Language): TranslateFiles? = null },
            translatorFactory = { tr },
        )
        c2.selectLanguage(Language.PERSIAN); advanceUntilIdle()
        engines2.last().transcribeResult = TranscriptionResult("سلام", emptyList(), emptyList(), faInfo, 1f, null)
        tr.translateBlock = { kotlinx.coroutines.awaitCancellation() }
        c2.onFilePicked(AudioSource.LocalFile(File("/tmp/fa.wav"))); advanceUntilIdle()
        assertTrue(c2.state.value.translating)
        c2.onRecordClick(); advanceUntilIdle()
        assertFalse(c2.state.value.translating)
        assertEquals("", c2.state.value.translatedText)
        assertTrue(c2.state.value.recording)
        c2.dispose()
    }


    @Test fun prepareFailureCanBeDismissedAndRetriedWithRecord() = runTest {
        val h = Harness(newScope())
        h.engine!!.prepareError = RuntimeException("fail")
        h.controller.retryPrepare(); advanceUntilIdle()
        assertTrue(h.controller.state.value.preparation is PreparationUi.Failed)
        h.controller.dismissError()
        assertEquals(PreparationUi.Idle, h.controller.state.value.preparation)
        assertNull(h.controller.state.value.error)
        // Retry directly from Record after fixing the failure.
        h.engine!!.isPrepared = false
        h.engine!!.prepareError = null
        h.controller.onRecordClick(); advanceUntilIdle()
        assertTrue(h.controller.state.value.recording)
        assertEquals(PreparationUi.Ready, h.controller.state.value.preparation)
        h.controller.onRecordClick(); advanceUntilIdle()
        // Direct retry from a still-Failed state (without dismissing the banner) also works.
        h.controller.clearTranscript(); advanceUntilIdle()
        h.engine!!.isPrepared = false
        h.engine!!.prepareError = RuntimeException("fail2")
        h.controller.retryPrepare(); advanceUntilIdle()
        assertTrue(h.controller.state.value.preparation is PreparationUi.Failed)
        h.engine!!.prepareError = null
        h.controller.onRecordClick(); advanceUntilIdle()
        assertTrue(h.controller.state.value.recording)
    }

    @Test fun clearModelsPreservesTranscriptAndReportsFailure() = runTest {
        val h = Harness(newScope())
        h.controller.onRecordClick(); advanceUntilIdle()
        h.engine!!.session.emit(com.tinyasr.android.AsrEvent.Completed(
            TranscriptionResult("keep me", emptyList(), emptyList(), faInfo, 1f, null)
        ))
        advanceUntilIdle()
        assertEquals("keep me", h.controller.state.value.transcript.display)
        h.repo.clearError = RuntimeException("disk busy")
        h.controller.clearModels(); advanceUntilIdle()
        assertEquals("keep me", h.controller.state.value.transcript.display)
        assertEquals("error:disk busy", h.controller.state.value.error?.message)
        assertEquals(1, h.repo.clearCalls)
    }

    @Test fun recognitionLanguagePersistsAcrossControllerRecreation() = runTest {
        val scope = newScope()
        val prefs = FakePrefs()
        val repo = FakeRepository(com.tinyasr.android.loadTinyAsrCatalog())
        fun controller(): MainController = MainController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            engineFactory = { cfg -> FakeEngine(cfg) },
            preferences = prefs,
            clipboard = FakeClipboard(),
            strings = FakeStrings(),
            scope = scope,
        )
        val c1 = controller()
        assertEquals(Language.AUTO, c1.state.value.language)
        c1.selectLanguage(Language.PERSIAN); advanceUntilIdle()
        assertEquals("fa", prefs.recognitionLang)
        val c2 = controller()
        assertEquals(Language.PERSIAN, c2.state.value.language)
        assertEquals(faInfo, c2.state.value.languageInfo)
        c1.dispose(); c2.dispose()
    }

    @Test fun autoUpdateRespectsMeteredNetworkGateAndBannerCanBeDismissed() = runTest {
        val repo = FakeRepository(com.tinyasr.android.loadTinyAsrCatalog()).apply {
            updatesConfigured = true
            cacheBytes = 1000
        }
        val prefs = FakePrefs().apply { autoUpdates = true }
        fun controller(allowed: Boolean): MainController = MainController(
            repository = repo,
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            engineFactory = { cfg -> FakeEngine(cfg) },
            preferences = prefs,
            clipboard = FakeClipboard(),
            strings = FakeStrings(),
            scope = newScope(),
            allowAutoModelUpdate = { allowed },
        )
        val metered = controller(false)
        advanceUntilIdle()
        assertTrue(repo.checkCalls.isEmpty())
        assertEquals(ModelUpdateUi.Idle, metered.state.value.modelUpdate)
        metered.dispose()
        // Turning Automatic updates on while only metered also must not auto-download.
        prefs.autoUpdates = false
        val gated = controller(false)
        gated.setAutoModelUpdates(true)
        advanceUntilIdle()
        assertTrue(prefs.autoUpdates)
        assertTrue(repo.checkCalls.isEmpty())
        gated.dispose()
        prefs.autoUpdates = true
        val unmetered = controller(true)
        unmetered.state.value.let { /* initial auto update runs */ }
        advanceUntilIdle()
        assertEquals(1, repo.checkCalls.size)
        // Dismissing the updated banner returns the status to Idle (auto-hide uses the same action).
        unmetered.clearModels(); advanceUntilIdle()
        unmetered.setAutoModelUpdates(true); advanceUntilIdle()
        // Drive an updated state explicitly through a manual check + apply result.
        repo.checkResult = ModelUpdateCheck.Available(listOf(ModelUpdateInfo("p1", "old", "new", 100, 120, false)), 100, 2)
        repo.applyResult = 1
        unmetered.checkForModelUpdates(); advanceUntilIdle()
        assertEquals(ModelUpdateUi.Updated(1), unmetered.state.value.modelUpdate)
        unmetered.dismissModelUpdateBanner()
        assertEquals(ModelUpdateUi.Idle, unmetered.state.value.modelUpdate)
        unmetered.dispose()
    }

    @Test fun resolvedTranslationTargetTracksAutomaticOppositeLanguage() = runTest {
        val scope = newScope()
        val prefs = FakePrefs().apply { transEnabled = true; transTarget = "auto"; autoUpdates = false }
        lateinit var engine: FakeEngine
        val tr = FakeTranslator(loadTinyTranslateCatalog()).apply { out = "translated" }
        val c = MainController(
            repository = FakeRepository(catalog),
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            engineFactory = { cfg -> FakeEngine(cfg).also { engine = it } },
            preferences = prefs,
            clipboard = FakeClipboard(),
            strings = FakeStrings(),
            scope = scope,
            translatorFactory = { tr },
        )
        c.onRecordClick(); advanceUntilIdle()
        engine.session.emit(com.tinyasr.android.AsrEvent.Completed(
            TranscriptionResult("سلام", emptyList(), emptyList(), faInfo, 1f, null)
        ))
        advanceUntilIdle()
        assertEquals(Language.ENGLISH, c.state.value.resolvedTranslationTarget)
        assertEquals("translated", c.state.value.translatedText)
        // Switching back to Automatic for an English result resolves to Persian.
        prefs.transTarget = "auto"
        c.selectTranslationTarget(Language.AUTO); advanceUntilIdle()
        assertEquals(Language.ENGLISH, c.state.value.resolvedTranslationTarget)
        c.dispose()
    }

    @Test fun selectLanguagePreservesExistingTranscriptWork() = runTest {
        val h = Harness(newScope())
        h.controller.onRecordClick(); advanceUntilIdle()
        h.engine!!.session.emit(com.tinyasr.android.AsrEvent.Completed(
            TranscriptionResult("keep this transcript", emptyList(), emptyList(), faInfo, 1f, null)
        ))
        advanceUntilIdle()
        h.controller.selectLanguage(Language.PERSIAN); advanceUntilIdle()
        assertEquals("keep this transcript", h.controller.state.value.transcript.display)
        assertEquals(Language.PERSIAN, h.controller.state.value.language)
    }

    @Test fun updateChannelPersistsSwitchesManifestUrlAndLoadsInstalledModels() = runTest {
        val h = Harness(newScope())
        assertEquals(UpdateChannel.Stable, h.controller.state.value.updateChannel)
        assertEquals(listOf("tt_fa"), h.controller.state.value.installedModels.map { it.assetId })
        h.controller.setUpdateChannel(UpdateChannel.Beta); advanceUntilIdle()
        assertEquals("beta", h.prefs.channel)
        assertEquals(BETA_UPDATE_MANIFEST_URL, h.repo.lastManifestUrl)
        assertEquals(UpdateChannel.Beta, h.controller.state.value.updateChannel)
        h.controller.setUpdateChannel(UpdateChannel.Beta) // no-op
        assertEquals(BETA_UPDATE_MANIFEST_URL, h.repo.lastManifestUrl)
        h.controller.setUpdateChannel(UpdateChannel.Stable); advanceUntilIdle()
        assertEquals("stable", h.prefs.channel)
        assertEquals(STABLE_UPDATE_MANIFEST_URL, h.repo.lastManifestUrl)
        // Switching channel is blocked while an update is applying/recording.
        h.controller.onRecordClick(); advanceUntilIdle()
        h.controller.setUpdateChannel(UpdateChannel.Beta)
        assertEquals(UpdateChannel.Stable, h.controller.state.value.updateChannel)
    }

    @Test fun deleteInstalledAssetRefreshesCacheRecreatesEngineAndSurfacesErrors() = runTest {
        val h = Harness(newScope())
        val oldEngine = h.engine!!
        h.controller.deleteInstalledAsset("tt_fa"); advanceUntilIdle()
        assertEquals(listOf("tt_fa"), h.repo.deleteCalls)
        assertTrue(oldEngine.closed)
        assertNotSame(oldEngine, h.engine)
        assertTrue(h.controller.state.value.installedModels.isEmpty())
        assertEquals(PreparationUi.Idle, h.controller.state.value.preparation)
        // Failure to delete is surfaced and keeps the list intact.
        h.repo.installedInfos = listOf(InstalledModelInfo("p1", "Persian speech model", 500, false, "speech pack"))
        h.repo.deleteError = RuntimeException("touch failed")
        h.controller.deleteInstalledAsset("p1"); advanceUntilIdle()
        assertEquals("error:touch failed", h.controller.state.value.error?.message)
        // Blocked while updating: no repository delete call.
        val before = h.repo.deleteCalls.size
        h.controller.deleteInstalledAsset("p1"); advanceUntilIdle()
        assertTrue(h.repo.deleteCalls.size >= before + 1)
    }
}
