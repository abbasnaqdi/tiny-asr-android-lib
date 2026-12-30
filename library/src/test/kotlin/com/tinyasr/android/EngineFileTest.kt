package com.tinyasr.android

import com.tinyasr.android.internal.EngineCoordinator
import com.tinyasr.android.internal.TextAssembler
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration.Companion.seconds

class EngineFileTest {
    private lateinit var harness: TestHarness

    @Before fun setUp() {
        harness = TestHarness(newTempDir("tinyasr-engine"))
        harness.install(listOf("fa", "en-ru-uk", "vad", "tinylid", "tinypar"))
    }

    @After fun tearDown() { harness.close() }

    private fun wavSilence(frames: Int = 0): ByteArray {
        val data = ByteArray(frames * 2)
        val out = ByteBuffer.allocate(44 + data.size).order(ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray()).putInt(36 + data.size).put("WAVE".toByteArray())
        out.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(16000).putInt(32000).putShort(2).putShort(16)
        out.put("data".toByteArray()).putInt(data.size).put(data)
        return out.array()
    }

    @Test fun explicitPersianPrepareAndTranscribe() = runTest(timeout = 120.seconds) {
        val engine = harness.engine(TinyAsrConfig(language = Language.PERSIAN, threads = Threading.Fixed(2)))
        assertFalse(engine.isPrepared); assertNull(engine.preparedLanguage)
        val prep = ArrayList<PrepareProgress>()
        engine.prepare { prep.add(it) }
        assertTrue(engine.isPrepared)
        assertEquals("fa", engine.preparedLanguage!!.code)
        assertTrue(prep.first() is PrepareProgress.Loading)
        assertTrue(prep.last() is PrepareProgress.Ready)
        assertEquals("fa", (prep.last() as PrepareProgress.Ready).language!!.code)
        engine.prepare() // idempotent
        val sample = TestAssets.sample("fa")
        val progress = ArrayList<TranscriptionProgress>()
        val result = engine.transcribe(sample.wav) { progress.add(it) }
        assertTrue(result.text, result.text.contains("این"))
        assertTrue(result.text, result.text.contains("سند"))
        assertTrue(result.text, result.text.contains("فلسطین"))
        assertEquals("fa", result.language.code)
        assertNull(result.detectedLanguageConfidence)
        assertTrue(result.words.size >= 10)
        assertTrue(result.segments.isNotEmpty())
        assertTrue(result.durationSeconds > 9f)
        assertTrue(result.words.all { it.startSeconds >= 0f && it.endSeconds >= it.startSeconds - 0.05f })
        assertEquals(result.text, TextAssembler.textOf(result.words))
        assertEquals(result.words.map { it.text }, result.segments.flatMap { it.words }.map { it.text })
        assertTrue(progress.isNotEmpty())
        assertEquals(1f, progress.last().fraction, 0f)
        assertTrue(progress.last().positionSeconds > 9f)
        var last = -1f
        for (p in progress) { assertTrue("non-monotonic ${p.fraction} after $last", p.fraction >= last - 1e-6f); last = p.fraction }
        // stream input path
        val viaStream = engine.transcribe(ByteArrayInputStream(sample.wav.readBytes()))
        assertEquals(result.text, viaStream.text)
        engine.close()
        assertFalse(engine.isPrepared)
        assertNull(engine.preparedLanguage)
        engine.close() // idempotent
    }

    @Test fun languageSwitchViaOptionsAndBack() = runTest(timeout = 120.seconds) {
        val engine = harness.engine(TinyAsrConfig(language = Language.PERSIAN, paragraphing = false))
        engine.prepare()
        assertEquals("fa", engine.loadedPack!!.resolved.pack.id)
        val en = TestAssets.sample("en")
        val enRes = engine.transcribe(en.wav, TranscribeOptions(language = Language.ENGLISH))
        assertEquals("en", enRes.language.code)
        assertEquals("en-ru-uk", engine.loadedPack!!.resolved.pack.id)
        assertFalse(engine.loadedPack!!.paragraphing)
        val t = enRes.text.lowercase()
        assertTrue(t, t.contains("communication") || t.contains("styles") || t.contains("channels"))
        assertEquals("en", engine.preparedLanguage!!.code)
        val fa = TestAssets.sample("fa")
        val faRes = engine.transcribe(fa.wav)
        assertEquals("fa", faRes.language.code)
        assertTrue(faRes.text.contains("سند"))
        assertEquals("fa", engine.loadedPack!!.resolved.pack.id)
        engine.close()
    }

