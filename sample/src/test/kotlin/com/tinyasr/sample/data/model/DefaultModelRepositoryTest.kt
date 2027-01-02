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
import com.tinyasr.android.UpstreamInfo
import com.tinyasr.android.WordUnits
import com.tinyasr.sample.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPOutputStream

class DefaultModelRepositoryTest {
    private lateinit var dir: File
    private lateinit var server: HttpServer
    private lateinit var raw: ByteArray
    private lateinit var gz: ByteArray
    private lateinit var asset: AssetDescriptor
    private lateinit var catalog: TinyAsrCatalog
    private val requests = AtomicInteger()
    private val ranges = mutableListOf<String?>()
    private var started = false

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun gzip(b: ByteArray) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()

    @Before fun setUp() {
        dir = File.createTempFile("tinyasr-mm", "").apply { delete(); mkdirs() }
        raw = ByteArray(1000) { (it % 251).toByte() }
        gz = gzip(raw)
        asset = AssetDescriptor("p1", "p1.tzf", "p1.tzf.gz", gz.size.toLong(), raw.size.toLong(), sha(gz), sha(raw))
        val pack = ModelPack("p1", "p1.tzf", "p1.tzf.gz", "TZF7", "zapformer", 320, 1, listOf("xx"),
            gz.size.toLong(), raw.size.toLong(), sha(gz), sha(raw), 0.5f, 0.35f)
        val comp = { id: String, file: String -> ComponentAsset(id, file, "$file.gz", "test", gz.size.toLong(), raw.size.toLong(), sha(gz), sha(raw)) }
        val lid = LidCatalogInfo(1, 80, 384, 6, 4, 1, listOf("xx"), mapOf("xx" to "xx"), listOf("xx"), emptyList())
        catalog = TinyAsrCatalog(UpstreamInfo("r", "rev", "m", "mrev", "http://127.0.0.1/", "Apache-2.0"),
            listOf(pack), listOf(LanguageInfo("xx", "xx", "xx", "Latn", "Test", "Test", "p1", true, false, WordUnits.WORD, "", ".")),
            Components(comp("vad", "vad.onnx"), comp("tinylid", "tinylid.bin"), comp("tinypar", "tinypar.tpar"), lid))
        val listener = InetSocketAddress("127.0.0.1", 0)
        server = HttpServer.create(listener, 0)
    }

    @After fun tearDown() {
        server.stop(0)
        dir.deleteRecursively()
    }


    private fun catalogWith(asset: AssetDescriptor): TinyAsrCatalog {
        val pack = ModelPack("p1", asset.file, asset.downloadFile, "TZF7", "zapformer", 320, 1, listOf("xx"),
            asset.gzipBytes, asset.rawBytes, asset.sha256Gz, asset.sha256Raw, 0.5f, 0.35f)
        val comp = { id: String, file: String -> ComponentAsset(id, file, "$file.gz", "test", asset.gzipBytes, asset.rawBytes, asset.sha256Gz, asset.sha256Raw) }
        val lid = LidCatalogInfo(1, 80, 384, 6, 4, 1, listOf("xx"), mapOf("xx" to "xx"), listOf("xx"), emptyList())
        return TinyAsrCatalog(UpstreamInfo("r", "rev", "m", "mrev", "http://127.0.0.1/", "Apache-2.0"),
            listOf(pack), listOf(LanguageInfo("xx", "xx", "xx", "Latn", "Test", "Test", "p1", true, false, WordUnits.WORD, "", ".")),
            Components(comp("vad", "vad.onnx"), comp("tinylid", "tinylid.bin"), comp("tinypar", "tinypar.tpar"), lid))
    }

    private fun startServer(delayPerChunkMs: Long = 0, ignoreRange: Boolean = false, status: Int? = null, serveBytes: ByteArray = gz) {
        server.createContext("/") { ex ->
            requests.incrementAndGet()
            val range = ex.requestHeaders.getFirst("Range")
            ranges.add(range)
            if (status != null) { ex.sendResponseHeaders(status, -1); ex.close(); return@createContext }
            val start = if (range != null && !ignoreRange) range.removePrefix("bytes=").substringBefore('-').toInt() else 0
            val body = serveBytes.copyOfRange(start, serveBytes.size)
            if (start > 0) ex.responseHeaders.add("Content-Range", "bytes $start-${serveBytes.size - 1}/${serveBytes.size}")
            ex.sendResponseHeaders(if (start > 0) 206 else 200, body.size.toLong())
            ex.responseBody.use { out ->
                var p = 0
                while (p < body.size) {
                    val n = minOf(100, body.size - p)
                    out.write(body, p, n); out.flush(); p += n
                    if (delayPerChunkMs > 0) Thread.sleep(delayPerChunkMs)
                }
            }
        }
        if (!started) { server.start(); started = true }
    }

