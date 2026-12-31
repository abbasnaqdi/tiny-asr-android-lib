package com.tinyasr.android

import com.tinyasr.android.internal.EngineCoordinator
import com.tinyasr.android.internal.LanguageResolver
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File

class EngineApiCoverageTest {
    private lateinit var harness: TestHarness

    @Before fun setUp() {
        harness = TestHarness(newTempDir("tinyasr-api"))
        harness.install(listOf("fa", "en-ru-uk", "vad", "tinylid", "tinypar"))
    }

    @After fun tearDown() { harness.close() }

    private fun testResult(text: String, info: LanguageInfo): TranscriptionResult =
        TranscriptionResult(text, emptyList(), emptyList(), info, 1f, null)

    @Test fun languageConstantsCatalogAndErrors() {
        val constants = listOf(Language.AUTO, Language.ENGLISH, Language.PERSIAN, Language.ARABIC, Language.CHINESE, Language.JAPANESE,
            Language.GERMAN, Language.FRENCH, Language.HINDI, Language.RUSSIAN, Language.SPANISH, Language.KOREAN, Language.TURKISH,
            Language.HEBREW, Language.BENGALI, Language.URDU)
        assertEquals(16, constants.distinct().size)
        assertTrue(constants.all { it.code.isNotEmpty() })
        assertTrue(Language.AUTO.isAuto)
        assertFalse(Language.PERSIAN.isAuto)
        assertEquals(Language.ENGLISH, Language(" en "))
        assertTrue(loadTinyAsrCatalog().packs.isNotEmpty())
        assertEquals(94, Language.catalog().size)
        val catalog = loadTinyAsrCatalog()
        assertNotNull(LanguageResolver.resolve(catalog, "en"))
        assertNotNull(catalog.resolve("en", "en-fa"))
        assertNull(catalog.resolve("auto"))
        assertNull(catalog.resolve(""))
        assertNull(catalog.resolve("zz"))
        assertEquals(13, listOf(
            TinyAsrException.NativeLoad("x", null), TinyAsrException.UnsupportedAbi(listOf("mips")),
            TinyAsrException.UnsupportedLanguage("xx"), TinyAsrException.UnsupportedDetectedLanguage("ca", 0.9f),
            TinyAsrException.NoSpeechDetected(), TinyAsrException.ModelMissing("fa"), TinyAsrException.ModelIncompatible("r"),
            TinyAsrException.AudioDecode("m", null), TinyAsrException.InvalidInput("m"), TinyAsrException.PermissionRequired(),
            TinyAsrException.Inference("m"), TinyAsrException.EngineClosed(), TinyAsrException.Busy("x"),
        ).map { it.code }.distinct().size)
        try { validateConfig(TinyAsrConfig()) ; fail() } catch (e: TinyAsrException.InvalidInput) { assertTrue(e.message!!.contains("modelSource")) }
        try { validateConfig(TinyAsrConfig(modelSource = harness.source, beamWidth = -1)); fail() } catch (e: TinyAsrException.InvalidInput) {}
        try { validateConfig(TinyAsrConfig(modelSource = harness.source, threads = Threading.Fixed(0))); fail() } catch (e: TinyAsrException.InvalidInput) {}
        try { validateConfig(TinyAsrConfig(modelSource = harness.source).copy(audioConfig = AudioConfig(channel = 2))); fail() } catch (e: TinyAsrException.InvalidInput) {}
        try { validateConfig(TinyAsrConfig(modelSource = harness.source).copy(audioConfig = AudioConfig(sampleRate = 0))); fail() } catch (e: TinyAsrException.InvalidInput) {}
        try { validateConfig(TinyAsrConfig(modelSource = harness.source).copy(audioConfig = AudioConfig(chunkMillis = 0))); fail() } catch (e: TinyAsrException.InvalidInput) {}
        validateConfig(TinyAsrConfig(modelSource = harness.source))
    }

    @Test fun explicitAutoSwitchUnloadAndErrors() : Unit = runBlocking {
        val engine = harness.engine(harness.config(language = Language.PERSIAN))
        engine.prepare()
        assertEquals("fa", engine.preparedLanguage!!.code)
        val auto = engine.switchLanguage(Language.AUTO)
        assertNull(auto); assertNull(engine.preparedLanguage); assertTrue(engine.isPrepared)
        val en = engine.switchLanguage(Language.ENGLISH)
        assertEquals("en", en!!.code); assertEquals("en", engine.preparedLanguage!!.code)
        assertEquals("en", engine.currentLanguage.code)
        // source returns files for en from en-ru-uk pack
        engine.unload()
        assertFalse(engine.isPrepared); assertNull(engine.preparedLanguage)
        engine.prepare()
        assertTrue(engine.isPrepared)
        try { engine.switchLanguage(Language.of("xx")); fail() } catch (e: TinyAsrException.UnsupportedLanguage) { assertEquals("xx", e.languageCode) }
        engine.close()
        try { engine.switchLanguage(Language.ENGLISH); fail() } catch (_: TinyAsrException.EngineClosed) {}
        try { engine.unload(); fail() } catch (_: TinyAsrException.EngineClosed) {}
    }

    @Test fun liveSwitchLanguageAndUnloadBusy() : Unit = runBlocking {
        val engine = harness.engine(harness.config(language = Language.PERSIAN), { ScriptedCapture(FloatArray(16000), repeatSilenceAfter = true, sleepAfterMs = 5) })
        engine.prepare()
        val live = engine.startListening()
        try { engine.unload(); fail() } catch (e: TinyAsrException.Busy) { assertTrue(e.message!!.contains("live")) }
        val switched = engine.switchLanguage(Language.ENGLISH)
        assertEquals("en", switched!!.code)
        assertEquals("en", engine.currentLanguage.code)
        try { live.switchLanguage(Language.AUTO); fail() } catch (e: TinyAsrException.InvalidInput) {}
        // direct session switch back to same language no-op and to another language
        val fa = live.switchLanguage(Language.PERSIAN)
        assertEquals("fa", fa!!.code)
        live.cancel()
        engine.close()
    }

