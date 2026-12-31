package com.tinyasr.android

import com.sun.net.httpserver.HttpServer
import com.tinyasr.android.internal.CatalogParser
import com.tinyasr.android.internal.EngineCoordinator
import com.tinyasr.android.internal.EngineDeps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream

class ApiErgonomicsAndSourcesTest {
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun gzip(b: ByteArray) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()

    @Test fun idiomaticDslBuildsConfig() {
        val dir = File("/tmp/models")
        val modelFile = File("/tmp/fa.tzf")
        val b = TinyAsrConfigBuilder().apply {
            language = Language.PERSIAN
            beamWidth = 2
            paragraphing = false
            modelDirectory = dir
            offline = true
            model("fa", modelFile)
            contextHints = ContextHints(title = "Chat", caption = "Video", description = "Bio", phrases = listOf("TinyASR", "سلام", "دنیا"), boost = 1.5f)
            lowCpuMode = true
            threads = Threading.Fixed(2)
            audioConfig = AudioConfig(sampleRate = 8000, chunkMillis = 40, audioSource = AudioSource.MIC)
            recognitionMode = RecognitionMode.Accurate
            powerMode = PowerMode.Balanced
            ambiguityPolicy = AmbiguityPolicy.PreferDefault
        }
        val c = b.build()
        assertEquals(Language.PERSIAN, c.language)
        assertEquals(2, c.beamWidth)
        assertFalse(c.paragraphing)
        assertEquals(dir, c.modelDirectory)
        assertFalse(c.networkAllowed)
        assertEquals(modelFile, c.modelFiles["fa"])
        assertEquals("Chat", c.contextHints.title)
        assertEquals(listOf("TinyASR", "سلام", "دنیا"), c.contextHints.phrases)
        assertEquals(1.5f, c.contextHints.boost, 0f)
        assertTrue(c.lowCpuMode)
        assertEquals(Threading.Fixed(2), c.threads)
        assertEquals(8000, c.audioConfig.sampleRate)
        assertEquals(40, c.audioConfig.chunkMillis)
        assertEquals(AudioSource.MIC, c.audioConfig.audioSource)
        assertEquals(RecognitionMode.Accurate, c.recognitionMode)
        assertEquals(PowerMode.Balanced, c.powerMode)
        assertEquals(AmbiguityPolicy.PreferDefault, c.ambiguityPolicy)
        // defaults: paragraphing on, balanced mode, ambiguity error
        val defaults = TinyAsrConfigBuilder().build()
        assertTrue(defaults.paragraphing)
        assertEquals(RecognitionMode.Balanced, defaults.recognitionMode)
        assertEquals(PowerMode.Automatic, defaults.powerMode)
        assertEquals(AmbiguityPolicy.Error, defaults.ambiguityPolicy)
        assertTrue(defaults.networkAllowed)
        // inline online/offline toggles
        val online = TinyAsrConfigBuilder().apply { offline = true; downloadBaseUrl = "https://x/" }.build()
        assertFalse(online.networkAllowed); assertEquals("https://x/", online.downloadBaseUrl)
        TinyAsrConfigBuilder().apply { offline = false }.build().let { assertTrue(it.networkAllowed) }
    }

    @Test fun modelFileInfersAssetIdsAndRejectsUnknown() {
        val b = TinyAsrConfigBuilder()
        b.model(File("fa.tzf"))
        b.model(File("en-fa.tzf.gz"))
        b.model(File("silero_vad.onnx"))
        b.model(File("tinylid.bin"))
        b.model(File("tinypar.tpar"))
        val files = b.build().modelFiles
        assertEquals(setOf("fa", "en-fa", "vad", "tinylid", "tinypar"), files.keys)
        try { TinyAsrConfigBuilder().model(File("mystery.bin")); fail() } catch (e: TinyAsrException.InvalidInput) { assertTrue(e.message!!.contains("mystery.bin")) }
    }

    @Test fun languageErgonomicsAndErrors() {
        assertEquals(Language.PERSIAN, Language("fa"))
        assertEquals(Language("fa"), Language.of(" fa "))
        assertTrue(Language.AUTO.isAuto)
        assertFalse(Language.PERSIAN.isAuto)
    }

