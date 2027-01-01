package com.tinyasr.android

import com.tinyasr.android.internal.EngineCoordinator
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.toList
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference

class LivePipelineTest {
    private lateinit var harness: TestHarness

    @Before fun setUp() {
        harness = TestHarness(newTempDir("tinyasr-live"))
        harness.install(listOf("fa", "en-ru-uk", "vad", "tinylid", "tinypar"))
    }

    @After fun tearDown() { harness.close() }

    private fun faucetCapture(samples: FloatArray, repeatSilence: Boolean = true, sleepMs: Long = 5, rate: Int = 16000): (AudioConfig) -> ScriptedCapture =
        { _ -> ScriptedCapture(samples, sampleRate = rate, repeatSilenceAfter = repeatSilence, sleepAfterMs = sleepMs) }

    @Test fun explicitLiveFeedCompletesWithRealInference() = runBlocking {
        val samples = readWavFloat(TestAssets.sample("fa").wav)
        val engine = harness.engine(harness.config(language = Language.PERSIAN), faucetCapture(samples, repeatSilence = false))
        val session = engine.startListening()
        assertEquals("fa", session.language.value!!.code)
        val events = withTimeout(60_000) { session.events.toList() }
        val completed = events.filterIsInstance<AsrEvent.Completed>()
        assertEquals(1, completed.size)
        val res = completed[0].result
        assertTrue(res.text, res.text.contains("سند"))
        assertEquals("fa", res.language.code)
        assertNull(res.detectedLanguageConfidence)
        assertTrue(events.any { it is AsrEvent.Partial })
        assertTrue(events.any { it is AsrEvent.Commit })
        assertTrue(events.none { it is AsrEvent.Error })
        assertTrue(res.words.isNotEmpty())
        assertTrue(res.segments.isNotEmpty())
        assertEquals(res.text, com.tinyasr.android.internal.TextAssembler.textOf(res.words))
        assertTrue(res.durationSeconds > 9f)
        session.stop() // after completion: no-op join
        engine.close()
        engine.close()
    }

    @Test fun stopFlushesAndEmitsCompletedAndClearsBusy() = runBlocking {
        val samples = readWavFloat(TestAssets.sample("fa").wav)
        val engine = harness.engine(harness.config(language = Language.PERSIAN), faucetCapture(samples, repeatSilence = true, sleepMs = 5))
        val session = engine.startListening()
        try { engine.startListening(); fail() } catch (e: TinyAsrException.Busy) { assertEquals("BUSY", e.code) }
        val events = CopyOnWriteArrayList<AsrEvent>()
        val collector = launch(Dispatchers.Default) { session.events.collect { events.add(it) } }
        val deadline = System.currentTimeMillis() + 30_000
        fun hasTarget() = events.any { ev -> (ev is AsrEvent.Partial && ev.text.contains("سند")) || (ev is AsrEvent.Commit && ev.text.contains("سند")) }
        while (!hasTarget() && System.currentTimeMillis() < deadline) delay(10)
        assertTrue("no target text before stop", hasTarget())
        session.stop()
        withTimeout(30_000) { collector.join() }
        val completed = events.filterIsInstance<AsrEvent.Completed>()
        assertEquals(1, completed.size)
        assertTrue(completed[0].result.text.contains("سند"))
        assertTrue(events.none { it is AsrEvent.Error })
        session.stop() // idempotent
        session.cancel() // after stop safe
        // engine is no longer busy: a new live session can start
        val again = engine.startListening(ListeningOptions(language = Language.PERSIAN))
        val secondEvents = CopyOnWriteArrayList<AsrEvent>()
        val c2 = launch(Dispatchers.Default) { again.events.collect { secondEvents.add(it) } }
        again.cancel()
        withTimeout(10_000) { c2.join() }
        engine.close()
    }

    @Test fun autoLiveDetectsLanguageAndTranscribes() = runBlocking {
        val samples = readWavFloat(TestAssets.sample("fa").wav)
        val engine = harness.engine(harness.config(language = Language.AUTO), faucetCapture(samples, repeatSilence = false))
        val session = engine.startListening()
        assertNull(session.language.value)
        val events = withTimeout(60_000) { session.events.toList() }
        val detected = events.filterIsInstance<AsrEvent.LanguageDetected>()
        assertEquals(1, detected.size)
        assertEquals("fa", detected[0].language.code)
        assertTrue(detected[0].confidence > 0.5f)
        val preparing = events.filterIsInstance<AsrEvent.ModelPreparing>()
        assertTrue(preparing.all { it.language.code == "fa" })
        assertTrue(preparing.any { it.progress is PrepareProgress.Ready })
        assertEquals("fa", session.language.value!!.code)
        val completed = events.filterIsInstance<AsrEvent.Completed>().single()
        assertEquals("fa", completed.result.language.code)
        assertEquals(detected[0].confidence, completed.result.detectedLanguageConfidence!!, 0f)
        assertTrue(completed.result.text.contains("سند"))
        assertTrue(events.any { it is AsrEvent.Partial })
        // detected event precedes speech events
        val firstDetect = events.indexOfFirst { it is AsrEvent.LanguageDetected }
        val firstSpeech = events.indexOfFirst { it is AsrEvent.Partial || it is AsrEvent.Commit }
        assertTrue(firstDetect in 0 until firstSpeech)
        engine.close()
    }


