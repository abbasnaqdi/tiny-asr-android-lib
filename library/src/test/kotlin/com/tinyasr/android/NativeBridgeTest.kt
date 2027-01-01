package com.tinyasr.android

import com.tinyasr.android.internal.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class NativeBridgeTest {
    private val n: NativeBridge = JniNativeBridge
    private val modelsDir get() = TestAssets.modelsDir

    @Before fun setUp() { NativeLibraries.ensureLoaded() }

    @Test fun versionAffinityAndInvalidHandles() {
        assertEquals(10, n.version())
        assertTrue(n.pinCurrentThreadToBigCores() >= 0)
        assertEquals(0, n.modelsChunkMs(0))
        try { n.modelsLanguages(0); fail() } catch (e: NativeFailure) { assertTrue(e.detail.isNotEmpty()) }
        try { n.lidLanguages(0); fail() } catch (e: NativeFailure) { assertTrue(e.detail.isNotEmpty()) }
        try { n.lidPredict(0, FloatArray(0), 0, 0); fail() } catch (e: NativeFailure) {}
        try { n.sessionPush(0, FloatArray(0), 0, 0); fail() } catch (e: NativeFailure) { assertTrue(e.detail.contains("closed session")) }
        try { n.sessionFinish(0); fail() } catch (e: NativeFailure) {}
        try { n.sessionLang(0); fail() } catch (e: NativeFailure) {}
        try { n.fileNext(0); fail() } catch (e: NativeFailure) { assertTrue(e.detail.contains("closed file")) }
        try { n.filePush(0, FloatArray(4), 0, 1); fail() } catch (e: NativeFailure) { assertTrue(e.detail, e.detail.contains("closed file")) }
        try { n.fileFinish(0); fail() } catch (e: NativeFailure) { assertTrue(e.detail, e.detail.contains("closed file")) }
        try { n.fileLang(0); fail() } catch (e: NativeFailure) {}
        try { n.filePosition(0); fail() } catch (e: NativeFailure) {}
        try { n.fileDuration(0); fail() } catch (e: NativeFailure) {}
        n.freeModels(0); n.sessionFree(0); n.fileFree(0); n.lidFree(0); n.resamplerFree(0)
        try { n.loadModels("/nonexistent/a.tzf", "/nonexistent/vad.onnx", null, 1); fail() } catch (e: NativeFailure) { assertTrue(e.detail.contains("cannot read") || e.detail.contains("asr file")) }
        try { n.lidLoad("/nonexistent/lid", "/nonexistent/vad", 1); fail() } catch (e: NativeFailure) { assertTrue(e.detail.isNotEmpty()) }
        try { n.resamplerNew(100); fail() } catch (e: NativeFailure) { assertTrue(e.detail.contains("unsupported sample rate")) }
        try { n.resamplerNew(-5); fail() } catch (e: NativeFailure) {}
        try { n.resamplerProcess(0, FloatArray(0), 0, 0, false); fail() } catch (e: NativeFailure) {}
    }

    @Test fun realModelSessionAndFileHandles() {
        val fa = TestAssets.requireModel("fa.tzf").path
        val vad = TestAssets.requireModel("silero_vad.onnx").path
        val para = TestAssets.requireModel("tinypar.tpar").path
        val models = n.loadModels(fa, vad, para, 2)
        try {
            assertEquals(listOf("fa"), n.modelsLanguages(models))
            assertEquals(320, n.modelsChunkMs(models))
            try { n.sessionNew(models, "xx", 0, false, ContextHints()); fail() } catch (e: NativeFailure) { assertTrue(e.detail, e.detail.contains("does not have the language")) }
            try { n.fileNew(models, "", 0, ContextHints()); fail() } catch (e: NativeFailure) { assertTrue(e.detail.contains("no language")) }
            try { n.fileNew(models, "fa,en", 0, ContextHints()); fail() } catch (e: NativeFailure) { assertTrue(e.detail.contains("several languages")) }

            val s = n.sessionNew(models, "fa", 0, false, ContextHints(title = "test", description = "d", caption = "c", phrases = listOf("سلام"), boost = 1.0f))
            assertEquals("fa", n.sessionLang(s))
            try { n.sessionPush(s, FloatArray(4), -1, 2); fail() } catch (e: NativeFailure) { assertTrue(e.detail, e.detail.contains("invalid audio slice")) }
            try { n.sessionPush(s, FloatArray(4), 4, 1); fail() } catch (e: NativeFailure) { assertTrue(e.detail, e.detail.contains("invalid audio slice")) }
            assertEquals("[]", n.sessionPush(s, FloatArray(0), 0, 0))
            val fin = n.sessionFinish(s)
            assertTrue(fin.startsWith("["))
            assertEquals("[]", n.sessionFinish(s))
            n.sessionFree(s)

            val f = n.fileNew(models, "fa", 1, ContextHints(phrases = listOf("تست"), boost = 1.5f))
            assertEquals("fa", n.fileLang(f))
            try { n.filePush(f, FloatArray(4), -1, 2); fail() } catch (e: NativeFailure) { assertTrue(e.detail, e.detail.contains("invalid audio slice")) }
            try { n.filePush(f, FloatArray(4), 4, 1); fail() } catch (e: NativeFailure) { assertTrue(e.detail, e.detail.contains("invalid audio slice")) }
            n.filePush(f, FloatArray(1600) { 0.001f }, 0, 1600)
            n.fileFinish(f)
            var pieces = 0
            while (true) { val x = n.fileNext(f) ?: break; assertTrue(x.startsWith("[")); pieces++ }
            assertTrue(pieces >= 0)
            assertTrue(n.filePosition(f).isFinite())
            assertTrue(n.fileDuration(f).isFinite())
            n.fileFree(f)
            // Real speech produces at least one decoded word piece.
            val sample = TestAssets.sample("fa")
            val audio = readWavFloat(sample.wav)
            val f2 = n.fileNew(models, "fa", 0, ContextHints())
            var off = 0
            while (off < audio.size) {
                val count = minOf(320, audio.size - off)
                n.filePush(f2, audio, off, count)
                off += count
            }
            n.fileFinish(f2)
            var realPieces = 0
            var joined = StringBuilder()
            while (true) { val x = n.fileNext(f2) ?: break; assertTrue(x.startsWith("[")); realPieces++; joined.append(x) }
            assertTrue("expected decoded speech pieces", realPieces >= 1)
            assertTrue(joined.isNotEmpty())
            n.fileFree(f2)
            // second free is a no-op
            n.fileFree(0)
        } finally {
            n.freeModels(models)
        }
    }

    @Test fun realLidAndResampler() {
        val lidPath = TestAssets.requireModel("tinylid.bin").path
        val vadPath = TestAssets.requireModel("silero_vad.onnx").path
        val lid = n.lidLoad(lidPath, vadPath, 1)
        try {
            val langs = n.lidLanguages(lid)
            assertEquals(79, langs.size)
            assertTrue(langs.contains("fa")); assertTrue(langs.contains("other"))
            assertNull(n.lidDetect(lid, FloatArray(0), 0, 0))
            assertNull(n.lidDetect(lid, FloatArray(1600), 0, 1600)) // silence -> no speech
            assertEquals(0.0, n.lidSpeechSeconds(lid, FloatArray(1600), 0, 1600), 1e-9)
            val probs = n.lidPredict(lid, FloatArray(1600), 0, 1600)
            assertEquals(79, probs.size)
            assertTrue(probs.all { it >= 0f && it <= 1f })
            try { n.lidDetect(lid, FloatArray(4), 4, 1); fail() } catch (e: NativeFailure) {}
            try { n.lidSpeechSeconds(lid, FloatArray(4), -1, 1); fail() } catch (e: NativeFailure) {}
            try { n.lidPredict(lid, FloatArray(4), -1, 1); fail() } catch (e: NativeFailure) {}
        } finally {
            n.lidFree(lid)
        }
        val rs = n.resamplerNew(16000)
        try {
            val x = floatArrayOf(0.1f, 0.2f, -0.3f)
            assertArrayEquals(x, n.resamplerProcess(rs, x, 0, 3, false), 0f)
            assertEquals(0, n.resamplerProcess(rs, x, 0, 3, true).size)
            try { n.resamplerProcess(rs, x, 0, 10, false); fail() } catch (e: NativeFailure) {}
        } finally {
            n.resamplerFree(rs)
        }
    }
}
