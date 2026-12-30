package com.tinyasr.android

import com.sun.net.httpserver.HttpServer
import com.tinyasr.android.internal.*
import com.tinyasr.android.internal.audio.WavDecoder
import com.tinyasr.android.internal.model.*
import com.tinyasr.android.internal.pipeline.FilePipeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream

class CoverageExtrasTest {
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun gzip(b: ByteArray) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()

    @Test fun languageConstantsBuilderAndConfigValidation() {
        val all = listOf(Language.AUTO, Language.ENGLISH, Language.PERSIAN, Language.ARABIC, Language.CHINESE, Language.JAPANESE,
            Language.GERMAN, Language.FRENCH, Language.HINDI, Language.RUSSIAN, Language.SPANISH, Language.KOREAN, Language.TURKISH,
            Language.HEBREW, Language.BENGALI, Language.URDU)
        assertEquals(16, all.distinct().size)
        assertTrue(all.all { it.code.isNotEmpty() })
        val dir = File("/tmp/x")
        val c = TinyAsrConfigBuilder().apply {
            language = Language.PERSIAN; packId = "fa"; beamWidth = 2; lowCpuMode = true; paragraphing = false
            threads = Threading.Fixed(2); modelDirectory = dir; downloadBaseUrl = "https://example.com/"
            contextHints = ContextHints(title = "t"); networkAllowed = false; audioConfig = AudioConfig(sampleRate = 16000, chunkMillis = 40)
        }.build()
        assertEquals(Language.PERSIAN, c.language); assertEquals("fa", c.packId); assertEquals(2, c.beamWidth); assertTrue(c.lowCpuMode)
        assertFalse(c.paragraphing); assertEquals(Threading.Fixed(2), c.threads); assertEquals(dir, c.modelDirectory)
        assertEquals("https://example.com/", c.downloadBaseUrl); assertEquals("t", c.contextHints.title); assertFalse(c.networkAllowed)
        assertEquals(40, c.audioConfig.chunkMillis)
        validateConfig(c)
        try { validateConfig(TinyAsrConfig(threads = Threading.Fixed(-1))); fail() } catch (e: TinyAsrException.InvalidInput) {}
    }

    @Test fun exceptionHierarchyCodes() {
        val list = listOf<TinyAsrException>(
            TinyAsrException.NativeLoad("m", null), TinyAsrException.UnsupportedAbi(listOf("mips")),
            TinyAsrException.UnsupportedLanguage("xx"), TinyAsrException.UnsupportedDetectedLanguage("ca", 0.9f),
            TinyAsrException.NoSpeechDetected(), TinyAsrException.ModelMissing("fa"), TinyAsrException.ModelDownload("fa", "m", null),
            TinyAsrException.CorruptAsset("fa", "r"), TinyAsrException.ModelIncompatible("r"), TinyAsrException.AudioDecode("m", null),
            TinyAsrException.InvalidInput("m"), TinyAsrException.PermissionRequired(), TinyAsrException.InsufficientStorage(10, 2),
            TinyAsrException.Inference("m"), TinyAsrException.EngineClosed(), TinyAsrException.Busy("op"),
        )
        val codes = list.map { it.code }
        assertEquals(codes.size, codes.distinct().size)
        assertTrue(list.all { it.message!!.isNotEmpty() })
        assertTrue(TinyAsrException.InsufficientStorage(10, 2).message!!.contains("10"))
    }

