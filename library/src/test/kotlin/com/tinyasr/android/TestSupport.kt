package com.tinyasr.android

import com.tinyasr.android.internal.*
import com.tinyasr.android.internal.audio.AudioDecoder
import com.tinyasr.android.internal.audio.DecodedAudio
import com.tinyasr.android.internal.audio.WavDecoder
import com.tinyasr.android.internal.model.DefaultModelManager
import com.tinyasr.android.internal.model.Downloader
import com.tinyasr.android.internal.model.ModelStore
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.io.InputStream
import java.nio.file.Files

internal class TestSample(val wav: File, val text: String, val json: String)

internal object TestAssets {
    val dir: File get() = File(System.getProperty("tinyasr.test.assets") ?: (System.getProperty("user.home") + "/.cache/tinyasr-android"))
    val modelsDir: File get() = File(dir, "models")

    fun requireModel(file: String): File {
        val f = File(modelsDir, file)
        if (!f.isFile) throw AssertionError("Missing test asset ${f.path}. Run: python3 tools/fetch_test_assets.py smoke")
        return f
    }

    fun sample(lang: String, index: Int = 0): TestSample {
        val d = File(dir, "samples/$lang")
        val wav = File(d, "${lang}_$index.wav")
        val txt = File(d, "${lang}_$index.txt")
        val js = File(d, "${lang}_$index.json")
        if (!wav.isFile || !txt.isFile) throw AssertionError("Missing sample $lang/$index under ${d.path}. Run: python3 tools/fetch_test_assets.py samples $lang")
        return TestSample(wav, txt.readText(Charsets.UTF_8).trim(), if (js.isFile) js.readText(Charsets.UTF_8) else "")
    }
}

internal class TestAudioDecoder : AudioDecoder {
    override fun openFile(file: File): DecodedAudio = WavDecoder.openFile(file)
    override fun openStream(input: InputStream): DecodedAudio = WavDecoder.openStream(input)
}

internal class TestHarness(val dir: File) : AutoCloseable {
    val catalog: TinyAsrCatalog = CatalogParser.loadEmbedded()
    val native: NativeBridge = JniNativeBridge
    val manager: DefaultModelManager = DefaultModelManager(
        catalog = catalog,
        modelDirectory = dir,
        baseUrl = "http://127.0.0.1:9",
        networkAllowed = false,
        downloader = Downloader(1000, 1000),
        assetOpener = null,
        spaceProvider = { Long.MAX_VALUE },
        ioDispatcher = Dispatchers.IO,
    )

    init {
        NativeLibraries.ensureLoaded()
    }

    /** Hard-links cached model files into the test model directory and writes receipt metadata. */
    fun install(assetIds: List<String>) {
        val store = ModelStore(dir, catalog)
        for (id in assetIds) {
            val asset = catalog.asset(id) ?: throw IllegalArgumentException("no asset $id")
            val src = TestAssets.requireModel(asset.file)
            val dest = store.finalFile(asset)
            dest.parentFile?.mkdirs()
            if (dest.exists()) dest.delete()
            try { Files.createLink(dest.toPath(), src.toPath()) } catch (_: Exception) { src.copyTo(dest, overwrite = true) }
            store.writeMeta(asset)
        }
    }

    fun engine(config: TinyAsrConfig, captureFactory: ((AudioConfig) -> com.tinyasr.android.internal.audio.AudioCapture)? = null): EngineCoordinator {
        val deps = EngineDeps(
            decoder = TestAudioDecoder(),
            captureFactory = captureFactory,
            hasRecordPermission = { true },
            supportedAbis = listOf("x86_64"),
            native = native,
            ioDispatcher = Dispatchers.IO,
        )
        return EngineCoordinator(config, catalog, manager, deps)
    }

    override fun close() { dir.deleteRecursively() }
}

internal fun newTempDir(prefix: String): File = File.createTempFile(prefix, "").apply { delete(); mkdirs() }

internal class ScriptedCapture(
    private val samples: FloatArray,
    override val sampleRate: Int = 16_000,
    private val chunkFrames: Int = 320,
    private val repeatSilenceAfter: Boolean = false,
    private val sleepAfterMs: Long = 0,
) : com.tinyasr.android.internal.audio.AudioCapture {
    @Volatile var started = false
    @Volatile var closed = false
    private var pos = 0
    private val lock = Any()

    override fun start() { started = true }

    override fun read(buffer: ShortArray): Int {
        synchronized(lock) {
            if (closed) return -1
            val n = minOf(buffer.size, chunkFrames)
            if (pos >= samples.size) {
                if (!repeatSilenceAfter) return -1
                java.util.Arrays.fill(buffer, 0, n, 0)
                if (sleepAfterMs > 0 && started) Thread.sleep(sleepAfterMs)
                return n
            }
            val count = minOf(n, samples.size - pos)
            for (i in 0 until count) {
                buffer[i] = (samples[pos + i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            }
            pos += count
            return count
        }
    }

    override fun close() { synchronized(lock) { closed = true } }
}

internal fun readWavFloat(file: File): FloatArray {
    val dec = com.tinyasr.android.internal.audio.WavDecoder.openFile(file)
    try {
        val out = java.util.ArrayList<Float>()
        while (true) {
            val c = dec.read() ?: break
            for (f in c.samples) out.add(f)
        }
        val arr = FloatArray(out.size)
        for (i in arr.indices) arr[i] = out[i]
        return arr
    } finally { dec.close() }
}