    @Test fun autoLidPrepareAndTranscribe() = runTest(timeout = 120.seconds) {
        val engine = harness.engine(TinyAsrConfig(language = Language.AUTO))
        val prep = ArrayList<PrepareProgress>()
        engine.prepare { prep.add(it) }
        assertTrue(engine.isPrepared)
        assertNull(engine.preparedLanguage)
        assertTrue(prep.first() is PrepareProgress.Loading)
        assertNull((prep.first() as PrepareProgress.Loading).language)
        assertTrue(prep.last() is PrepareProgress.Ready)
        assertNull((prep.last() as PrepareProgress.Ready).language)
        val fa = engine.transcribe(TestAssets.sample("fa").wav)
        assertEquals("fa", fa.language.code)
        assertNotNull(fa.detectedLanguageConfidence)
        assertTrue(fa.detectedLanguageConfidence!! > 0.5f)
        assertTrue(fa.text.contains("سند"))
        assertEquals("fa", engine.preparedLanguage!!.code)
        val en = engine.transcribe(TestAssets.sample("en").wav)
        assertEquals("en", en.language.code)
        assertTrue(en.detectedLanguageConfidence!! > 0.5f)
        assertTrue(en.text.lowercase().contains("communication") || en.text.lowercase().contains("channels"))
        engine.close()
    }

    @Test fun paragraphingDisabledDoesNotRequireTinypar() = runTest(timeout = 120.seconds) {
        val h = TestHarness(newTempDir("tinyasr-notinypar"))
        try {
            h.install(listOf("fa", "vad")) // no tinypar, no tinylid
            val engine = h.engine(TinyAsrConfig(language = Language.PERSIAN, paragraphing = false))
            engine.prepare()
            assertTrue(engine.isPrepared)
            val res = engine.transcribe(TestAssets.sample("fa").wav)
            assertTrue(res.text.contains("سند"))
            engine.close()
        } finally { h.close() }
    }

    @Test fun errorsAndLifecycle() = runTest(timeout = 60.seconds) {
        val engine = harness.engine(TinyAsrConfig(language = Language.of("xx")))
        try { engine.prepare(); fail() } catch (e: TinyAsrException.UnsupportedLanguage) { assertEquals("xx", e.languageCode); assertEquals("UNSUPPORTED_LANGUAGE", e.code) }
        assertFalse(engine.isPrepared)
        val ok = harness.engine(TinyAsrConfig(language = Language.PERSIAN, threads = Threading.Fixed(1)))
        try { ok.transcribe(TestAssets.sample("fa").wav, TranscribeOptions(language = Language.of("xx"))); fail() }
        catch (e: TinyAsrException.UnsupportedLanguage) { assertEquals("xx", e.languageCode) }
        try { ok.transcribe(File("/nonexistent/audio.wav")); fail() } catch (e: TinyAsrException.InvalidInput) { assertTrue(e.message!!.contains("not found")) }
        try { ok.transcribe(ByteArrayInputStream(wavSilence(0))); fail() } catch (e: TinyAsrException.InvalidInput) { assertTrue(e.message, e.message!!.contains("no samples")) }
        // silent audio (explicit language) yields empty text, no crash
        val silent = ok.transcribe(ByteArrayInputStream(wavSilence(16000)))
        assertEquals("", silent.text)
        assertEquals("fa", silent.language.code)
        assertTrue(silent.durationSeconds > 0.9f)
        // invalid config validation helpers
        try { validateConfig(TinyAsrConfig(beamWidth = -1)); fail() } catch (e: TinyAsrException.InvalidInput) {}
        try { validateConfig(TinyAsrConfig(threads = Threading.Fixed(0))); fail() } catch (e: TinyAsrException.InvalidInput) {}
        try { validateConfig(TinyAsrConfig(audioConfig = AudioConfig(channel = 2))); fail() } catch (e: TinyAsrException.InvalidInput) {}
        try { validateConfig(TinyAsrConfig(audioConfig = AudioConfig(sampleRate = 0))); fail() } catch (e: TinyAsrException.InvalidInput) {}
        try { validateConfig(TinyAsrConfig(audioConfig = AudioConfig(chunkMillis = 0))); fail() } catch (e: TinyAsrException.InvalidInput) {}
        validateConfig(TinyAsrConfig())
        ok.close()
        try { ok.prepare(); fail() } catch (e: TinyAsrException.EngineClosed) { assertEquals("ENGINE_CLOSED", e.code) }
        try { ok.transcribe(TestAssets.sample("fa").wav); fail() } catch (e: TinyAsrException.EngineClosed) {}
        try { ok.startListening(); fail() } catch (e: TinyAsrException.EngineClosed) {}
        try { ok.close() } catch (e: Throwable) { fail("close not idempotent") }
    }