    @Test fun floatBufferEdges() {
        val b = FloatBuffer(6)
        assertEquals(6, b.capacity)
        assertTrue(b.isEmpty())
        assertEquals(3, b.append(floatArrayOf(1f, 2f, 3f), 0, 3))
        assertEquals(3, b.append(floatArrayOf(4f, 5f, 6f, 7f), 0, 4))
        assertArrayEquals(floatArrayOf(1f, 2f, 3f, 4f, 5f, 6f), b.toArray(), 0f)
        assertEquals(0, b.append(floatArrayOf(9f), 0, 1))
        b.appendDropOldest(floatArrayOf(7f, 8f), 0, 2)
        assertArrayEquals(floatArrayOf(3f, 4f, 5f, 6f, 7f, 8f), b.toArray(), 0f)
        b.appendDropOldest(floatArrayOf(1f, 2f, 3f, 4f, 5f, 6f, 7f, 8f), 0, 8)
        assertArrayEquals(floatArrayOf(3f, 4f, 5f, 6f, 7f, 8f), b.toArray(), 0f)
        b.appendDropOldest(floatArrayOf(9f), 0, 0)
        b.clear(); assertTrue(b.isEmpty())
        val big = FloatBuffer(2); big.appendDropOldest(floatArrayOf(1f, 2f, 3f, 4f), 0, 4); assertArrayEquals(floatArrayOf(3f, 4f), big.toArray(), 0f)
        val grow = FloatBuffer(5000); assertEquals(5000, grow.append(FloatArray(5000) { it.toFloat() }, 0, 5000))
    }

    @Test fun nativeWorkerLifecycle() = runBlocking {
        val w = NativeWorker()
        assertEquals(42, w.run { 40 + 2 })
        assertEquals(7, w.call { 3 + 4 })
        val name = w.call { Thread.currentThread().name }
        assertEquals("tinyasr-native", name)
        try { w.call { throw IllegalStateException("boom") }; fail() } catch (e: IllegalStateException) { assertEquals("boom", e.message) }
        try { w.call { throw Error("err") }; fail() } catch (e: RuntimeException) { assertTrue(e.cause is Error) }
        w.submit { }
        w.close(); w.close()
        w.submit { } // ignored after close
        assertNotNull(w)
    }

    @Test fun jsonMoreEdges() {
        assertEquals(1000.0, Json.parse("1e3").asDouble(), 0.0)
        assertEquals(0.01, Json.parse("1E-2").asDouble(), 0.0)
        assertEquals(0, Json.parse("0").asInt())
        assertEquals(-5, Json.parse("-5").asInt())
        for (bad in listOf("[", "\"\\", "{\"a\"}", "{\"a\":1 \"b\":2}", "[-]", "nul", "fals", "1e", "1e+", "-", "\"\\u123\"", "\"\\u123g\"", "\"\\q\"", "\"a\nb\"")) {
            try { Json.parse(bad); fail("parsed $bad") } catch (e: JsonParseException) { assertTrue(e.message!!.isNotEmpty()) }
        }
        val obj = Json.parse("""{"n":1,"s":"x","b":true}""").asObject()
        assertEquals("x", obj.string("s")); assertEquals(1, obj.int("n")); assertTrue(obj.bool("b"))
        assertEquals("x", obj.optString("s")); assertNull(obj.optString("missing"))
        try { obj.optString("n"); fail() } catch (e: JsonParseException) {}
        try { obj.optBool("n"); fail() } catch (e: JsonParseException) {}
        assertTrue(Json.parse("null") is JsonNull)
    }

