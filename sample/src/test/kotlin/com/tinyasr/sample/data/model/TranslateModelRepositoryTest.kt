package com.tinyasr.sample.data.model

import com.sun.net.httpserver.HttpServer
import com.tinyasr.android.AssetDescriptor
import com.tinyasr.android.ComponentAsset
import com.tinyasr.android.Components
import com.tinyasr.android.Language
import com.tinyasr.android.LanguageInfo
import com.tinyasr.android.LidCatalogInfo
import com.tinyasr.android.ModelPack
import com.tinyasr.android.TinyAsrCatalog
import com.tinyasr.android.TinyTranslateCatalog
import com.tinyasr.android.TranslateLanguageInfo
import com.tinyasr.android.TranslateUpstreamInfo
import com.tinyasr.android.UpstreamInfo
import com.tinyasr.android.WordUnits
import com.tinyasr.sample.domain.DownloadPhase
import com.tinyasr.sample.domain.DownloadProgress
import com.tinyasr.sample.domain.ModelRepositoryException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream

class TranslateModelRepositoryTest {
    private lateinit var dir: File
    private lateinit var server: HttpServer
    private lateinit var raw: ByteArray
    private lateinit var gz: ByteArray
    private lateinit var asrCatalog: TinyAsrCatalog
    private lateinit var translateCatalog: TinyTranslateCatalog
    private val requests = ArrayList<String>()

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun gzip(b: ByteArray) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()

    private fun asset(id: String, file: String, base: String?): AssetDescriptor =
        AssetDescriptor(id, file, "$file.gz", gz.size.toLong(), raw.size.toLong(), sha(gz), sha(raw), base)