    @Test fun bundledAssetsAreUsedOfflineBeforeDownload() = runTest {
        val dir = newTempDir("tinyasr-bundled")
        try {
            val raw = ByteArray(700) { (it % 199).toByte() }
            val gz = gzip(raw)
            val asset = AssetDescriptor("p1", "p1.tzf", "p1.tzf.gz", gz.size.toLong(), raw.size.toLong(), sha(gz), sha(raw))
            val catalog = TinyAsrCatalog(
                UpstreamInfo("r", "rev", "m", "mrev", "https://example.invalid/", "Apache-2.0"),
                listOf(ModelPack("p1", "p1.tzf", "p1.tzf.gz", "TZF7", "zapformer", 320, 1, listOf("xx"), gz.size.toLong(), raw.size.toLong(), sha(gz), sha(raw), 0.5f, 0.35f)),
                listOf(LanguageInfo("xx", "xx", "xx", "Latn", "Test", "Test", "p1", true, false, WordUnits.WORD, "", ".")),
                Components(
                    ComponentAsset("vad", "vad.onnx", "vad.onnx.gz", "vad", 1, 1, "a", "b"),
                    ComponentAsset("tinylid", "tinylid.bin", "tinylid.bin.gz", "lid", 1, 1, "a", "b"),
                    ComponentAsset("tinypar", "tinypar.tpar", "tinypar.tpar.gz", "para", 1, 1, "a", "b"),
                    LidCatalogInfo(1, 80, 384, 6, 4, 1, listOf("xx"), mapOf("xx" to "xx"), listOf("xx"), emptyList()),
                ),
            )
            val opened = ArrayList<String>()
            val opener: (String) -> java.io.InputStream = { path ->
                opened.add(path)
                if (path == "models/p1.tzf.gz") java.io.ByteArrayInputStream(gz) else throw FileNotFoundException(path)
            }
            val mm = com.tinyasr.android.internal.model.DefaultModelManager(catalog, dir, "https://example.invalid/", false,
                com.tinyasr.android.internal.model.Downloader(1000, 1000), opener, { Long.MAX_VALUE }, Dispatchers.IO)
            val events = ArrayList<DownloadProgress>()
            val inst = mm.ensurePack("p1") { events.add(it) }
            assertArrayEquals(raw, File(inst.path).readBytes())
            assertEquals(listOf("models/p1.tzf.gz"), opened)
            assertEquals(DownloadPhase.DONE, events.last().phase)
            assertTrue(events.any { it.phase == DownloadPhase.DOWNLOADING })
            // unknown bundled asset still offline-missing
            try { mm.ensureComponent("vad"); fail() } catch (e: TinyAsrException.ModelMissing) { assertEquals("vad", e.assetId) }
            // corrupt bundled asset is rejected
            val badOpener: (String) -> java.io.InputStream = { java.io.ByteArrayInputStream(gzip("wrong".toByteArray())) }
            val dir2 = File(dir, "bad"); dir2.mkdirs()
            val mm2 = com.tinyasr.android.internal.model.DefaultModelManager(catalog, dir2, "https://example.invalid/", false,
                com.tinyasr.android.internal.model.Downloader(1000, 1000), badOpener, { Long.MAX_VALUE }, Dispatchers.IO)
            try { mm2.ensurePack("p1"); fail() } catch (e: TinyAsrException.CorruptAsset) { assertEquals("p1", e.assetId) }
            // opener throwing generic IOException is treated as absent -> offline ModelMissing
            val ioOpener: (String) -> java.io.InputStream = { throw IOException("io") }
            val mm3 = com.tinyasr.android.internal.model.DefaultModelManager(catalog, File(dir, "io").apply { mkdirs() }, "https://example.invalid/", false,
                com.tinyasr.android.internal.model.Downloader(1000, 1000), ioOpener, { Long.MAX_VALUE }, Dispatchers.IO)
            try { mm3.ensurePack("p1"); fail() } catch (e: TinyAsrException.ModelMissing) {}
        } finally { dir.deleteRecursively() }
    }