    @Test fun awaitResultHelperCollectsPartialsAndThrowsTypedErrors() = runBlocking {
        val samples = readWavFloat(TestAssets.sample("fa").wav)
        val engine = harness.engine(harness.config(language = Language.PERSIAN), faucetCapture(samples, repeatSilence = false))
        val session = engine.startListening(Language.PERSIAN)
        val partials = CopyOnWriteArrayList<String>()
        val result = withTimeout(60_000) { session.awaitResult { partials.add(it) } }
        assertTrue(result.text.contains("سند"))
        assertTrue(partials.isNotEmpty())
        engine.close()
        val silent = harness.engine(harness.config(language = Language.AUTO), faucetCapture(FloatArray(16000), repeatSilence = false))
        val s2 = silent.startListening()
        try { withTimeout(30_000) { s2.awaitResult() }; fail() } catch (e: TinyAsrException.NoSpeechDetected) {}
        silent.close()
    }

    @Test fun autoLiveNoSpeechEmitsNoSpeechError() = runBlocking {
        val silence = FloatArray(16000 * 2)
        val engine = harness.engine(harness.config(language = Language.AUTO), faucetCapture(silence, repeatSilence = false))
        val session = engine.startListening()
        val events = withTimeout(30_000) { session.events.toList() }
        val err = events.filterIsInstance<AsrEvent.Error>().single()
        assertTrue(err.error is TinyAsrException.NoSpeechDetected)
        assertTrue(events.none { it is AsrEvent.Completed })
        assertNull(session.language.value)
        engine.close()
    }

    @Test fun autoLiveUnsupportedDetectedLanguageIsExplicit() = runBlocking {
        val sample = TestAssets.sample("ca")
        val samples = readWavFloat(sample.wav)
        val engine = harness.engine(harness.config(language = Language.AUTO), faucetCapture(samples, repeatSilence = false))
        val session = engine.startListening()
        val events = withTimeout(60_000) { session.events.toList() }
        val err = events.filterIsInstance<AsrEvent.Error>().single()
        assertTrue("got ${err.error}", err.error is TinyAsrException.UnsupportedDetectedLanguage)
        assertEquals("ca", (err.error as TinyAsrException.UnsupportedDetectedLanguage).detectedCode)
        assertTrue(events.none { it is AsrEvent.Completed })
        engine.close()
    }

    @Test fun permissionBusyAndOptionErrors() = runBlocking {
        val samples = FloatArray(0)
        // permission denied
        val denied = EngineCoordinator(
            harness.config(language = Language.PERSIAN), harness.catalog,
            com.tinyasr.android.internal.EngineDeps(
                decoder = TestAudioDecoder(), captureFactory = faucetCapture(samples), hasRecordPermission = { false },
                supportedAbis = listOf("x86_64"), native = harness.native, ioDispatcher = kotlinx.coroutines.Dispatchers.IO,
            ),
        )
        try { denied.startListening(); fail() } catch (e: TinyAsrException.PermissionRequired) { assertEquals("PERMISSION_REQUIRED", e.code); assertEquals("android.permission.RECORD_AUDIO", e.permission) }
        denied.close()
        // no capture factory
        val noCap = harness.engine(harness.config(language = Language.PERSIAN), null)
        try { noCap.startListening(); fail() } catch (e: TinyAsrException.AudioDecode) { assertTrue(e.message!!.contains("not available")) }
        // invalid audio options
        noCap.close()
        val engine = harness.engine(harness.config(language = Language.PERSIAN), faucetCapture(samples))
        try { engine.startListening(ListeningOptions(audioConfig = AudioConfig(channel = 2))); fail() } catch (e: TinyAsrException.InvalidInput) {}
        try { engine.startListening(ListeningOptions(audioConfig = AudioConfig(sampleRate = 0))); fail() } catch (e: TinyAsrException.InvalidInput) {}
        try { engine.startListening(ListeningOptions(audioConfig = AudioConfig(chunkMillis = 0))); fail() } catch (e: TinyAsrException.InvalidInput) {}
        try { engine.startListening(ListeningOptions(language = Language.of("xx"))); fail() } catch (e: TinyAsrException.UnsupportedLanguage) { assertEquals("xx", e.languageCode) }
        // transcribe while live active -> Busy
        val live = engine.startListening(ListeningOptions(language = Language.PERSIAN, audioConfig = AudioConfig(chunkMillis = 20)))
        try { engine.transcribe(TestAssets.sample("fa").wav); fail() } catch (e: TinyAsrException.Busy) { assertTrue(e.message!!.contains("live")) }
        // close engine while live active cancels it; cleanup happens off the caller thread
        engine.close()
        withTimeout(10_000) { live.events.toList() } // flow completes
        try { engine.startListening(); fail() } catch (e: TinyAsrException.EngineClosed) {}
        try { engine.prepare(); fail() } catch (e: TinyAsrException.EngineClosed) {}
    }