    @Test fun wavEdgesAndSlowStream() {
        fun wavStream(data: ByteArray, extra: ByteArray = ByteArray(0)): ByteArray {
            val out = ByteArrayOutputStream()
            fun u32(v: Int) { for (i in 0 until 4) out.write((v shr (8 * i)) and 0xff) }
            out.write("RIFF".toByteArray()); u32(0); out.write("WAVE".toByteArray())
            out.write("fmt ".toByteArray()); u32(16 + extra.size); out.write(byteArrayOf(1, 0, 1, 0, 0x80.toByte(), 0x3e, 0, 0, 0, 0x7d.toByte(), 0, 0, 2, 0, 16, 0)); out.write(extra)
            out.write("data".toByteArray()); u32(data.size); out.write(data)
            return out.toByteArray()
        }
        val data = ByteArray(6400) { (it % 127).toByte() }
        val bytes = wavStream(data)
        // slow stream returning 1 byte at a time exercises readFully/skipFully loops
        val slow = object : InputStream() {
            var p = 0
            override fun read(): Int = if (p < bytes.size) bytes[p++].toInt() and 0xff else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (p >= bytes.size) return -1
                b[off] = bytes[p++]; return 1
            }
        }
        val d = WavDecoder.openStream(slow)
        var total = 0
        while (true) { val c = d.read() ?: break; total += c.samples.size }
        assertEquals(3200, total)
        d.close()
        // data before fmt
        val bad = ByteArrayOutputStream().apply { write("RIFF".toByteArray()); write(ByteArray(4)); write("WAVE".toByteArray()); write("data".toByteArray()); write(ByteArray(4)) }.toByteArray()
        try { WavDecoder.open(ByteArrayInputStream(bad)); fail() } catch (e: TinyAsrException.AudioDecode) { assertTrue(e.message!!.contains("before fmt")) }
        // bad channel count, rate 0, huge fmt, truncated chunk
        fun expectErr(tag: String, bytes: ByteArray) { try { WavDecoder.open(ByteArrayInputStream(bytes)); fail(tag) } catch (e: TinyAsrException.AudioDecode) {} }
        fun fmtWav(tag: Int, ch: Int, rate: Int, bits: Int, size: Int = 16, body: ByteArray = ByteArray(maxOf(0, size))): ByteArray {
            val o = ByteArrayOutputStream(); fun u32(v: Int) { for (i in 0 until 4) o.write((v shr (8 * i)) and 0xff) }
            o.write("RIFF".toByteArray()); u32(0); o.write("WAVE".toByteArray())
            o.write("fmt ".toByteArray()); u32(size); o.write(body.copyOf(size)) // zero body mostly; patch fields if size>=16
            return o.toByteArray()
        }
        // direct minimal valid-ish headers with field patches
        fun wavFields(fmtTag: Int = 1, ch: Int = 1, rate: Int = 16000, bits: Int = 16, fmtSize: Int = 16, dataSize: Int = 0): ByteArray {
            val o = ByteArrayOutputStream(); fun u16(v: Int){o.write(v and 255); o.write((v shr 8) and 255)}; fun u32(v: Int){for(i in 0 until 4) o.write((v shr (8*i)) and 255)}
            o.write("RIFF".toByteArray()); u32(0); o.write("WAVE".toByteArray())
            o.write("fmt ".toByteArray()); u32(fmtSize); u16(fmtTag); u16(ch); u32(rate); u32(rate*ch*2); u16(ch*2); u16(bits); repeat((fmtSize-16).coerceAtLeast(0)) { o.write(0) }
            o.write("data".toByteArray()); u32(dataSize)
            return o.toByteArray()
        }
        expectErr("channels", wavFields(ch = 0))
        expectErr("rate", wavFields(rate = 0))
        expectErr("fmt size", wavFields(fmtSize = 5000))
        expectErr("fmt small", wavFields(fmtSize = 8))
        expectErr("tag", wavFields(fmtTag = 2))
        // extensible but too short
        expectErr("ext short", wavFields(fmtTag = 0xFFFE, fmtSize = 16))
        // truncated fmt body
        val truncFmt = wavFields(fmtSize = 16).copyOfRange(0, 24)
        expectErr("trunc fmt", truncFmt)
        // truncated chunk id header
        val truncChunk = ByteArrayOutputStream().apply { write("RIFF".toByteArray()); write(ByteArray(4)); write("WAVE".toByteArray()); write("LIS".toByteArray()) }.toByteArray()
        expectErr("trunc chunk", truncChunk)
        // header only (missing data)
        val noData = ByteArrayOutputStream().apply { write("RIFF".toByteArray()); write(ByteArray(4)); write("WAVE".toByteArray()) }.toByteArray()
        expectErr("no data", noData)
        // odd-sized junk chunk is skipped (with pad byte)
        val junk = ByteArrayOutputStream().apply {
            write("RIFF".toByteArray()); write(ByteArray(4)); write("WAVE".toByteArray())
            write("JUNK".toByteArray()); write(byteArrayOf(9, 0, 0, 0)); write(ByteArray(10)) // size 9 odd + pad byte
            write("fmt ".toByteArray()); write(byteArrayOf(16,0,0,0, 1,0, 1,0, 0x80.toByte(),0x3e,0,0, 0,0x7d,0,0, 2,0, 16,0))
            write("data".toByteArray()); write(byteArrayOf(4,0,0,0, 1,0, 2,0))
        }.toByteArray()
        val jd = WavDecoder.open(ByteArrayInputStream(junk))
        assertEquals(2, jd.read()!!.samples.size)
        jd.close()
        // float 64 extensible + data truncated mid-frame
        val f64 = ByteArrayOutputStream().apply {
            write("RIFF".toByteArray()); write(ByteArray(4)); write("WAVE".toByteArray())
            write("fmt ".toByteArray()); write(byteArrayOf(16,0,0,0, 3,0, 1,0, 0x80.toByte(),0x3e,0,0, 0,0,0,0, 8,0, 64,0))
            write("data".toByteArray()); write(byteArrayOf(5,0,0,0, 1,2,3))
        }.toByteArray()
        val fd = WavDecoder.open(ByteArrayInputStream(f64))
        assertNull(fd.read()); fd.close()
    }

    @Test fun installerExtraBranches() {
        val dir = newTempDir("tinyasr-installer-extra")
        try {
            val raw = ByteArray(1000) { (it % 200).toByte() }
            val gz = gzip(raw)
            val catalog = CatalogParser.loadEmbedded()
            val store = ModelStore(dir, catalog)
            val installer = ModelInstaller(store)
            val real = catalog.asset("tinypar")!!
            val asset = AssetDescriptor("tinypar", "t.tpar", "t.tpar.gz", gz.size.toLong(), raw.size.toLong(), sha(gz), sha(raw))
            // missing part
            try { installer.verifyAndInstall(asset, store.partFile(asset)); fail() } catch (e: TinyAsrException.CorruptAsset) { assertTrue(e.message!!.contains("missing")) }
            // exceeds expected raw size
            val part = store.partFile(asset).apply { parentFile.mkdirs(); writeBytes(gz) }
            val small = asset.copy(rawBytes = 100)
            try { installer.verifyAndInstall(small, part); fail() } catch (e: TinyAsrException.CorruptAsset) { assertTrue(e.message!!.contains("exceeds")) }
            // raw size mismatch
            val wrongSize = asset.copy(rawBytes = 2000)
            try { installer.verifyAndInstall(wrongSize, part); fail() } catch (e: TinyAsrException.CorruptAsset) { assertTrue(e.message!!.contains("size mismatch")) }
            // invalid meta JSON is ignored
            store.metaFile(real).writeText("not json")
            assertNull(store.readMeta(real))
            assertFalse(store.isInstalled(real))
            assertFalse(store.verifyDeep(real))
            store.metaFile(real).delete()
            assertTrue(store.clearAll())
        } finally { dir.deleteRecursively() }
    }

    @Test fun downloaderProtocolEdges() = runTest {
        val raw = ByteArray(500) { it.toByte() }
        val gz = gzip(raw)
        val asset = AssetDescriptor("p", "p", "p.gz", gz.size.toLong(), raw.size.toLong(), sha(gz), sha(raw))
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var mode = "redirect"
        val dir = newTempDir("tinyasr-dl-extra")
        try {
            server.createContext("/") { ex ->
                val path = ex.requestURI.path
                when (mode) {
                    "redirect" -> if (path == "/p.gz") { ex.responseHeaders.add("Location", "/final.gz"); ex.sendResponseHeaders(302, -1); ex.close() }
                        else { ex.sendResponseHeaders(200, gz.size.toLong()); ex.responseBody.use { it.write(gz) } }
                    "loop" -> { ex.responseHeaders.add("Location", "/p.gz"); ex.sendResponseHeaders(302, -1); ex.close() }
                    "insecure" -> { ex.responseHeaders.add("Location", "http://example.com/p.gz"); ex.sendResponseHeaders(302, -1); ex.close() }
                    "badrange" -> {
                        val r = ex.requestHeaders.getFirst("Range")
                        if (r != null) { ex.responseHeaders.add("Content-Range", "bytes 9999-10000/10001"); ex.sendResponseHeaders(206, 2); ex.responseBody.use { it.write(byteArrayOf(1, 2)) } }
                        else { ex.sendResponseHeaders(200, gz.size.toLong()); ex.responseBody.use { it.write(gz) } }
                    }
                    "noloc" -> { ex.sendResponseHeaders(302, -1); ex.close() }
                    "416" -> {
                        val r = ex.requestHeaders.getFirst("Range")
                        if (r != null) { ex.sendResponseHeaders(416, -1); ex.close() }
                        else { ex.sendResponseHeaders(200, gz.size.toLong()); ex.responseBody.use { it.write(gz) } }
                    }
                    "416always" -> { ex.sendResponseHeaders(416, -1); ex.close() }
                    "huge" -> { val big = gz + ByteArray(100); ex.sendResponseHeaders(200, big.size.toLong()); ex.responseBody.use { it.write(big) } }
                }
            }
            server.start()
            val base = "http://127.0.0.1:${server.address.port}/"
            val d = Downloader(2000, 4000)
            val part = File(dir, "p.gz.part")
            d.download(asset, base, part, { _, _ -> }, {})
            assertArrayEquals(gz, part.readBytes())
            mode = "loop"
            try { d.download(asset, base, part, { _, _ -> }, {}); fail() } catch (e: DownloadException) { assertTrue(e.message!!.contains("too many redirects")) }
            mode = "noloc"
            try { d.download(asset, base, part, { _, _ -> }, {}); fail() } catch (e: DownloadException) { assertTrue(e.message!!.contains("redirect without Location")) }
            mode = "insecure"
            try { d.download(asset, base, part, { _, _ -> }, {}); fail() } catch (e: DownloadException) { assertTrue(e.message!!.contains("insecure redirect")) }
            mode = "badrange"
            part.writeBytes(gz.copyOfRange(0, 10))
            d.download(asset, base, part, { _, _ -> }, {})
            assertArrayEquals(gz, part.readBytes())
            mode = "416always"
            part.writeBytes(gz.copyOfRange(0, 10))
            try { d.download(asset, base, part, { _, _ -> }, {}); fail() } catch (e: DownloadException) { assertTrue(e.message!!.contains("416")) }
            mode = "416"
            part.writeBytes(gz.copyOfRange(0, 10))
            d.download(asset, base, part, { _, _ -> }, {})
            assertArrayEquals(gz, part.readBytes())
            mode = "huge"
            try { d.download(asset, base, part, { _, _ -> }, {}); fail() } catch (e: DownloadException) { assertTrue(e.message!!.contains("exceeds")) }
            try { d.download(asset, "not a url", part, { _, _ -> }, {}); fail() } catch (e: DownloadException) { assertTrue(e.message!!.contains("bad URL") || e.message!!.contains("unknown protocol")) }
            // cancellation check
            mode = "redirect"
            try { d.download(asset, base, part, { _, _ -> }, { throw kotlinx.coroutines.CancellationException("c") }); fail() } catch (e: kotlinx.coroutines.CancellationException) {}
            server.stop(0)
            // not HTTP URL
            try { d.download(asset, "file:///tmp/", part, { _, _ -> }, {}); fail() } catch (e: DownloadException) { assertTrue(e.message!!.contains("not an HTTP URL") || e.message!!.contains("insecure URL")) }
        } finally { server.stop(0); dir.deleteRecursively() }
    }

    @Test fun engineModelIncompatibleMapping() = runTest {
        NativeLibraries.ensureLoaded()
        val dir = newTempDir("tinyasr-incompat")
        val garbage = File(dir, "garbage.tzf").apply { writeText("not a tinyasr model file") }
        val catalog = CatalogParser.loadEmbedded()
        val fake = object : ModelManager {
            override val catalog = catalog
            override val modelDirectory: File = dir
            override fun resolve(language: Language, packId: String?) = ModelResolution.Unsupported(language.code)
            override fun installed(assetId: String) = if (assetId == "fa" || assetId == "vad" || assetId == "tinypar") InstalledAsset(assetId, garbage.path, garbage.length(), "0") else null
            override fun installedPacks() = listOf("fa")
            override fun cacheSizeBytes() = garbage.length()
            override suspend fun ensurePack(packId: String, onProgress: (DownloadProgress) -> Unit) = installed(packId) ?: installed("fa")!!
            override suspend fun ensureComponent(componentId: String, onProgress: (DownloadProgress) -> Unit) = installed(componentId) ?: installed("fa")!!
            override suspend fun installFromFile(assetId: String, source: File, onProgress: (DownloadProgress) -> Unit) = installed(assetId) ?: installed("fa")!!
            override suspend fun installFromUrl(assetId: String, url: String, onProgress: (DownloadProgress) -> Unit) = installed(assetId) ?: installed("fa")!!
            override suspend fun installFromStream(assetId: String, input: InputStream, onProgress: (DownloadProgress) -> Unit) = installed(assetId) ?: installed("fa")!!
            override suspend fun installFromAssets(assetPath: String, onProgress: (DownloadProgress) -> Unit) = installed("vad")!!
            override fun delete(assetId: String) = false
            override fun deletePack(packId: String) = false
            override fun clearAll() = false
        }
        val deps = EngineDeps(TestAudioDecoder(), null, { true }, listOf("x86_64"), JniNativeBridge, Dispatchers.IO)
        val engine = EngineCoordinator(TinyAsrConfig(language = Language.PERSIAN, paragraphing = false), catalog, fake, deps)
        try { engine.prepare(); fail() } catch (e: TinyAsrException.ModelIncompatible) { assertTrue(e.message!!.contains("not a tinyasr model")) }
        engine.close()
        dir.deleteRecursively()
    }

    @Test fun storeMetaRoundTripAndDelete() {
        val dir = newTempDir("tinyasr-meta")
        try {
            val catalog = CatalogParser.loadEmbedded()
            val store = ModelStore(dir, catalog)
            val asset = catalog.asset("vad")!!
            store.finalFile(asset).writeBytes(ByteArray(asset.rawBytes.toInt()))
            store.writeMeta(asset)
            // size right but content wrong -> shallow installed true, deep false
            assertTrue(store.isInstalled(asset))
            assertFalse(store.verifyDeep(asset))
            assertNotNull(store.installed(asset))
            assertTrue(store.delete(asset))
            assertFalse(store.delete(asset))
            // dot-file temp meta leftover
            File(dir, asset.file + ".meta.tmp").writeText("x")
            assertTrue(store.delete(asset))
        } finally { dir.deleteRecursively() }
    }

    @Test fun filePipelineConstantsSanity() {
        assertTrue(FilePipeline.LID_MAX_SECONDS > FilePipeline.LID_FIRST_SECONDS)
        assertTrue(FilePipeline.MAX_LID_PREFIX_SAMPLES >= 60 * 16000)
        assertEquals("1", JsonNumber("1").raw)
    }
}