    @Test fun rawBundledAssetsAreVerifiedAndInstalled() = runTest {
        val dir = newTempDir("tinyasr-bundled-raw")
        try {
            val raw = ByteArray(700) { (it % 199).toByte() }
            val gz = gzip(raw)
            val asset = AssetDescriptor("p1", "p1.tzf", "p1.tzf.gz", gz.size.toLong(), raw.size.toLong(), sha(gz), sha(raw))
            val catalog = TinyAsrCatalog(
                UpstreamInfo("r", "rev", "m", "mrev", "https://example.invalid/", "Apache-2.0"),
                listOf(ModelPack("p1", "p1.tzf", "p1.tzf.gz", "TZF7", "zapformer", 320, 1, listOf("xx"), gz.size.toLong(), raw.size.toLong(), sha(gz), sha(raw), 0.5f, 0.35f)),
                listOf(LanguageInfo("xx", "xx", "xx", "Latn", "Test", "Test", "p1", true, false, WordUnits.WORD, "", ".")),
                Components(
                    ComponentAsset("vad", "vad.onnx", "vad.onnx.gz", "vad", 1, 1, "a", "b"),
                    ComponentAsset("tinylid", "tinylid.bin", "tinylid.bin.gz", "lid", 1, 1, "a", "b"),
                    ComponentAsset("tinypar", "tinypar.tpar", "tinypar.tpar.gz", "para", 1, 1, "a", "b"),
                    LidCatalogInfo(1, 80, 384, 6, 4, 1, listOf("xx"), mapOf("xx" to "xx"), listOf("xx"), emptyList()),
                ),
            )
            val rawOpener: (String) -> java.io.InputStream = { path ->
                if (path == "models/p1.tzf") java.io.ByteArrayInputStream(raw) else throw FileNotFoundException(path)
            }
            val mm = com.tinyasr.android.internal.model.DefaultModelManager(catalog, dir, "https://example.invalid/", false,
                com.tinyasr.android.internal.model.Downloader(1000, 1000), rawOpener, { Long.MAX_VALUE }, Dispatchers.IO)
            val events = ArrayList<DownloadProgress>()
            val inst = mm.ensurePack("p1") { events.add(it) }
            assertArrayEquals(raw, File(inst.path).readBytes())
            assertEquals(DownloadPhase.DONE, events.last().phase)
            // corrupt raw bundled asset
            val dir2 = File(dir, "bad"); dir2.mkdirs()
            val badOpener: (String) -> java.io.InputStream = { path ->
                if (path == "models/p1.tzf") java.io.ByteArrayInputStream(ByteArray(raw.size)) else throw FileNotFoundException(path)
            }
            val mm2 = com.tinyasr.android.internal.model.DefaultModelManager(catalog, dir2, "https://example.invalid/", false,
                com.tinyasr.android.internal.model.Downloader(1000, 1000), badOpener, { Long.MAX_VALUE }, Dispatchers.IO)
            try { mm2.ensurePack("p1"); fail() } catch (e: TinyAsrException.CorruptAsset) { assertTrue(e.message!!.contains("sha256")) }
            assertFalse(File(dir2, "p1.tzf").exists())
            // oversized raw bundled asset
            val dir3 = File(dir, "big"); dir3.mkdirs()
            val bigOpener: (String) -> java.io.InputStream = { path ->
                if (path == "models/p1.tzf") java.io.ByteArrayInputStream(ByteArray(raw.size + 5)) else throw FileNotFoundException(path)
            }
            val mm3 = com.tinyasr.android.internal.model.DefaultModelManager(catalog, dir3, "https://example.invalid/", false,
                com.tinyasr.android.internal.model.Downloader(1000, 1000), bigOpener, { Long.MAX_VALUE }, Dispatchers.IO)
            try { mm3.ensurePack("p1"); fail() } catch (e: TinyAsrException.CorruptAsset) { assertTrue(e.message!!.contains("exceeds")) }
        } finally { dir.deleteRecursively() }
    }