    @Test fun captureFactoryErrorAndBadRateEmitErrorEvent() = runBlocking {
        val engine = harness.engine(harness.config(language = Language.PERSIAN), { throw IllegalStateException("boom") })
        val s = engine.startListening()
        val events = withTimeout(10_000) { s.events.toList() }
        val err = events.filterIsInstance<AsrEvent.Error>().single()
        assertTrue(err.error is TinyAsrException.AudioDecode)
        assertTrue(err.error.message!!.contains("boom"))
        engine.close()
        val badRate = harness.engine(harness.config(language = Language.PERSIAN), { ScriptedCapture(FloatArray(0), sampleRate = 0) })
        val s2 = badRate.startListening()
        val ev2 = withTimeout(10_000) { s2.events.toList() }
        assertTrue(ev2.filterIsInstance<AsrEvent.Error>().single().error is TinyAsrException.AudioDecode)
        badRate.close()
    }

    @Test fun liveResamplesNon16kCapture() = runBlocking {
        // Produce 8 kHz audio by reading every other sample of the 16 kHz clip; capture at 8 kHz,
        // pipeline upsamples via native resampler and still recognizes.
        val src = readWavFloat(TestAssets.sample("en").wav)
        val samples8k = FloatArray(src.size / 2) { src[it * 2] }
        val engine = harness.engine(harness.config(language = Language.ENGLISH), { _ -> ScriptedCapture(samples8k, sampleRate = 8000, repeatSilenceAfter = false) })
        val session = engine.startListening()
        val events = withTimeout(60_000) { session.events.toList() }
        val res = events.filterIsInstance<AsrEvent.Completed>().single().result
        val t = res.text.lowercase()
        assertTrue(t, t.contains("communication") || t.contains("channels") || t.contains("styles"))
        engine.close()
    }
    @Test fun autoLiveDetectsLanguageAfterLeadingSilence() = runBlocking {
        val speech = readWavFloat(TestAssets.sample("fa").wav)
        val leadingSilence = FloatArray(16_000 * 8)
        val samples = leadingSilence + speech
        val engine = harness.engine(harness.config(language = Language.AUTO), faucetCapture(samples, repeatSilence = false))
        val session = engine.startListening()
        val events = withTimeout(120_000) { session.events.toList() }
        val detected = events.filterIsInstance<AsrEvent.LanguageDetected>()
        assertEquals(1, detected.size)
        assertEquals("fa", detected[0].language.code)
        val completed = events.filterIsInstance<AsrEvent.Completed>().single()
        assertTrue(completed.result.text, completed.result.text.contains("سند"))
        engine.close()
    }

    @Test fun listeningParagraphingOverrideFalseSkipsTinypar() = runBlocking {
        val h = TestHarness(newTempDir("tinyasr-live-nopara"))
        try {
            h.install(listOf("fa", "vad")) // no tinypar available
            val samples = readWavFloat(TestAssets.sample("fa").wav)
            val engine = h.engine(h.config(language = Language.PERSIAN, paragraphing = true), faucetCapture(samples, repeatSilence = false))
            val session = engine.startListening(ListeningOptions(paragraphing = false))
            val result = withTimeout(60_000) { session.awaitResult() }
            assertTrue(result.text.contains("سند"))
            engine.close()
        } finally { h.close() }
    }


    @Test fun cancelAwaitTeardownThenUnloadAndRestartWorks() = runBlocking {
        val samples = readWavFloat(TestAssets.sample("fa").wav)
        val engine = harness.engine(harness.config(language = Language.PERSIAN), faucetCapture(samples, repeatSilence = true))
        val session = engine.startListening()
        delay(150)
        session.cancel()
        // Native session teardown is awaited before unloading/switching models or starting again.
        engine.awaitLiveSessionClosed()
        engine.unload()
        assertFalse(engine.isPrepared)
        val again = engine.startListening(ListeningOptions(language = Language.PERSIAN))
        delay(100)
        again.cancel()
        engine.awaitLiveSessionClosed()
        engine.close()
    }

    @Test fun closeDuringActiveLiveSessionCancelsAndWaitsForNativeTeardown() = runBlocking {
        val samples = readWavFloat(TestAssets.sample("fa").wav)
        val engine = harness.engine(harness.config(language = Language.PERSIAN), faucetCapture(samples, repeatSilence = true))
        val session = engine.startListening()
        delay(100)
        engine.close()
        engine.awaitLiveSessionClosed()
        assertFalse(engine.isPrepared)
        assertNull(engine.preparedLanguage)
        // Operations after close fail cleanly with EngineClosed.
        try { engine.prepare(); fail("expected EngineClosed") } catch (e: TinyAsrException.EngineClosed) {}
        try { engine.unload(); fail("expected EngineClosed") } catch (e: TinyAsrException.EngineClosed) {}
        try { engine.startListening(); fail("expected EngineClosed") } catch (e: TinyAsrException.EngineClosed) {}
        engine.close() // idempotent
        session.cancel() // idempotent after engine close
    }
}
