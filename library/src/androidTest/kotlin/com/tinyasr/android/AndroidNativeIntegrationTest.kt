package com.tinyasr.android

import android.Manifest
import android.content.Context
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class AndroidNativeIntegrationTest {
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val assetsRoot = File("/data/local/tmp/tinyasr")
    private val models get() = File(assetsRoot, "models")
    private val catalog = loadTinyAsrCatalog()

    private fun modelFile(name: String) = File(models, name)

    private fun source(): ModelSource = object : ModelSource {
        override suspend fun resolve(language: Language): ModelFiles? {
            val vad = modelFile("silero_vad.onnx").takeIf { it.isFile } ?: return null
            if (language == Language.AUTO) {
                val lid = modelFile("tinylid.bin").takeIf { it.isFile } ?: return null
                return ModelFiles("tinylid", vad = vad, detector = lid)
            }
            val info = catalog.findLanguage(language.code) ?: return null
            val pack = catalog.packsById[info.packId] ?: return null
            val asr = modelFile(pack.file).takeIf { it.isFile } ?: return null
            val para = modelFile("tinypar.tpar").takeIf { it.isFile }
            return ModelFiles(pack.id, vad = vad, asr = asr, paragraph = para)
        }
    }

    private fun engine(language: Language, source: ModelSource = source()): TinyAsr =
        TinyAsr.create(context, TinyAsrConfig(language = language, modelSource = source, threads = Threading.Fixed(2)))

    @Test fun nativeLibraryLoadsAndReportsExports() {
        assertEquals(10, com.tinyasr.android.internal.JniNativeBridge.version())
        assertTrue(com.tinyasr.android.internal.JniNativeBridge.pinCurrentThreadToBigCores() >= 0)
    }

    @Test fun explicitPersianAndAutoEnglishFileTranscription() = runBlocking {
        assertTrue("missing device assets", modelFile("fa.tzf").isFile)
        val asr = engine(Language.PERSIAN)
        try {
            asr.prepare()
            assertTrue(asr.isPrepared)
            assertEquals("fa", asr.preparedLanguage!!.code)
            assertEquals(38, asr.catalog.packs.size)
            val res = asr.transcribe(File(assetsRoot, "samples/fa/fa_0.wav"))
            assertTrue(res.text, res.text.contains("سند"))
            assertTrue(res.text, res.text.contains("فلسطین"))
            assertEquals("fa", res.language.code)
            assertTrue(res.words.isNotEmpty())
        } finally { asr.close() }
        val auto = engine(Language.AUTO)
        try {
            auto.prepare()
            assertNull(auto.preparedLanguage)
            val res = auto.transcribe(Uri.fromFile(File(assetsRoot, "samples/en/en_0.wav")))
            assertEquals("en", res.language.code)
            assertNotNull(res.detectedLanguageConfidence)
            assertTrue(res.detectedLanguageConfidence!! > 0.5f)
            val t = res.text.lowercase()
            assertTrue(t, t.contains("communication") || t.contains("channels") || t.contains("styles"))
        } finally { auto.close() }
    }

    @Test fun recognitionOptionsAndCodecFileTranscription() = runBlocking {
        assertTrue("missing codec fixture", File(assetsRoot, "samples/en/en_0.m4a").isFile)
        val asr = engine(Language.ENGLISH)
        try {
            asr.prepare()
            val res = asr.transcribe(File(assetsRoot, "samples/en/en_0.wav"), TranscribeOptions(beamWidth = 1, paragraphing = false))
            val t = res.text.lowercase()
            assertTrue(t, t.contains("communication") || t.contains("channels") || t.contains("styles"))
            val m4a = asr.transcribe(File(assetsRoot, "samples/en/en_0.m4a"))
            val mt = m4a.text.lowercase()
            assertTrue(mt, mt.contains("communication") || mt.contains("channels") || mt.contains("styles"))
        } finally { asr.close() }
    }

    @Test fun errorsAndPermissionDeniedAreTyped() = runBlocking {
        val bad = engine(Language.of("xx"))
        try {
            try { bad.prepare(); fail() } catch (e: TinyAsrException.UnsupportedLanguage) { assertEquals("xx", e.languageCode); assertEquals("UNSUPPORTED_LANGUAGE", e.code) }
        } finally { bad.close() }
        val missing = engine(Language.PERSIAN, object : ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null })
        try {
            try { missing.prepare(); fail() } catch (e: TinyAsrException.ModelMissing) { assertEquals("fa", e.assetId) }
        } finally { missing.close() }
        val deniedContext = object : android.content.ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun checkSelfPermission(permission: String): Int =
                if (permission == Manifest.permission.RECORD_AUDIO) android.content.pm.PackageManager.PERMISSION_DENIED
                else super.checkSelfPermission(permission)
        }
        val denied = TinyAsr.create(deniedContext, TinyAsrConfig(language = Language.PERSIAN, modelSource = source()))
        try {
            try { denied.startListening(); fail("expected PermissionRequired") } catch (e: TinyAsrException.PermissionRequired) {
                assertEquals("android.permission.RECORD_AUDIO", e.permission)
            }
        } finally { denied.close() }
        // invalid inputs
        val ok = engine(Language.PERSIAN)
        try {
            try { ok.transcribe(File(assetsRoot, "missing.wav")); fail() } catch (e: TinyAsrException.InvalidInput) {}
            try { ok.transcribe(java.io.ByteArrayInputStream(ByteArray(0))); fail() } catch (e: TinyAsrException.InvalidInput) {}
        } finally { ok.close() }
    }

    @Test fun configValidationAndErrorCodes() {
        for (e in listOf(
            TinyAsrException.NativeLoad("x", null), TinyAsrException.UnsupportedAbi(listOf("mips")),
            TinyAsrException.UnsupportedLanguage("xx"), TinyAsrException.UnsupportedDetectedLanguage("ca", 0.9f),
            TinyAsrException.NoSpeechDetected(), TinyAsrException.ModelMissing("fa"), TinyAsrException.ModelIncompatible("r"),
            TinyAsrException.AudioDecode("m", null), TinyAsrException.InvalidInput("m"), TinyAsrException.PermissionRequired(),
            TinyAsrException.Inference("m"), TinyAsrException.EngineClosed(), TinyAsrException.Busy("x"),
        )) {
            assertTrue(e.code.isNotEmpty()); assertTrue(e.message!!.isNotEmpty())
        }
        try { TinyAsr.create(context, TinyAsrConfig()); fail() } catch (e: TinyAsrException.InvalidInput) {}
        try { TinyAsr.create(context, TinyAsrConfig(modelSource = source(), beamWidth = -1)); fail() } catch (e: TinyAsrException.InvalidInput) {}
    }
    private fun shell(cmd: String): String {
        val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes().toString(Charsets.UTF_8) }
    }

    @Test fun mediaCodecDecodesAacMp3OpusFlacAndTranscribes() = runBlocking {
        val decoder = com.tinyasr.android.internal.audio.AndroidAudioDecoder(context)
        for (name in listOf("en_0.m4a", "en_0.mp3", "en_0.ogg", "en_0.flac")) {
            val f = File(assetsRoot, "samples/en/$name")
            assertTrue("missing fixture ${f.path}", f.isFile)
            val d = decoder.openFile(f)
            try {
                var samples = 0L
                var peak = 0f
                var chunks = 0
                while (true) {
                    val c = d.read() ?: break
                    chunks++
                    samples += c.samples.size
                    for (x in c.samples) if (kotlin.math.abs(x) > peak) peak = kotlin.math.abs(x)
                    assertEquals(d.sourceRate, c.sampleRate)
                    assertTrue(c.samples.isNotEmpty() || chunks > 0)
                }
                val dur = samples.toFloat() / d.sourceRate
                assertTrue("$name: chunks=$chunks dur=$dur rate=${d.sourceRate}", chunks > 0 && dur > 8f && dur < 12f)
                assertTrue("$name peak=$peak", peak > 0.01f)
                // stream path for compressed formats
                if (name.endsWith(".m4a")) {
                    val ds = decoder.openStream(FileInputStream(f))
                    try {
                        var total = 0
                        while (true) { val c = ds.read() ?: break; total += c.samples.size }
                        assertTrue(total > 0)
                    } finally { ds.close() }
                }
            } finally { d.close() }
        }
        // invalid inputs / empty stream / download content
        val bad = File(context.cacheDir, "bad-${System.nanoTime()}.m4a").apply { writeText("not audio") }
        try { decoder.openFile(bad); fail() } catch (e: TinyAsrException.AudioDecode) {}
        bad.delete()
        try { decoder.openStream(java.io.ByteArrayInputStream(ByteArray(0))); fail() } catch (e: TinyAsrException.InvalidInput) {}
        try { decoder.openStream("garbage bytes not wav".byteInputStream()); fail() } catch (e: TinyAsrException.AudioDecode) {}
        try { decoder.openFile(File(context.cacheDir, "missing-${System.nanoTime()}.wav")); fail() } catch (e: TinyAsrException.AudioDecode) {}
        val asr = engine(Language.ENGLISH)
        try {
            val res = asr.transcribe(File(assetsRoot, "samples/en/en_0.m4a"))
            val t = res.text.lowercase()
            assertTrue(t, t.contains("communication") || t.contains("channels") || t.contains("styles"))
            val opus = asr.transcribe(File(assetsRoot, "samples/en/en_0.ogg"))
            val ot = opus.text.lowercase()
            assertTrue(ot, ot.contains("communication") || ot.contains("channels") || ot.contains("styles"))
            val before = context.cacheDir.listFiles()?.count { it.name.startsWith("tinyasr-in-") } ?: 0
            val viaStream = asr.transcribe(FileInputStream(File(assetsRoot, "samples/en/en_0.mp3")))
            val st = viaStream.text.lowercase()
            assertTrue(st, st.contains("communication") || st.contains("channels") || st.contains("styles"))
            val after = context.cacheDir.listFiles()?.count { it.name.startsWith("tinyasr-in-") } ?: 0
            assertEquals(before, after)
            val shared = File(context.filesDir, "shared-audio.m4a")
            File(assetsRoot, "samples/en/en_0.m4a").copyTo(shared, overwrite = true)
            val uri: Uri = FileProvider.getUriForFile(context, "com.tinyasr.android.test.fileprovider", shared)
            assertEquals("content", uri.scheme)
            val viaUri = asr.transcribe(uri)
            val ut = viaUri.text.lowercase()
            assertTrue(ut, ut.contains("communication") || ut.contains("channels") || ut.contains("styles"))
            shared.delete()
            val viaFileUri = asr.transcribe(Uri.fromFile(File(assetsRoot, "samples/en/en_0.wav")))
            assertTrue(viaFileUri.text.lowercase().contains("communication") || viaFileUri.text.lowercase().contains("channels"))
        } finally { asr.close() }
    }

    @Test fun micCaptureAndLiveSessionOnDevice() = runBlocking {
        val deniedContext = object : android.content.ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun checkSelfPermission(permission: String): Int =
                if (permission == Manifest.permission.RECORD_AUDIO) android.content.pm.PackageManager.PERMISSION_DENIED
                else super.checkSelfPermission(permission)
        }
        val denied = TinyAsr.create(deniedContext, TinyAsrConfig(language = Language.PERSIAN, modelSource = source()))
        try {
            try { denied.startListening(); fail("expected PermissionRequired") } catch (e: TinyAsrException.PermissionRequired) {
                assertEquals("android.permission.RECORD_AUDIO", e.permission)
            }
        } finally { denied.close() }
        shell("pm grant com.tinyasr.android.test android.permission.RECORD_AUDIO")
        val cap = com.tinyasr.android.internal.audio.MicCapture(context, AudioConfig())
        try {
            cap.start()
            val result = AtomicReference<Int>(-99)
            val buf = ShortArray(320)
            val reader = Thread { result.set(cap.read(buf)) }
            reader.start()
            reader.join(4000)
            if (reader.isAlive) cap.close()
            reader.join(1000)
            assertFalse("AudioRecord.read blocked", reader.isAlive)
            assertTrue("AudioRecord.read returned ${result.get()}", result.get() >= 0)
            cap.close(); cap.close()
        } finally { cap.close() }
        val engine = engine(Language.PERSIAN)
        try {
            val live = engine.startListening()
            assertEquals("fa", live.language.value!!.code)
            val collector = launch(Dispatchers.Default) {
                try { withTimeoutOrNull(1200) { live.events.collect { } } } catch (_: Throwable) { }
            }
            kotlinx.coroutines.delay(300)
            live.cancel()
            engine.awaitLiveSessionClosed()
            collector.join()
            val live2 = engine.startListening()
            live2.cancel()
        } finally { engine.close() }
    }

}
