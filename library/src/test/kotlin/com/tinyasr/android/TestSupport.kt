package com.tinyasr.android

import com.tinyasr.android.internal.*
import com.tinyasr.android.internal.audio.AudioCapture
import com.tinyasr.android.internal.audio.AudioDecoder
import com.tinyasr.android.internal.audio.DecodedAudio
import com.tinyasr.android.internal.audio.WavDecoder
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.io.InputStream

internal class TestSample(val wav: File, val text: String, val json: String)

internal object TestAssets {
    val dir: File get() = File(System.getProperty("tinyasr.test.assets") ?: (System.getProperty("user.home") + "/.cache/tinyasr-android"))
    val modelsDir: File get() = File(dir, "models")
    val translateDir: File get() = File(dir, "translate")

    fun requireTranslate(name: String): File {
        val f = File(translateDir, name)
        if (!f.isFile) throw AssertionError("Missing translation test asset ${f.path}. Run: python3 tools/fetch_test_assets.py translate fa en")
        return f
    }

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

/** Test [ModelSource] backed by the local cached model files; no network or app storage involved. */
internal class TestModelSource(val catalog: TinyAsrCatalog, val provided: MutableSet<String>) : ModelSource {
    override suspend fun resolve(language: Language): ModelFiles? {
        val vad = if ("vad" in provided) TestAssets.requireModel("silero_vad.onnx") else return null
        if (language == Language.AUTO) {
            if ("tinylid" !in provided) return null
            return ModelFiles(packId = "tinylid", vad = vad, detector = TestAssets.requireModel("tinylid.bin"))
        }
        val chosen = catalog.packs.mapNotNull { p -> catalog.resolve(language.code, p.id) }.firstOrNull { it.pack.id in provided }
            ?: return null
        val asr = TestAssets.requireModel(chosen.pack.file)
        val para = if ("tinypar" in provided) TestAssets.requireModel("tinypar.tpar") else null
        return ModelFiles(packId = chosen.pack.id, vad = vad, asr = asr, paragraph = para)
    }
}

internal class TestHarness(val dir: File = newTempDir("tinyasr-test")) : AutoCloseable {
    val catalog: TinyAsrCatalog = CatalogParser.loadEmbedded()
    val native: NativeBridge = JniNativeBridge
    val source: TestModelSource = TestModelSource(catalog, linkedSetOf())

    init {
        NativeLibraries.ensureLoaded()
    }

    /** Marks cached model assets as available from [source]. */
    fun install(assetIds: List<String>) {
        source.provided.addAll(assetIds)
    }

    fun config(
        language: Language = Language.PERSIAN,
        paragraphing: Boolean = true,
        lowCpuMode: Boolean = false,
        beamWidth: Int = 0,
        threads: Threading = Threading.Auto,
        recognitionMode: RecognitionMode = RecognitionMode.Balanced,
        powerMode: PowerMode = PowerMode.Automatic,
        hints: ContextHints = ContextHints(),
    ): TinyAsrConfig = TinyAsrConfig(
        language = language,
        modelSource = source,
        beamWidth = beamWidth,
        lowCpuMode = lowCpuMode,
        paragraphing = paragraphing,
        threads = threads,
        contextHints = hints,
        powerMode = powerMode,
        recognitionMode = recognitionMode,
    )

    fun engine(config: TinyAsrConfig, captureFactory: ((AudioConfig) -> AudioCapture)? = null): EngineCoordinator {
        val deps = EngineDeps(
            decoder = TestAudioDecoder(),
            captureFactory = captureFactory,
            hasRecordPermission = { true },
            supportedAbis = listOf("x86_64"),
            native = native,
            ioDispatcher = Dispatchers.IO,
        )
        return EngineCoordinator(config, catalog, deps)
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
) : AudioCapture {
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

    override fun close() { closed = true }
}

internal fun readWavFloat(file: File): FloatArray {
    val dec = WavDecoder.openFile(file)
    try {
        val out = ArrayList<Float>()
        while (true) {
            val c = dec.read() ?: break
            for (f in c.samples) out.add(f)
        }
        val arr = FloatArray(out.size)
        for (i in arr.indices) arr[i] = out[i]
        return arr
    } finally { dec.close() }
}