    private fun manager(
        network: Boolean = true,
        space: Long = Long.MAX_VALUE,
        opener: ((String) -> java.io.InputStream)? = null,
        base: String? = null,
    ): DefaultModelRepository {
        val port = if (server.address != null) server.address.port else 1
        return DefaultModelRepository(
            catalog = catalog,
            modelDirectory = dir,
            baseUrl = base ?: "http://127.0.0.1:$port",
            networkAllowed = network,
            downloader = Downloader(connectTimeoutMs = 2000, readTimeoutMs = 4000),
            assetOpener = opener,
            spaceProvider = { space },
            ioDispatcher = Dispatchers.IO,
        )
    }

    @Test fun downloadInstallVerifyAndCache() = runTest {
        startServer()
        val events = mutableListOf<DownloadProgress>()
        val m = manager()
        assertEquals(0, m.cacheSizeBytes()); assertTrue(m.installedPacks().isEmpty())
        val inst = m.ensurePack("p1") { events.add(it) }
        assertEquals("p1", inst.assetId)
        assertEquals(File(dir, "p1.tzf").absolutePath, inst.path)
        assertArrayEquals(raw, File(inst.path).readBytes())
        assertEquals(sha(raw), inst.sha256)
        assertTrue(File(dir, "p1.tzf.meta").exists())
        assertFalse(File(dir, ".tmp/p1.tzf.gz.part").exists())
        assertTrue(File(dir, ".tmp").exists())
        assertEquals(listOf("p1"), m.installedPacks())
        assertEquals(raw.size.toLong(), m.cacheSizeBytes())
        assertEquals("p1", m.installed("p1")!!.assetId)
        assertNull(m.installed("vad"))
        val phases = events.map { it.phase }.distinct()
        assertTrue(phases.first() == DownloadPhase.CONNECTING)
        assertTrue(phases.contains(DownloadPhase.DOWNLOADING))
        assertTrue(phases.contains(DownloadPhase.VERIFYING))
        assertTrue(phases.contains(DownloadPhase.INSTALLING))
        assertEquals(DownloadPhase.DONE, events.last().phase)
        assertEquals(1f, events.last().fraction, 0f)
        assertTrue(events.all { it.assetId == "p1" })
        // second ensure is cached, no new request
        val before = requests.get()
        val again = m.ensurePack("p1")
        assertEquals(inst.path, again.path)
        assertEquals(before, requests.get())
        // delete
        assertTrue(m.deletePack("p1"))
        assertFalse(File(dir, "p1.tzf").exists()); assertFalse(File(dir, "p1.tzf.meta").exists())
        assertNull(m.installed("p1"))
        assertFalse(m.delete("p1"))
        assertFalse(m.delete("unknown"))
        assertFalse(m.deletePack("unknown"))
        assertTrue(m.installedPacks().isEmpty())
        assertTrue(m.clearAll())
    }

    @Test fun resumeRangeAndIgnoreRange() = runTest {
        startServer()
        val m = manager()
        val part = File(dir, ".tmp/p1.tzf.gz.part")
        part.parentFile.mkdirs(); part.writeBytes(gz.copyOfRange(0, 40))
        val inst = m.ensurePack("p1")
        assertEquals(sha(raw), inst.sha256)
        assertTrue(ranges.contains("bytes=40-"))
        // server ignores Range -> full 200 restart
        ranges.clear()
        manager().delete("p1")
        part.writeBytes(gz.copyOfRange(0, 100))
        server.removeContext("/")
        startServer(ignoreRange = true)
        val m3 = DefaultModelRepository(catalog, dir, "http://127.0.0.1:${server.address.port}", true,
            Downloader(2000, 4000), null, { Long.MAX_VALUE }, Dispatchers.IO)
        val inst2 = m3.ensurePack("p1")
        assertArrayEquals(raw, File(inst2.path).readBytes())
        assertEquals("bytes=100-", ranges.last())
    }

