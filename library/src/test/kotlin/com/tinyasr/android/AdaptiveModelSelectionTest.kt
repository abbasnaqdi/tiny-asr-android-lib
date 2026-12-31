package com.tinyasr.android

import com.tinyasr.android.internal.CatalogParser
import com.tinyasr.android.internal.EngineCoordinator
import com.tinyasr.android.internal.audio.AudioCapture
import com.tinyasr.android.internal.model.DefaultModelManager
import com.tinyasr.android.internal.model.Downloader
import com.tinyasr.android.internal.model.ModelStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.GZIPOutputStream
import kotlin.time.Duration.Companion.seconds

/** Live capture whose queued PCM can be extended mid-session (after the queue drains it emits silence). */
private class LiveSwitchCapture(first: FloatArray, private val chunk: Int = 320, private val sleepMs: Long = 5) : AudioCapture {
    override val sampleRate: Int = 16_000
    private val lock = Any()
    private val queue = ArrayDeque<FloatArray>()
    @Volatile var closed = false

    init { feed(first) }

    fun feed(samples: FloatArray) {
        synchronized(lock) {
            var p = 0
            while (p < samples.size) {
                val n = minOf(chunk, samples.size - p)
                queue.addLast(samples.copyOfRange(p, p + n))
                p += n
            }
        }
    }