    @Test fun invalidModelFilesMapToModelIncompatible() : Unit = runBlocking {
        val dir = newTempDir("tinyasr-badmodels")
        val bad = File(dir, "bad.tzf").apply { writeText("not a model") }
        val source = object : ModelSource {
            override suspend fun resolve(language: Language): ModelFiles =
                ModelFiles("fa", vad = bad, asr = bad, paragraph = bad)
        }
        val engine = harness.engine(TinyAsrConfig(language = Language.PERSIAN, modelSource = source, paragraphing = false))
        try { engine.prepare(); fail() } catch (e: TinyAsrException.ModelIncompatible) { assertTrue(e.message!!.isNotEmpty()) }
        engine.close()
        dir.deleteRecursively()
    }

    @Test fun autoDetectedMissingModelAndFakeExtensions() : Unit = runBlocking {
        val h = TestHarness(newTempDir("tinyasr-nomodel"))
        try {
            h.install(listOf("vad", "tinylid"))
            val engine = h.engine(h.config(language = Language.AUTO))
            try { engine.transcribe(TestAssets.sample("fa").wav); fail() } catch (e: TinyAsrException.ModelMissing) { assertEquals("fa", e.assetId) }
            engine.close()
        } finally { h.close() }
        // extensions with a fake TinyAsr / ListeningSession
        val info = harness.catalog.findLanguage("fa")!!
        var transcribeLanguage: Language? = null
        var listeningLanguage: Language? = null
        val fake = object : TinyAsr {
            override val catalog = harness.catalog
            override val config = harness.config()
            override val isPrepared = true
            override val preparedLanguage = info
            override val currentLanguage = Language.PERSIAN
            override suspend fun prepare(onProgress: (PrepareProgress) -> Unit) {}
            override suspend fun switchLanguage(language: Language, onProgress: (PrepareProgress) -> Unit): LanguageInfo = info
            override suspend fun unload() {}
            override suspend fun transcribe(uri: android.net.Uri, options: TranscribeOptions, onProgress: (TranscriptionProgress) -> Unit): TranscriptionResult = testResult("uri", info)
            override suspend fun transcribe(file: File, options: TranscribeOptions, onProgress: (TranscriptionProgress) -> Unit): TranscriptionResult {
                transcribeLanguage = options.language; return testResult("file", info)
            }
            override suspend fun transcribe(input: java.io.InputStream, options: TranscribeOptions, onProgress: (TranscriptionProgress) -> Unit): TranscriptionResult = testResult("stream", info)
            override fun startListening(options: ListeningOptions): ListeningSession { listeningLanguage = options.language; return fakeSession(flowOf(AsrEvent.Completed(testResult("live", info)))) }
            override fun close() {}
            override fun toString() = "fake"
        }
        assertEquals("file", fake.transcribe(File("/tmp/x.wav"), Language.ENGLISH).text)
        assertEquals(Language.ENGLISH, transcribeLanguage)
        val result = fake.startListening(Language.PERSIAN).awaitResult { partial -> assertTrue(partial.isEmpty()) }
        assertEquals("live", result.text)
        assertEquals(Language.PERSIAN, listeningLanguage)
        try { fakeSession(flowOf(AsrEvent.Error(TinyAsrException.NoSpeechDetected()))).awaitResult(); fail() } catch (_: TinyAsrException.NoSpeechDetected) {}
        try { fakeSession(flowOf(AsrEvent.Partial(emptyList(), emptyList(), "", "", "x"))).awaitResult(); fail() } catch (e: TinyAsrException.Inference) { assertTrue(e.message!!.contains("without a result")) }
    }

    private fun fakeSession(events: Flow<AsrEvent>): ListeningSession = object : ListeningSession {
        override val events: Flow<AsrEvent> = events
        override val language: StateFlow<LanguageInfo?> = MutableStateFlow(null).asStateFlow()
        override suspend fun stop() {}
        override suspend fun switchLanguage(language: Language, onProgress: (PrepareProgress) -> Unit): LanguageInfo? = null
        override fun cancel() {}
    }

    @Test fun liveSwitchHappyPathAndUnsupportedLanguageInPrepare() : Unit = runBlocking {
        val engine = harness.engine(harness.config(language = Language.PERSIAN), { ScriptedCapture(FloatArray(16000), repeatSilenceAfter = true, sleepAfterMs = 5) })
        engine.prepare()
        val live = engine.startListening()
        // Wait until pipeline session exists, then switch live to English.
        kotlinx.coroutines.delay(150)
        val info = live.switchLanguage(Language.ENGLISH)
        assertEquals("en", info!!.code)
        live.cancel()
        engine.close()
        val h2 = TestHarness(newTempDir("tinyasr-nosrc"))
        try {
            val eng = h2.engine(h2.config(language = Language.PERSIAN))
            try { eng.prepare(); fail() } catch (e: TinyAsrException.ModelMissing) { assertEquals("fa", e.assetId) }
            val auto = h2.engine(h2.config(language = Language.AUTO))
            try { auto.prepare(); fail() } catch (e: TinyAsrException.ModelMissing) { assertEquals("tinylid", e.assetId) }
            eng.close(); auto.close()
        } finally { h2.close() }
    }
}