    @Test fun installFromUrlVerifiesAndRespectsNetworkMode() = runTest {
        val dir = newTempDir("tinyasr-url")
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val raw = ByteArray(600) { it.toByte() }
        val gz = gzip(raw)
        var requests = 0
        server.createContext("/") { ex ->
            requests++
            if (ex.requestURI.path == "/custom/asset.gz") {
                ex.sendResponseHeaders(200, gz.size.toLong()); ex.responseBody.use { it.write(gz) }
            } else { ex.sendResponseHeaders(404, -1); ex.close() }
        }
        server.start()
        try {
            val catalog = CatalogParser.loadEmbedded()
            val real = catalog.asset("tinypar")!!
            // Use tinypar's real catalog metadata with a server that serves tinypar's real gz? Not available offline;
            // instead build a tiny catalog with our fake asset.
            val asset = AssetDescriptor("p1", "p1.tzf", "p1.tzf.gz", gz.size.toLong(), raw.size.toLong(), sha(gz), sha(raw))
            val cat = TinyAsrCatalog(
                UpstreamInfo("r", "rev", "m", "mrev", "https://example.invalid/", "Apache-2.0"),
                listOf(ModelPack("p1", "p1.tzf", "p1.tzf.gz", "TZF7", "zapformer", 320, 1, listOf("xx"), gz.size.toLong(), raw.size.toLong(), sha(gz), sha(raw), 0.5f, 0.35f)),
                listOf(LanguageInfo("xx", "xx", "xx", "Latn", "Test", "Test", "p1", true, false, WordUnits.WORD, "", ".")),
                Components(
                    ComponentAsset("vad", "vad.onnx", "vad.onnx.gz", "vad", 1, 1, "a", "b"),
                    ComponentAsset("tinylid", "tinylid.bin", "tinylid.bin.gz", "lid", 1, 1, "a", "b"),
                    ComponentAsset("tinypar", "tinypar.tpar", "tinypar.tpar.gz", "para", 1, 1, "a", "b"),
                    LidCatalogInfo(1, 80, 384, 6, 4, 1, listOf("xx"), mapOf("xx" to "xx"), listOf("xx"), emptyList()),
                ),
            )
            fun mgr(network: Boolean = true) = com.tinyasr.android.internal.model.DefaultModelManager(cat, dir, "https://example.invalid/", network,
                com.tinyasr.android.internal.model.Downloader(2000, 4000), null, { Long.MAX_VALUE }, Dispatchers.IO)
            val base = "http://127.0.0.1:${server.address.port}"
            val m = mgr()
            val events = ArrayList<DownloadProgress>()
            val inst = m.installFromUrl("p1", "$base/custom/asset.gz") { events.add(it) }
            assertArrayEquals(raw, File(inst.path).readBytes())
            assertEquals(1, requests)
            assertEquals(DownloadPhase.DONE, events.last().phase)
            // installed: idempotent, no new request
            assertNotNull(m.installFromUrl("p1", "$base/custom/asset.gz"))
            assertEquals(1, requests)
            // offline manager refuses explicit URL
            try { mgr(network = false).delete("p1"); mgr(network = false).installFromUrl("p1", "$base/custom/asset.gz"); fail() } catch (e: TinyAsrException.ModelMissing) {}
            // HTTP 404 -> ModelDownload
            m.delete("p1")
            try { m.installFromUrl("p1", "$base/missing.gz"); fail() } catch (e: TinyAsrException.ModelDownload) { assertTrue(e.message!!.contains("404")) }
            // insecure URL rejected
            try { m.installFromUrl("p1", "http://example.com/asset.gz"); fail() } catch (e: TinyAsrException.ModelDownload) { assertTrue(e.message!!.contains("insecure")) }
            try { m.installFromUrl("unknown", "$base/custom/asset.gz"); fail() } catch (e: TinyAsrException.InvalidInput) {}
            assertEquals(real.id, catalog.asset(real.id)!!.id)
        } finally { server.stop(0); dir.deleteRecursively() }
    }

    @Test fun engineAcceptsModelFileOverridesWithoutManager() = runTest {
        val h = TestHarness(newTempDir("tinyasr-overrides"))
        try {
            val fa = TestAssets.requireModel("fa.tzf")
            val vad = TestAssets.requireModel("silero_vad.onnx")
            val para = TestAssets.requireModel("tinypar.tpar")
            val config = TinyAsrConfig(
                language = Language.PERSIAN,
                networkAllowed = false,
                modelFiles = mapOf("fa" to fa, "vad" to vad, "tinypar" to para),
            )
            val engine = h.engine(config)
            engine.prepare()
            assertTrue(engine.isPrepared)
            val res = engine.transcribe(TestAssets.sample("fa").wav)
            assertTrue(res.text.contains("سند"))
            // missing override file -> ModelMissing
            val badCfg = config.copy(modelFiles = config.modelFiles + ("vad" to File("/nonexistent/vad.onnx")))
            val bad = h.engine(badCfg)
            try { bad.prepare(); fail() } catch (e: TinyAsrException.ModelMissing) { assertEquals("vad", e.assetId) }
            bad.close()
            engine.close()
        } finally { h.close() }
    }
}