    @Before fun setUp() {
        dir = File.createTempFile("tinyasr-translate-repo", "").apply { delete(); mkdirs() }
        raw = ByteArray(2048) { (it % 251).toByte() }
        gz = gzip(raw)
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            requests.add(ex.requestURI.path)
            ex.sendResponseHeaders(200, gz.size.toLong())
            ex.responseBody.use { it.write(gz) }
        }
        server.start()
        val base = "http://127.0.0.1:${server.address.port}/"
        val pack = ModelPack("asr-xx", "asr.tzf", "asr.tzf.gz", "TZF7", "zapformer", 320, 1, listOf("asrxx"),
            gz.size.toLong(), raw.size.toLong(), sha(gz), sha(raw), 0.5f, 0.35f)
        val comp = { id: String, file: String -> ComponentAsset(id, file, "$file.gz", "test", gz.size.toLong(), raw.size.toLong(), sha(gz), sha(raw)) }
        val lid = LidCatalogInfo(1, 80, 384, 6, 4, 1, listOf("asrxx"), mapOf("asrxx" to "asrxx"), listOf("asrxx"), emptyList())
        asrCatalog = TinyAsrCatalog(UpstreamInfo("r", "rev", "m", "mrev", base, "Apache-2.0"),
            listOf(pack), listOf(LanguageInfo("asrxx", "asrxx", "asrxx", "Latn", "ASR Test", "ASR Test", "asr-xx", true, false, WordUnits.WORD, "", ".")),
            Components(comp("vad", "vad.onnx"), comp("tinylid", "tinylid.bin"), comp("tinypar", "tinypar.tpar"), lid))
        val assets = listOf(
            asset("core", "core.ttpack", base),
            asset("tt_xx", "xx.ttpack", base),
            asset("tt_xx_in", "xx_in.ttpack", base),
            asset("tt_xx_out", "xx_out.ttpack", base),
            asset("tt_yy", "yy.ttpack", base),
            asset("tt_yy_in", "yy_in.ttpack", base),
            asset("tt_yy_out", "yy_out.ttpack", base),
        ).associateBy { it.id }
        translateCatalog = TinyTranslateCatalog(
            TranslateUpstreamInfo("repo", "ttrev", base, "Apache-2.0", "json-sha"),
            assets["core"]!!,
            listOf(
                TranslateLanguageInfo("xx", listOf("xx", "xx-YY"), "xx-YY", "Test X", "Test X"),
                TranslateLanguageInfo("yy", listOf("yy"), "yy", "Test Y", "Test Y"),
            ),
            assets,
        )
    }

    @After fun tearDown() {
        server.stop(0)
        dir.deleteRecursively()
    }

    private fun repo(cat: TinyTranslateCatalog? = translateCatalog, baseUrl: String = "http://127.0.0.1:9/") =
        DefaultModelRepository(asrCatalog, dir, baseUrl, true, Downloader(), null, { Long.MAX_VALUE }, Dispatchers.IO, cat)

    @Test fun downloadsVerifiesAndInstallsAllFiveAssetsFromTranslatorBase() = runBlocking {
        val r = repo()
        assertFalse(r.translatePairInstalled(Language.of("xx"), Language.of("yy")))
        assertEquals(5L * gz.size, r.translatePairBytes(Language.of("xx"), Language.of("yy")))
        assertEquals(0L, r.translatePairBytes(Language.of("xx"), Language.of("xx")))
        assertEquals(0L, r.translatePairBytes(Language.of("xx"), Language.of("zz")))
        assertFalse(r.translatePairInstalled(Language.of("xx"), Language.of("zz")))
        // logical id resolves to prefixed translator asset id
        val one = r.ensureTranslateAsset("xx")
        assertEquals("tt_xx", one.assetId)
        assertEquals(sha(raw), one.sha256)
        assertTrue(File(one.path).isFile)
        try { r.ensureTranslateAsset("nope"); fail() } catch (e: ModelRepositoryException.InvalidInput) { assertTrue(e.message!!.contains("nope")) }
        val progress = ArrayList<DownloadProgress>()
        val files = r.translateFiles(Language.of("xx-YY"), Language.of("yy"))
        assertNotNull(files)
        assertEquals(raw.size.toLong(), files!!.core.length())
        assertEquals(sha(raw), r.installed("tt_xx_in")!!.sha256)
        assertEquals(sha(raw), r.installed("tt_yy")!!.sha256)
        assertEquals(sha(raw), r.installed("tt_yy_out")!!.sha256)
        assertTrue(r.translatePairInstalled(Language.of("xx"), Language.of("yy")))
        // translator assets went to their own base URL, not the ASR baseUrl
        assertTrue(requests.contains("/core.ttpack.gz"))
        assertTrue(requests.contains("/xx.ttpack.gz"))
        assertTrue(requests.contains("/xx_in.ttpack.gz"))
        assertTrue(requests.contains("/yy.ttpack.gz"))
        assertTrue(requests.contains("/yy_out.ttpack.gz"))
        assertFalse(requests.contains("/xx_out.ttpack.gz"))
        assertFalse(requests.contains("/yy_in.ttpack.gz"))
        // meta receipts use the pinned translator revision
        val meta = File(dir, "xx.ttpack.meta").readText()
        assertTrue(meta.contains("\"revision\":\"ttrev\""))
        assertTrue(meta.contains("\"id\":\"tt_xx\""))
        assertEquals(5L * raw.size, r.cacheSizeBytes())
        // delete one asset invalidates pair; clearAll removes translator + ASR assets
        assertTrue(r.delete("tt_yy_out"))
        assertFalse(r.delete("tt_yy_out"))
        assertFalse(r.translatePairInstalled(Language.of("xx"), Language.of("yy")))
        assertEquals(4L * raw.size, r.cacheSizeBytes())
        assertTrue(r.clearAll())
        assertEquals(0L, r.cacheSizeBytes())
        assertFalse(r.translatePairInstalled(Language.of("xx"), Language.of("yy")))
        // translating again re-downloads cleanly
        val again = r.translateFiles(Language.of("xx"), Language.of("yy"))
        assertNotNull(again)
        assertTrue(progress.isEmpty())
    }

    @Test fun translateValidationAndMissingCatalogErrors() = runBlocking {
        val r = repo()
        try { r.translateFiles(Language.of("xx"), Language.of("xx")); fail() } catch (e: ModelRepositoryException.InvalidInput) { assertTrue(e.message!!.contains("differ")) }
        try { r.translateFiles(Language.of("xx"), Language.of("zz")); fail() } catch (e: ModelRepositoryException.InvalidInput) { assertTrue(e.message!!.contains("zz")) }
        try { r.translateFiles(Language.of("zz"), Language.of("xx")); fail() } catch (e: ModelRepositoryException.InvalidInput) { assertTrue(e.message!!.contains("zz")) }
        assertFalse(r.translatePairInstalled(Language.of("xx"), Language.of("xx")))
        val none = repo(cat = null)
        assertNull(none.translateCatalog)
        assertNull(none.translateFiles(Language.of("xx"), Language.of("yy")))
        assertFalse(none.translatePairInstalled(Language.of("xx"), Language.of("yy")))
        assertEquals(0L, none.translatePairBytes(Language.of("xx"), Language.of("yy")))
        try { none.ensureTranslateAsset("core"); fail() } catch (e: ModelRepositoryException.InvalidInput) { assertTrue(e.message!!.contains("core")) }
        val insecure = TinyTranslateCatalog(
            translateCatalog.upstream.copy(downloadBase = "http://example.com/"),
            translateCatalog.core, translateCatalog.languages, translateCatalog.assets,
        )
        try { repo(cat = insecure); fail() } catch (e: ModelRepositoryException.InvalidInput) { assertTrue(e.message!!.contains("Insecure")) }
    }

    @Test fun networkDisabledReportsMissingTranslationAsset() = runBlocking {
        val offline = DefaultModelRepository(asrCatalog, dir, "http://127.0.0.1:9/", false, Downloader(), null, { Long.MAX_VALUE }, Dispatchers.IO, translateCatalog)
        try { offline.translateFiles(Language.of("xx"), Language.of("yy")); fail() } catch (e: ModelRepositoryException.ModelMissing) { assertEquals("core", e.assetId) }
        assertFalse(offline.translatePairInstalled(Language.of("xx"), Language.of("yy")))
    }

    @Test fun modelStoreIncludesExtraAssetsAndReceipts() {
        val store = ModelStore(dir, asrCatalog, translateCatalog.assets, translateCatalog.upstream.revision)
        val inst = ModelInstaller(store)
        val asset = translateCatalog.asset("tt_xx")!!
        // gz bytes file + verification installs raw file and revision receipt
        val part = File(dir, "part.gz").apply { writeBytes(gz) }
        val installed = inst.verifyAndInstall(asset, part)
        assertEquals("tt_xx", installed.assetId)
        assertTrue(store.isInstalled(asset))
        assertTrue(store.verifyDeep(asset))
        assertTrue(File(dir, "xx.ttpack.meta").readText().contains("ttrev"))
        assertEquals(raw.size.toLong(), store.cacheSizeBytes())
        assertTrue(store.clearAll())
        assertEquals(0L, store.cacheSizeBytes())
    }
}
