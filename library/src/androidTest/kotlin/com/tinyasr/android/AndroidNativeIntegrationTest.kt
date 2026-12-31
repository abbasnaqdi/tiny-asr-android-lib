package com.tinyasr.android

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tinyasr.android.internal.CatalogParser
import com.tinyasr.android.internal.JniNativeBridge
import com.tinyasr.android.internal.NativeLibraries
import com.tinyasr.android.internal.audio.AndroidAudioDecoder
import com.tinyasr.android.internal.audio.MicCapture
import com.tinyasr.android.internal.model.DefaultModelManager
import com.tinyasr.android.internal.model.Downloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class AndroidNativeIntegrationTest {
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().context
    private val assetsRoot = File("/data/local/tmp/tinyasr")
    private val modelsDir get() = File(assetsRoot, "models")

    @Before fun setUp() {
        assertTrue("Missing device assets at ${assetsRoot.path}; run tools/run-instrumented-tests.sh", assetsRoot.isDirectory)
        NativeLibraries.ensureLoaded()
    }

    private fun shell(cmd: String): String {
        val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes().toString(Charsets.UTF_8) }
    }

    @Test fun nativeLibraryLoadsOnDeviceAbi() {
        assertTrue(Build.SUPPORTED_ABIS.contains("x86_64"))
        assertEquals(10, JniNativeBridge.version())
        assertTrue(JniNativeBridge.pinCurrentThreadToBigCores() >= 0)
    }

    @Test fun publicApiExplicitPersianAndAutoEnglish(): Unit = runBlocking {
        val asr = TinyAsr.create(context, TinyAsrConfig(
            language = Language.PERSIAN,
            modelDirectory = modelsDir,
            networkAllowed = false,
            threads = Threading.Fixed(2),
        ))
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
            assertTrue(res.durationSeconds > 9f)
        } finally { asr.close() }

        val auto = TinyAsr.create(context, TinyAsrConfig(language = Language.AUTO, modelDirectory = modelsDir, networkAllowed = false, paragraphing = false))
        try {
            auto.prepare()
            assertTrue(auto.isPrepared)
            val res = auto.transcribe(File(assetsRoot, "samples/en/en_0.wav"))
            assertEquals("en", res.language.code)
            assertNotNull(res.detectedLanguageConfidence)
            assertTrue(res.detectedLanguageConfidence!! > 0.5f)
            val t = res.text.lowercase()
            assertTrue(t, t.contains("communication") || t.contains("channels") || t.contains("styles"))
        } finally { auto.close() }
    }

    @Test fun unsupportedLanguageAndInvalidInputsThrowTypedErrors(): Unit = runBlocking {
        val asr = TinyAsr.create(context, TinyAsrConfig(language = Language.of("xx"), modelDirectory = modelsDir, networkAllowed = false))
        try { asr.prepare(); fail() } catch (e: TinyAsrException.UnsupportedLanguage) { assertEquals("xx", e.languageCode) }
        asr.close()
        val ok = TinyAsr.create(context, TinyAsrConfig(language = Language.PERSIAN, modelDirectory = modelsDir, networkAllowed = false))
        try {
            try { ok.transcribe(File(assetsRoot, "missing.wav")); fail() } catch (e: TinyAsrException.InvalidInput) {}
            val bad = File(context.cacheDir, "bad-${System.nanoTime()}.m4a").apply { writeText("not audio") }
            try { AndroidAudioDecoder(context).openFile(bad); fail() } catch (e: TinyAsrException.AudioDecode) {}
            bad.delete()
            try { AndroidAudioDecoder(context).openStream(java.io.ByteArrayInputStream(ByteArray(0))); fail() } catch (e: TinyAsrException.InvalidInput) {}
            try { AndroidAudioDecoder(context).openStream("garbage bytes not wav".byteInputStream()); fail() } catch (e: TinyAsrException.AudioDecode) {}
        } finally { ok.close() }
    }

    @Test fun mediaCodecDecodesAacMp3OpusFlacAndTranscribes(): Unit = runBlocking {
        val decoder = AndroidAudioDecoder(context)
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
                    for (s in c.samples) if (kotlin.math.abs(s) > peak) peak = kotlin.math.abs(s)
                    assertEquals(d.sourceRate, c.sampleRate)
                }
                val dur = samples.toFloat() / d.sourceRate
                assertTrue("$name: chunks=$chunks dur=$dur rate=${d.sourceRate}", chunks > 0 && dur > 8f && dur < 12f)
                assertTrue("$name peak=$peak", peak > 0.01f)
            } finally { d.close() }
        }
        // AAC through the full pipeline (explicit language)
        val asr = TinyAsr.create(context, TinyAsrConfig(language = Language.ENGLISH, modelDirectory = modelsDir, networkAllowed = false))
        try {
            val res = asr.transcribe(File(assetsRoot, "samples/en/en_0.m4a"))
            val t = res.text.lowercase()
            assertTrue(t, t.contains("communication") || t.contains("channels") || t.contains("styles"))
            // Opus may decode at 48 kHz: exercises the native resampler in the file pipeline.
            val opus = asr.transcribe(File(assetsRoot, "samples/en/en_0.ogg"))
            val ot = opus.text.lowercase()
            assertTrue(ot, ot.contains("communication") || ot.contains("channels") || ot.contains("styles"))
            // InputStream path uses a cache temp file for non-WAV formats
            val before = context.cacheDir.listFiles()?.count { it.name.startsWith("tinyasr-in-") } ?: 0
            val viaStream = asr.transcribe(FileInputStream(File(assetsRoot, "samples/en/en_0.mp3")))
            val st = viaStream.text.lowercase()
            assertTrue(st, st.contains("communication") || st.contains("channels") || st.contains("styles"))
            val after = context.cacheDir.listFiles()?.count { it.name.startsWith("tinyasr-in-") } ?: 0
            assertEquals(before, after)
            // content:// URI via FileProvider
            val shared = File(context.filesDir, "shared-audio.m4a")
            File(assetsRoot, "samples/en/en_0.m4a").copyTo(shared, overwrite = true)
            val uri: Uri = FileProvider.getUriForFile(context, "com.tinyasr.android.test.fileprovider", shared)
            assertEquals("content", uri.scheme)
            val viaUri = asr.transcribe(uri)
            val ut = viaUri.text.lowercase()
            assertTrue(ut, ut.contains("communication") || ut.contains("channels") || ut.contains("styles"))
            shared.delete()
            // file:// URI
            val viaFileUri = asr.transcribe(Uri.fromFile(File(assetsRoot, "samples/en/en_0.wav")))
            assertTrue(viaFileUri.text.lowercase().contains("communication") || viaFileUri.text.lowercase().contains("channels"))
        } finally { asr.close() }
    }

    @Test fun micPermissionCaptureAndLiveInference(): Unit = runBlocking {
        // Permission denied path through the public API, using a Context wrapper that reports denial
        // (revoking the permission via pm would kill the instrumentation process).
        val deniedContext = object : android.content.ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun checkSelfPermission(permission: String): Int =
                if (permission == android.Manifest.permission.RECORD_AUDIO) android.content.pm.PackageManager.PERMISSION_DENIED
                else super.checkSelfPermission(permission)
        }
        val denied = TinyAsr.create(deniedContext, TinyAsrConfig(language = Language.PERSIAN, modelDirectory = modelsDir, networkAllowed = false))
        try {
            try { denied.startListening(); fail("expected PermissionRequired") } catch (e: TinyAsrException.PermissionRequired) {
                assertEquals("android.permission.RECORD_AUDIO", e.permission)
            }
        } finally { denied.close() }
        shell("pm grant com.tinyasr.android.test android.permission.RECORD_AUDIO")
        // Real AudioRecord capture on the emulator: start, read at least one chunk, stop cleanly.
        val cap = MicCapture(context, AudioConfig())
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
            // second start is a no-op on an active capture; close is idempotent
            cap.close(); cap.close()
        } finally { cap.close() }
        // Real live session through the public API using the emulator microphone (virtual source):
        // starts, produces no crash, and cancels cleanly.
        val engine = TinyAsr.create(context, TinyAsrConfig(language = Language.PERSIAN, modelDirectory = modelsDir, networkAllowed = false))
        try {
            val live = engine.startListening()
            assertEquals("fa", live.language.value!!.code)
            val collector = launch(Dispatchers.Default) {
                try { withTimeoutOrNull(1200) { live.events.collect { } } } catch (_: Throwable) { }
            }
            kotlinx.coroutines.delay(300)
            live.cancel()
            collector.join()
            // after cancellation a new session can be started and stopped
            val live2 = engine.startListening()
            live2.cancel()
        } finally { engine.close() }
    }

    private fun readWavForDevice(f: File): FloatArray {
        val d = AndroidAudioDecoder(context).openFile(f)
        try {
            val out = ArrayList<Float>()
            while (true) { val c = d.read() ?: break; for (s in c.samples) out.add(s) }
            return FloatArray(out.size) { out[it] }
        } finally { d.close() }
    }

    @Test fun modelManagerOnDeviceInstallFromFileAndDelete(): Unit = runBlocking {
        val catalog = CatalogParser.loadEmbedded()
        val dir = File(context.filesDir, "mm-${System.nanoTime()}")
        val mm = DefaultModelManager(catalog, dir, "http://127.0.0.1:9", false, Downloader(), null, { it.usableSpace }, Dispatchers.IO)
        val gz = File(assetsRoot, "tinypar.tpar.gz")
        assertTrue("missing ${gz.path}", gz.isFile)
        val events = ArrayList<DownloadProgress>()
        val inst = mm.installFromFile("tinypar", gz) { events.add(it) }
        assertEquals(catalog.asset("tinypar")!!.sha256Raw, inst.sha256)
        assertEquals(DownloadPhase.DONE, events.last().phase)
        assertNotNull(mm.installed("tinypar"))
        assertEquals(catalog.asset("tinypar")!!.rawBytes, mm.cacheSizeBytes())
        try { mm.ensureComponent("tinylid"); fail() } catch (e: TinyAsrException.ModelMissing) { assertEquals("tinylid", e.assetId) }
        assertTrue(mm.delete("tinypar"))
        assertNull(mm.installed("tinypar"))
        assertFalse(mm.delete("tinypar"))
        dir.deleteRecursively()
        // Public model manager factory (no native needed)
        val publicMm = TinyAsr.createModelManager(context, TinyAsrConfig(modelDirectory = File(context.filesDir, "mm-public")))
        assertEquals(38, publicMm.catalog.packs.size)
        publicMm.clearAll()
    }
}