    @Test fun missingModelOffline() = runTest(timeout = 60.seconds) {
        val h = TestHarness(newTempDir("tinyasr-missing"))
        try {
            val engine = h.engine(TinyAsrConfig(language = Language.PERSIAN, networkAllowed = false))
            try { engine.prepare(); fail() } catch (e: TinyAsrException.ModelMissing) { assertEquals("fa", e.assetId) }
            val auto = h.engine(TinyAsrConfig(language = Language.AUTO, networkAllowed = false))
            try { auto.prepare(); fail() } catch (e: TinyAsrException.ModelMissing) { assertEquals("tinylid", e.assetId) }
            engine.close(); auto.close()
        } finally { h.close() }
    }


    @Test fun corruptInstalledAssetIsDetectedAndReportedOffline() = runTest(timeout = 120.seconds) {
        val h = TestHarness(newTempDir("tinyasr-corrupt"))
        try {
            h.install(listOf("fa", "vad"))
            val faFile = File(h.dir, "fa.tzf")
            val original = faFile.readBytes()
            // same size corruption keeps the shallow receipt valid; deep verification must catch it
            java.io.RandomAccessFile(faFile, "rw").use { raf ->
                raf.seek(original.size / 2L)
                raf.write(original[original.size / 2].toInt() xor 0xff)
            }
            val engine = h.engine(TinyAsrConfig(language = Language.PERSIAN, paragraphing = false, networkAllowed = false))
            try { engine.prepare(); fail() } catch (e: TinyAsrException.CorruptAsset) {
                assertEquals("fa", e.assetId); assertTrue(e.message!!.contains("corrupt"))
            }
            assertFalse(faFile.exists())
            engine.close()
        } finally { h.close() }
    }

    @Test fun prepareAndStartAreMutuallyExclusiveWithLiveSession() = runTest(timeout = 60.seconds) {
        val samples = FloatArray(16000 * 4)
        val engine = harness.engine(TinyAsrConfig(language = Language.PERSIAN), { _ -> ScriptedCapture(samples, repeatSilenceAfter = true, sleepAfterMs = 5) })
        engine.prepare()
        val live = engine.startListening()
        try { engine.prepare(); fail() } catch (e: TinyAsrException.Busy) { assertTrue(e.message!!.contains("live")) }
        try { engine.startListening(); fail() } catch (e: TinyAsrException.Busy) {}
        live.cancel()
        engine.close()
    }

    @Test fun cancellationMidTranscriptionKeepsEngineUsable() = runTest(timeout = 120.seconds) {
        val sample = TestAssets.sample("fa")
        val bytes = sample.wav.readBytes()
        // 5 copies of the clip (~50 s) in one WAV
        val pcm = bytes.copyOfRange(44, bytes.size)
        val longWav = File(harness.dir, "long.wav")
        val out = ByteBuffer.allocate(44 + pcm.size * 5).order(ByteOrder.LITTLE_ENDIAN)
        out.put(bytes, 0, 44).put(ByteArray(0))
        // fix RIFF/data sizes
        val buf = out.array()
        val total = pcm.size * 5
        ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN).putInt(4, 36 + total).putInt(40, total)
        for (i in 0 until 5) System.arraycopy(pcm, 0, buf, 44 + i * pcm.size, pcm.size)
        longWav.writeBytes(buf)
        val engine = harness.engine(TinyAsrConfig(language = Language.PERSIAN))
        engine.prepare()
        val seen = AtomicReference(0f)
        val job = launch(Dispatchers.Default) {
            engine.transcribe(longWav) { seen.set(it.fraction) }
        }
        while (seen.get() < 0.03f && job.isActive) {
            withContext(Dispatchers.Default) { delay(5) }
        }
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        assertFalse(engine.isPrepared.not()) // still open
        val res = engine.transcribe(sample.wav)
        assertTrue(res.text.contains("سند"))
        engine.close()
    }
}