    @Test fun corruptDownloadsAndHttpErrors() = runTest {
        // wrong gzip content with matching size -> installer rejects gzip SHA
        val corruptGz = gz.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }
        startServer(serveBytes = corruptGz)
        var m = manager()
        try { m.ensurePack("p1"); fail() } catch (e: ModelRepositoryException.CorruptAsset) {
            assertEquals("p1", e.assetId); assertTrue(e.message!!.contains("gzip"))
        }
        assertFalse(File(dir, "p1.tzf").exists())
        assertFalse(File(dir, ".tmp/p1.tzf.gz.part").exists())
        // valid gzip whose raw payload does not match the catalog raw SHA
        server.removeContext("/")
        dir.listFiles()?.forEach { it.deleteRecursively() }
        val wrongRaw = raw.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
        val goodGz = gzip(wrongRaw)
        val badRawAsset = AssetDescriptor("p1", "p1.tzf", "p1.tzf.gz", goodGz.size.toLong(), wrongRaw.size.toLong(), sha(goodGz), sha(raw))
        server.createContext("/") { ex ->
            ex.sendResponseHeaders(200, goodGz.size.toLong()); ex.responseBody.use { it.write(goodGz) }
        }
        m = DefaultModelRepository(catalogWith(badRawAsset), dir, "http://127.0.0.1:${server.address.port}", true,
            Downloader(2000, 4000), null, { Long.MAX_VALUE }, Dispatchers.IO)
        try { m.ensurePack("p1"); fail() } catch (e: ModelRepositoryException.CorruptAsset) { assertTrue(e.message!!.contains("raw sha256")) }
        assertFalse(File(dir, "p1.tzf").exists())
        // HTTP 404 and 500
        server.removeContext("/"); requests.set(0); ranges.clear()
        startServer(status = 404)
        try { manager().ensurePack("p1"); fail() } catch (e: ModelRepositoryException.Download) { assertEquals("p1", e.assetId); assertTrue(e.message!!.contains("404")) }
        server.removeContext("/"); startServer(status = 500)
        try { manager().ensurePack("p1"); fail() } catch (e: ModelRepositoryException.Download) { assertTrue(e.message!!.contains("500")) }
    }

    @Test fun existingValidAssetSurvivesFailedUpdateAndCorruptionHeals() = runTest {
        startServer()
        val m = manager()
        val inst = m.ensurePack("p1")
        // corrupt the installed file: shallow check fails on size -> re-download heals
        File(inst.path).writeBytes(byteArrayOf(1, 2, 3))
        val port = server.address.port
        val m2 = DefaultModelRepository(catalog, dir, "http://127.0.0.1:$port", true, Downloader(2000, 4000), null, { Long.MAX_VALUE }, Dispatchers.IO)
        val healed = m2.ensurePack("p1")
        assertArrayEquals(raw, File(healed.path).readBytes())
        // meta tampered but size right -> shallow check fails -> heals
        File(dir, "p1.tzf.meta").writeText("{}")
        val m3 = DefaultModelRepository(catalog, dir, "http://127.0.0.1:$port", true, Downloader(2000, 4000), null, { Long.MAX_VALUE }, Dispatchers.IO)
        assertNotNull(m3.ensurePack("p1"))
        // deep verification detects content corruption with intact meta
        assertTrue(ModelStore(dir, catalog).verifyDeep(asset))
        File(inst.path).writeBytes(ByteArray(raw.size)) // same size, wrong content
        assertFalse(ModelStore(dir, catalog).verifyDeep(asset))
    }

    @Test fun insufficientStorageOfflineAndUnknownAssets() = runTest {
        startServer()
        try { manager(space = 10).ensurePack("p1"); fail() } catch (e: ModelRepositoryException.InsufficientStorage) {
            assertEquals(10L, e.availableBytes); assertTrue(e.requiredBytes > 10L)
        }
        try { manager(network = false).ensurePack("p1"); fail() } catch (e: ModelRepositoryException.ModelMissing) { assertEquals("p1", e.assetId) }
        try { manager().ensurePack("nope"); fail() } catch (e: ModelRepositoryException.InvalidInput) { assertTrue(e.message!!.contains("nope")) }
        try { manager().ensureComponent("nope"); fail() } catch (e: ModelRepositoryException.InvalidInput) {}
    }

    @Test fun offlineInstalledWorksAndComponents() = runTest {
        startServer()
        val inst = manager().ensureComponent("vad")
        assertEquals("vad.onnx", File(inst.path).name)
        val offline = manager(network = false)
        assertEquals(inst.path, offline.ensureComponent("vad").path)
        try { offline.ensurePack("p1"); fail() } catch (e: ModelRepositoryException.ModelMissing) {}
    }

    @Test fun concurrentEnsureDeduplicates() = runTest {
        startServer(delayPerChunkMs = 5)
        val m = manager()
        val results = (1..8).map { i -> async { m.ensurePack("p1") { } } }.awaitAll()
        assertEquals(1, requests.get())
        assertEquals(1, results.map { it.path }.distinct().size)
        assertTrue(results.all { it.assetId == "p1" })
    }

    @Test fun cancellationMidDownload() = runTest {
        startServer(delayPerChunkMs = 20)
        val m = manager()
        val job = launch { m.ensurePack("p1") { } }
        while (requests.get() == 0) delay(5)
        delay(30)
        job.cancelAndJoin()
        assertFalse(File(dir, "p1.tzf").exists())
        // retry succeeds (resumes or restarts)
        server.removeContext("/")
        startServer()
        val inst = withContext(Dispatchers.IO) { runBlocking { m.ensurePack("p1") } }
        assertArrayEquals(raw, File(inst.path).readBytes())
    }

    @Test fun installFromFileStreamAndAssets() = runTest {
        val m = manager()
        val src = File(dir, "src.gz").apply { writeBytes(gz) }
        val events = mutableListOf<DownloadProgress>()
        val a = m.installFromFile("p1", src) { events.add(it) }
        assertEquals(sha(raw), a.sha256)
        assertEquals(DownloadPhase.DONE, events.last().phase)
        m.delete("p1")
        try { m.installFromFile("p1", File(dir, "missing.gz")); fail() } catch (e: ModelRepositoryException.InvalidInput) {}
        // stream
        val b = m.installFromStream("p1", ByteArrayInputStream(gz))
        assertEquals(sha(raw), b.sha256)
        // stream too large
        m.delete("p1")
        try { m.installFromStream("p1", ByteArrayInputStream(gz + byteArrayOf(1))); fail() } catch (e: ModelRepositoryException.InvalidInput) {
            assertTrue(e.message!!.contains("larger"))
        }
        // assets import
        m.delete("p1")
        val assets = manager(opener = { path -> if (path == "models/p1.tzf.gz") ByteArrayInputStream(gz) else throw IOException("missing $path") })
        val c = assets.installFromAssets("models/p1.tzf.gz")
        assertEquals(sha(raw), c.sha256)
        try { assets.installFromAssets("models/unknown.gz"); fail() } catch (e: ModelRepositoryException.InvalidInput) {}
        assertEquals(sha(raw), assets.installFromAssets("models/p1.tzf.gz").sha256)
        val noAssets = manager()
        try { noAssets.installFromAssets("models/p1.tzf.gz"); fail() } catch (e: ModelRepositoryException.InvalidInput) {}
    }


    @Test fun freshModelDirectoryIsCreatedBeforeStorageCheck() = runTest {
        startServer()
        val nested = File(dir, "nested/models")
        assertFalse(nested.exists())
        val m = DefaultModelRepository(catalog, nested, "http://127.0.0.1:${server.address.port}", true,
            Downloader(2000, 4000), null, { it.usableSpace }, Dispatchers.IO)
        val inst = m.ensurePack("p1")
        assertTrue(nested.isDirectory)
        assertArrayEquals(raw, File(inst.path).readBytes())
    }

    @Test fun localInstallChecksStorageAndCleansPartOnFailure() = runTest {
        val src = File(dir, "src.gz").apply { writeBytes(gz) }
        val tiny = manager(space = 10)
        try { tiny.installFromFile("p1", src); fail() } catch (e: ModelRepositoryException.InsufficientStorage) {}
        try { tiny.installFromStream("p1", ByteArrayInputStream(gz)); fail() } catch (e: ModelRepositoryException.InsufficientStorage) {}
        val m = manager()
        val huge = File(dir, "huge.gz").apply { writeBytes(ByteArray(gz.size + 10)) }
        try { m.installFromFile("p1", huge); fail() } catch (e: ModelRepositoryException.InvalidInput) { assertTrue(e.message!!.contains("larger")) }
        assertFalse(File(dir, ".tmp/p1.tzf.gz.part").exists())
    }

    @Test fun installerDirectlyAndDeepVerify() {
        val store = ModelStore(dir, catalog)
        val installer = ModelInstaller(store)
        val part = store.partFile(asset).apply { parentFile.mkdirs(); writeBytes(gz) }
        val inst = installer.verifyAndInstall(asset, part)
        assertEquals(sha(raw), inst.sha256)
        assertFalse(part.exists())
        assertTrue(store.verifyDeep(asset))
        assertEquals(inst, store.installed(asset))
        // invalid gzip with matching sha? build descriptor whose sha matches garbage
        val garbage = "not gzip".toByteArray()
        val bad = asset.copy(id = "p1", file = "p1.tzf", downloadFile = "p1.tzf.gz", gzipBytes = garbage.size.toLong(), rawBytes = 100, sha256Gz = sha(garbage))
        // cannot install over existing final: must fail and keep existing
        val part2 = store.partFile(bad).apply { writeBytes(garbage) }
        try { installer.verifyAndInstall(bad, part2); fail() } catch (e: ModelRepositoryException.CorruptAsset) {}
        assertTrue(store.finalFile(asset).exists())
        assertFalse(store.installingFile(bad).exists())
        // truncated gzip
        val trunc = gz.copyOfRange(0, gz.size / 2)
        val bad2 = asset.copy(gzipBytes = trunc.size.toLong(), sha256Gz = sha(trunc))
        val part3 = store.partFile(bad2).apply { writeBytes(trunc) }
        try { installer.verifyAndInstall(bad2, part3); fail() } catch (e: ModelRepositoryException.CorruptAsset) { assertTrue(e.message!!.contains("gzip") || e.message!!.contains("size") || e.message!!.contains("raw")) }
        assertTrue(store.finalFile(asset).exists())
    }
    @Test fun modelFilesResolvesExplicitAndAutoThroughRepository() = runTest {
        startServer()
        val repo = manager()
        val files = repo.modelFiles(Language.of("xx"))!!
        assertEquals("p1", files.packId)
        assertTrue(files.asr!!.isFile)
        assertTrue(files.vad.isFile)
        assertNotNull(files.paragraph)
        assertNull(files.detector)
        val auto = repo.modelFiles(Language.AUTO)!!
        assertEquals("tinylid", auto.packId)
        assertNotNull(auto.detector)
        assertTrue(auto.vad.isFile)
        assertNull(auto.asr)
        try { repo.modelFiles(Language.of("zz")); fail() } catch (e: ModelRepositoryException.InvalidInput) { assertTrue(e.message!!.contains("Unsupported")) }
    }

    @Test fun modelFilesInstallsBundledAssetsOffline() = runTest {
        val opener: (String) -> java.io.InputStream = { path ->
            if (path.startsWith("models/") && path.endsWith(".gz")) ByteArrayInputStream(gz) else throw IOException("missing $path")
        }
        val repo = manager(network = false, opener = opener)
        val files = repo.modelFiles(Language.of("xx"))!!
        assertEquals("p1", files.packId)
        assertEquals(raw.size.toLong(), files.asr!!.length())
        assertTrue(files.vad.isFile)
        assertEquals(1, repo.installedPacks().size)
        assertTrue(repo.cacheSizeBytes() > 0)
        assertTrue(repo.deletePack("p1"))
        assertFalse(repo.deletePack("unknown"))
        assertTrue(repo.clearAll())
    }

    @Test fun modelFilesPrefersCanonicalInstalledPackWhenMultipleMatch() = runTest {
        startServer()
        val basePack = catalog.pack("p1")
        val p2 = basePack.copy(id = "p2", file = "p2.tzf", downloadFile = "p2.tzf.gz")
        val cat2 = TinyAsrCatalog(catalog.upstream, listOf(basePack, p2), catalog.allLanguageEntries + catalog.allLanguageEntries.map { it.copy(packId = "p2") }, catalog.components)
        val repo = DefaultModelRepository(cat2, dir, "http://127.0.0.1:${server.address.port}", true, Downloader(2000, 4000), null, { Long.MAX_VALUE }, Dispatchers.IO)
        repo.ensurePack("p1"); repo.ensurePack("p2")
        val files = repo.modelFiles(Language.of("xx"))
        assertEquals("p1", files!!.packId)
    }

    @Test fun installFromUrlVerifiesProgressCleansTempsAndRejectsInsecureUrl() = runTest {
        startServer()
        val m = manager()
        val events = mutableListOf<DownloadProgress>()
        val installed = m.installFromUrl("p1", "http://127.0.0.1:${server.address.port}/p1.tzf.gz") { events.add(it) }
        assertEquals("p1", installed.assetId)
        assertArrayEquals(raw, File(installed.path).readBytes())
        assertTrue(events.any { it.phase == DownloadPhase.DONE })
        assertTrue((File(dir, ".tmp").listFiles() ?: emptyArray()).none { it.name.endsWith(".part") || it.name.endsWith(".part.sha256") })
        assertTrue(m.modelGeneration() > 0)
        // Already installed asset short-circuits before touching the network.
        val before = requests.get()
        val again = m.installFromUrl("p1", "http://127.0.0.1:${server.address.port}/p1.tzf.gz")
        assertEquals(installed.path, again.path)
        assertEquals(before, requests.get())
        try { m.installFromUrl("vad", "http://insecure.example/vad.gz"); fail("insecure URL accepted") }
        catch (e: Exception) { assertTrue(e is IllegalArgumentException || e is ModelRepositoryException) }
        try { m.installFromUrl("vad", "ftp://127.0.0.1/file"); fail("ftp URL accepted") } catch (_: Exception) { }
    }

    @Test fun clearDuringInstallFromUrlDoesNotResurrectOrLeavePartial() = runTest {
        startServer(delayPerChunkMs = 15)
        val m = manager()
        val job = async(Dispatchers.IO) {
            try { m.installFromUrl("p1", "http://127.0.0.1:${server.address.port}/p1.tzf.gz"); "ok" }
            catch (e: Throwable) { e::class.java.simpleName + ":" + (e.message ?: "") }
        }
        val deadline = System.currentTimeMillis() + 3_000
        while (requests.get() == 0 && System.currentTimeMillis() < deadline) delay(5)
        m.clearAll()
        val outcome = job.await()
        assertNotEquals("ok", outcome)
        assertFalse(File(dir, "p1.tzf").exists())
        assertFalse(File(dir, "p1.tzf.meta").exists())
    }

    @Test fun resolveBranchesDeepVerifyAndInstalledModelInfos() = runTest {
        val m = manager(network = false)
        val auto = m.resolve(Language.AUTO)
        assertTrue(auto is ModelResolution.Auto)
        assertFalse((auto as ModelResolution.Auto).lidInstalled)
        val explicit = m.resolve(Language.of("xx"), "p1")
        assertTrue(explicit is ModelResolution.NeedsDownload)
        assertFalse(m.deepVerify("does-not-exist"))
        assertTrue(m.installedModelInfos().isEmpty())
    }

    @Test fun installedModelInfosListsInstalledSpeechPackWithSize() = runTest {
        startServer()
        val m = manager()
        m.ensurePack("p1")
        val infos = m.installedModelInfos()
        assertEquals(1, infos.size)
        val info = infos.single()
        assertEquals("p1", info.assetId)
        assertFalse(info.translation)
        assertEquals(raw.size.toLong(), info.bytes)
        assertTrue(info.displayName.contains("speech model"))
        // Deleting a single asset bumps generation and removes it from cache/infos.
        val genBefore = m.modelGeneration()
        assertTrue(m.delete("p1"))
        assertTrue(m.modelGeneration() > genBefore)
        assertTrue(m.installedModelInfos().isEmpty())
        assertFalse(m.delete("unknown"))
    }


    @Test fun downloadFallsBackToNextMirrorWhenPrimaryFails() = runTest {
        startServer(status = 503)
        val backupDir = File.createTempFile("tinyasr-backup", "").apply { delete(); mkdirs() }
        val backup = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        backup.createContext("/") { ex ->
            ex.sendResponseHeaders(200, gz.size.toLong())
            ex.responseBody.use { it.write(gz) }
        }
        backup.start()
        try {
            val repo = DefaultModelRepository(
                catalog = catalog,
                modelDirectory = dir,
                baseUrl = "http://127.0.0.1:${server.address.port}",
                networkAllowed = true,
                downloader = Downloader(connectTimeoutMs = 2000, readTimeoutMs = 4000),
                assetOpener = null,
                spaceProvider = { Long.MAX_VALUE },
                ioDispatcher = Dispatchers.IO,
                fallbackBases = { _, primary -> listOf(primary, "http://127.0.0.1:${backup.address.port}/") },
            )
            val events = mutableListOf<DownloadProgress>()
            val installed = repo.ensurePack("p1") { events.add(it) }
            assertArrayEquals(raw, File(installed.path).readBytes())
            assertTrue(requests.get() > 0)
            assertTrue(events.any { it.phase == DownloadPhase.DONE })
        } finally {
            backup.stop(0)
            backupDir.deleteRecursively()
        }
    }
}