    override fun start() {}
    override fun read(buffer: ShortArray): Int {
        synchronized(lock) {
            if (closed) return -1
            val next = queue.removeFirstOrNull()
            if (next != null) {
                for (i in next.indices) buffer[i] = (next[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                return next.size
            }
        }
        if (sleepMs > 0) Thread.sleep(sleepMs)
        java.util.Arrays.fill(buffer, 0, minOf(buffer.size, chunk), 0)
        return minOf(buffer.size, chunk)
    }
    override fun close() { closed = true }
}

class AdaptiveModelSelectionTest {
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun gzip(b: ByteArray) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()

    private fun twoPackCatalog(): Pair<TinyAsrCatalog, Pair<AssetDescriptor, AssetDescriptor>> {
        val raw = ByteArray(400) { it.toByte() }
        val gz = gzip(raw)
        fun asset(id: String) = AssetDescriptor(id, "$id.tzf", "$id.tzf.gz", gz.size.toLong(), raw.size.toLong(), sha(gz), sha(raw))
        val a1 = asset("p1"); val a2 = asset("p2")
        val packs = listOf("p1", "p2").mapIndexed { i, id ->
            val a = if (i == 0) a1 else a2
            ModelPack(id, a.file, a.downloadFile, "TZF7", "zapformer", 320, 1, listOf("xx"), a.gzipBytes, a.rawBytes, a.sha256Gz, a.sha256Raw, 0.5f, 0.35f)
        }
        val langs = listOf("p1", "p2").mapIndexed { i, id ->
            LanguageInfo("xx", "xx", "xx", "Latn", "Test $id", "Test", id, i == 0, false, WordUnits.WORD, "", ".")
        }
        val comp = { id: String, file: String -> ComponentAsset(id, file, "$file.gz", "test", gz.size.toLong(), raw.size.toLong(), sha(gz), sha(raw)) }
        val lid = LidCatalogInfo(1, 80, 384, 6, 4, 1, listOf("xx"), mapOf("xx" to "xx"), listOf("xx"), emptyList())
        val cat = TinyAsrCatalog(
            UpstreamInfo("r", "rev", "m", "mrev", "https://example.invalid/", "Apache-2.0"),
            packs, langs, Components(comp("vad", "vad.onnx"), comp("tinylid", "tinylid.bin"), comp("tinypar", "tinypar.tpar"), lid),
        )
        return cat to (a1 to a2)
    }

    private fun installFake(dir: File, cat: TinyAsrCatalog, assetId: String) {
        val store = ModelStore(dir, cat)
        val asset = cat.asset(assetId)!!
        val f = store.finalFile(asset)
        f.parentFile?.mkdirs()
        java.io.RandomAccessFile(f, "rw").use { it.setLength(asset.rawBytes) }
        store.writeMeta(asset)
    }

    @Test fun modelManagerResolveInstalledAmbiguousBundledAuto() {
        val (cat, assets) = twoPackCatalog()
        val dir = newTempDir("tinyasr-resolve")
        try {
            val mm = DefaultModelManager(cat, dir, "https://example.invalid/", false, Downloader(1000, 1000), null, { Long.MAX_VALUE }, Dispatchers.IO)
            // nothing installed -> canonical default pack (first/defaultForBase)
            val d0 = mm.resolve(Language.of("xx"))
            assertTrue(d0 is ModelResolution.NeedsDownload)
            assertEquals("p1", (d0 as ModelResolution.NeedsDownload).pack.id)
            assertEquals(assets.first.gzipBytes, d0.gzipBytes)
            // only p2 installed -> installed-aware unique choice
            installFake(dir, cat, "p2")
            val ready = mm.resolve(Language.of("xx"))
            assertTrue(ready is ModelResolution.Ready)
            assertEquals("p2", (ready as ModelResolution.Ready).pack.id)
            // both installed -> Ambiguous unless packId is given
            installFake(dir, cat, "p1")
            val amb = mm.resolve(Language.of("xx"))
            assertTrue(amb is ModelResolution.Ambiguous)
            assertEquals(setOf("p1", "p2"), (amb as ModelResolution.Ambiguous).installed.map { it.packId }.toSet())
            val chosen = mm.resolve(Language.of("xx"), packId = "p1")
            assertTrue(chosen is ModelResolution.Ready)
            assertEquals("p1", (chosen as ModelResolution.Ready).pack.id)
            // packId that doesn't contain language -> Unsupported
            assertTrue(mm.resolve(Language.of("en"), packId = "p1") is ModelResolution.Unsupported)
            assertTrue(mm.resolve(Language.of("zz")) is ModelResolution.Unsupported)
            // AUTO resolution reports LID/VAD installed flags
            installFake(dir, cat, "vad")
            val auto0 = mm.resolve(Language.AUTO)
            assertTrue(auto0 is ModelResolution.Auto)
            assertFalse((auto0 as ModelResolution.Auto).lidInstalled)
            assertTrue(auto0.vadInstalled)
            assertEquals(assets.first.gzipBytes, auto0.lidGzipBytes)
        } finally { dir.deleteRecursively() }
    }

    @Test fun modelManagerResolveBundledReadyPath() {
        val (cat, _) = twoPackCatalog()
        val dir = newTempDir("tinyasr-resolve-bundled2")
        try {
            val raw = ByteArray(400) { it.toByte() }
            val gz = gzip(raw)
            val opener: (String) -> java.io.InputStream = { path ->
                if (path == "models/p2.tzf.gz") java.io.ByteArrayInputStream(gz) else throw FileNotFoundException(path)
            }
            val mm = DefaultModelManager(cat, dir, "https://example.invalid/", false, Downloader(1000, 1000), opener, { Long.MAX_VALUE }, Dispatchers.IO)
            val b = mm.resolve(Language.of("xx"), packId = "p2")
            assertTrue("got $b", b is ModelResolution.Bundled)
            assertEquals("p2", (b as ModelResolution.Bundled).pack.id)
            // two bundled packs -> Ambiguous
            val bothOpener: (String) -> java.io.InputStream = { path -> java.io.ByteArrayInputStream(gz) }
            val mm2 = DefaultModelManager(cat, dir, "https://example.invalid/", false, Downloader(1000, 1000), bothOpener, { Long.MAX_VALUE }, Dispatchers.IO)
            val amb = mm2.resolve(Language.of("xx"))
            assertTrue("got $amb", amb is ModelResolution.Ambiguous)
            assertEquals(2, (amb as ModelResolution.Ambiguous).installed.size)
        } finally { dir.deleteRecursively() }
    }

    @Test fun engineInstalledAwareAndAmbiguityPolicy() = runTest(timeout = 120.seconds) {
        val h = TestHarness(newTempDir("tinyasr-ambiguous"))
        try {
            h.install(listOf("fa", "vad", "tinypar"))
            installFake(h.dir, h.catalog, "en-fa")
            val engine = h.engine(TinyAsrConfig(language = Language.PERSIAN, paragraphing = false, networkAllowed = false))
            try { engine.prepare(); fail() } catch (e: TinyAsrException.AmbiguousModel) {
                assertEquals("fa", e.languageCode)
                assertEquals(setOf("fa", "en-fa"), e.candidates.map { it.packId }.toSet())
                assertTrue(e.message!!.contains("packId"))
                assertEquals("AMBIGUOUS_MODEL", e.code)
            }
            // explicit packId resolves the ambiguity
            val picked = h.engine(TinyAsrConfig(language = Language.PERSIAN, packId = "fa", paragraphing = false, networkAllowed = false))
            picked.prepare()
            assertTrue(picked.transcribe(TestAssets.sample("fa").wav).text.contains("سند"))
            picked.close()
            // PreferDefault policy selects the canonical pack (fa)
            val prefer = h.engine(TinyAsrConfig(language = Language.PERSIAN, paragraphing = false, networkAllowed = false, ambiguityPolicy = AmbiguityPolicy.PreferDefault))
            prefer.prepare()
            assertEquals("fa", prefer.preparedLanguage!!.packId)
            assertTrue(prefer.transcribe(TestAssets.sample("fa").wav).text.contains("سند"))
            prefer.close()
            // installed-aware: only en-fa available for "fa" -> resolves en-fa
            val fresh = TestHarness(newTempDir("tinyasr-installed-aware"))
            try {
                fresh.install(listOf("vad"))
                installFake(fresh.dir, fresh.catalog, "en-fa")
                val eng = fresh.engine(TinyAsrConfig(language = Language.PERSIAN, paragraphing = false, networkAllowed = false))
                val resolved = eng.resolveExplicit(Language.PERSIAN)
                assertEquals("en-fa", resolved.pack.id)
                assertEquals("fa", resolved.language.code)
                eng.close()
            } finally { fresh.close() }
            engine.close()
        } finally { h.close() }
    }

    @Test fun engineSwitchLanguageUnloadAndPowerMode() = runTest(timeout = 120.seconds) {
        val h = TestHarness(newTempDir("tinyasr-switch-engine"))
        try {
            h.install(listOf("fa", "en-ru-uk", "vad", "tinylid", "tinypar"))
            val engine: EngineCoordinator = h.engine(TinyAsrConfig(language = Language.PERSIAN, powerMode = PowerMode.LowPower))
            // recognition presets feed effective config: LowPower -> greedy + low CPU + 1 thread
            assertEquals(1, engine.effectiveConfig().beamWidth)
            assertTrue(engine.effectiveConfig().lowCpuMode)
            assertEquals(Threading.Fixed(1), engine.effectiveConfig().threads)
            val fast = h.engine(TinyAsrConfig(language = Language.PERSIAN, recognitionMode = RecognitionMode.Fast, paragraphing = false, networkAllowed = false))
            assertEquals(1, fast.effectiveConfig().beamWidth); assertTrue(fast.effectiveConfig().lowCpuMode)
            val acc = h.engine(TinyAsrConfig(language = Language.PERSIAN, recognitionMode = RecognitionMode.Accurate, paragraphing = false, networkAllowed = false))
            assertEquals(8, acc.effectiveConfig().beamWidth); assertFalse(acc.effectiveConfig().lowCpuMode)
            val explicit = h.engine(TinyAsrConfig(language = Language.PERSIAN, recognitionMode = RecognitionMode.Accurate, beamWidth = 3, networkAllowed = false))
            assertEquals(3, explicit.effectiveConfig().beamWidth)
            fast.close(); acc.close(); explicit.close()
            assertEquals(Language.PERSIAN, engine.currentLanguage)
            engine.prepare()
            assertTrue(engine.transcribe(TestAssets.sample("fa").wav).text.contains("سند"))
            val enInfo = engine.switchLanguage(Language.ENGLISH)
            assertEquals("en", enInfo!!.code)
            assertEquals(Language.ENGLISH, engine.currentLanguage)
            assertEquals("en", engine.preparedLanguage!!.code)
            val enRes = engine.transcribe(TestAssets.sample("en").wav)
            assertEquals("en", enRes.language.code)
            assertTrue(enRes.text.lowercase().contains("communication"))
            // switch to AUTO prepares LID and returns null
            assertNull(engine.switchLanguage(Language.AUTO))
            assertEquals(Language.AUTO, engine.currentLanguage)
            val autoRes = engine.transcribe(TestAssets.sample("en").wav)
            assertEquals("en", autoRes.language.code)
            assertTrue(autoRes.detectedLanguageConfidence!! > 0.5f)
            // unload frees models; engine stays usable and reloads
            engine.unload()
            assertFalse(engine.isPrepared)
            assertNull(engine.preparedLanguage)
            val reloaded = engine.transcribe(TestAssets.sample("fa").wav, Language.PERSIAN)
            assertTrue(reloaded.text.contains("سند"))
            // bad switch keeps engine usable
            try { engine.switchLanguage(Language.of("xx")); fail() } catch (e: TinyAsrException.UnsupportedLanguage) {}
            engine.close()
        } finally { h.close() }
    }

    @Test fun liveSwitchLanguageMidSessionAndValidation() = runBlocking {
        val h = TestHarness(newTempDir("tinyasr-switch-live"))
        try {
            h.install(listOf("fa", "en-ru-uk", "vad", "tinypar"))
            val faSamples = readWavFloat(TestAssets.sample("fa").wav)
            val enSamples = readWavFloat(TestAssets.sample("en").wav)
            var capture: LiveSwitchCapture? = null
            val engine = h.engine(TinyAsrConfig(language = Language.PERSIAN, paragraphing = false, networkAllowed = false)) { _ ->
                LiveSwitchCapture(faSamples).also { capture = it }
            }
            val session = engine.startListening()
            assertEquals("fa", session.language.value!!.code)
            val events = CopyOnWriteArrayList<AsrEvent>()
            val collector = launch(Dispatchers.Default) { session.events.collect { events.add(it) } }
            val deadline = System.currentTimeMillis() + 30_000
            fun hasFa() = events.any { e -> (e is AsrEvent.Partial && e.text.contains("سند")) || (e is AsrEvent.Commit && e.text.contains("سند")) }
            while (!hasFa() && System.currentTimeMillis() < deadline) delay(10)
            assertTrue("fa partial before switch", hasFa())
            // invalid targets keep the session alive
            try { session.switchLanguage(Language.AUTO); fail() } catch (e: TinyAsrException.InvalidInput) { assertTrue(e.message!!.contains("AUTO")) }
            try { session.switchLanguage(Language.of("xx")); fail() } catch (e: TinyAsrException.UnsupportedLanguage) {}
            // valid switch: en (same pack? en-ru-uk is a different pack from fa -> model load happens)
            val switched = withTimeout(30_000) { session.switchLanguage(Language.ENGLISH) }
            assertEquals("en", switched!!.code)
            assertEquals("en", session.language.value!!.code)
            assertTrue(events.any { it is AsrEvent.LanguageChanged && it.language.code == "en" })
            // switch back to fa and feed English audio? feed en clip and expect English words
            capture!!.feed(enSamples)
            val deadline2 = System.currentTimeMillis() + 30_000
            fun hasEn() = events.any { e -> (e is AsrEvent.Partial && e.text.lowercase().contains("communication")) || (e is AsrEvent.Commit && e.text.lowercase().contains("communication")) }
            while (!hasEn() && System.currentTimeMillis() < deadline2) delay(10)
            assertTrue("en text after switch: " + events.takeLast(8), hasEn())
            // no-op same-language switch returns current info
            assertEquals("en", withTimeout(10_000) { session.switchLanguage(Language.ENGLISH) }!!.code)
            session.stop()
            withTimeout(30_000) { collector.join() }
            val completed = events.filterIsInstance<AsrEvent.Completed>().single()
            assertEquals("en", completed.result.language.code)
            assertTrue(completed.result.text.contains("سند"))
            assertTrue(completed.result.text.lowercase().contains("communication"))
            assertTrue(events.none { it is AsrEvent.Error })
            engine.close()
        } finally { h.close() }
    }

    @Test fun powerModeDslAndConfigValidation() {
        val b = TinyAsrConfigBuilder().apply {
            powerMode = PowerMode.LowPower
            ambiguityPolicy = AmbiguityPolicy.PreferDefault
        }.build()
        assertEquals(PowerMode.LowPower, b.powerMode)
        assertEquals(AmbiguityPolicy.PreferDefault, b.ambiguityPolicy)
        val b2 = TinyAsrConfigBuilder().apply { powerMode = PowerMode.LowPower; lowCpuMode = true; threads = Threading.Fixed(2) }.build()
        assertEquals(PowerMode.LowPower, b2.powerMode)
        assertTrue(b2.lowCpuMode)
        assertEquals(Threading.Fixed(2), b2.threads)
        val ex = TinyAsrException.AmbiguousModel("fa", listOf(TinyAsrException.ModelCandidate("fa", "fa", "Persian"), TinyAsrException.ModelCandidate("en-fa", "fa", "Persian")))
        assertEquals("AMBIGUOUS_MODEL", ex.code)
        assertTrue(ex.message!!.contains("en-fa"))
        assertNotNull(CatalogParser.loadEmbedded())
    }
}
