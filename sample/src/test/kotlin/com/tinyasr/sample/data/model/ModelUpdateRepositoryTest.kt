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
import com.tinyasr.sample.domain.ModelRepositoryException
import com.tinyasr.sample.domain.ModelUpdateCheck
import com.tinyasr.sample.domain.ModelUpdateInfo
import com.tinyasr.sample.domain.ModelUpdateProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream

class ModelUpdateRepositoryTest {
    private lateinit var dir: File
    private lateinit var server: HttpServer
    private val routes = ConcurrentHashMap<String, ByteArray>()
    private val statusOverrides = ConcurrentHashMap<String, Int>()
    private val requests = CopyOnWriteArrayList<String>()
    @Volatile private var blockPath: String? = null
    @Volatile private var blockStarted: CountDownLatch? = null
    @Volatile private var blockRelease: CountDownLatch? = null
    private lateinit var baseV1: String
    private lateinit var baseV2: String

    private class AssetSpec(val id: String, val file: String, val kind: String, val v1: Blob, val v2: Blob)

    private val specs = listOf(
        AssetSpec("p1", "p1.tzf", "pack", blob(1, 1300), blob(2, 1500)),
        AssetSpec("vad", "vad.onnx", "vad", blob(3, 1100), blob(4, 1250)),
        AssetSpec("tinylid", "tinylid.bin", "lid", blob(5, 1000), blob(5, 1000)),
        AssetSpec("tinypar", "tinypar.tpar", "para", blob(6, 900), blob(7, 1050)),
        AssetSpec("core", "core.ttpack", "core", blob(8, 1800), blob(9, 1900)),
        AssetSpec("tt_xx", "xx.ttpack", "language", blob(10, 1000), blob(11, 1150)),
        AssetSpec("tt_xx_in", "xx_in.ttpack", "encoder", blob(12, 1000), blob(12, 1000)),
        AssetSpec("tt_xx_out", "xx_out.ttpack", "decoder", blob(13, 1000), blob(14, 1200)),
        AssetSpec("tt_yy", "yy.ttpack", "language", blob(15, 1000), blob(15, 1000)),
        AssetSpec("tt_yy_in", "yy_in.ttpack", "encoder", blob(16, 1000), blob(17, 1200)),
        AssetSpec("tt_yy_out", "yy_out.ttpack", "decoder", blob(18, 1000), blob(19, 1300)),
    )

    private lateinit var asrCatalog: TinyAsrCatalog
    private lateinit var trCatalog: TinyTranslateCatalog
    private lateinit var manifestV2: String
    private var fetcherResponse: (() -> String)? = null
    private var fetcherCalls = 0

    @Before fun setUp() {
        dir = File.createTempFile("tinyasr-updates", "").apply { delete(); mkdirs() }
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            val path = ex.requestURI.path
            requests.add(path)
            if (path == blockPath) {
                blockStarted?.countDown()
                blockRelease?.await(5, TimeUnit.SECONDS)
            }
            val status = statusOverrides[path]
            if (status != null) { ex.sendResponseHeaders(status, -1); ex.close(); return@createContext }
            val body = routes[path]
            if (body == null) { ex.sendResponseHeaders(404, -1); ex.close(); return@createContext }
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()
        val root = "http://127.0.0.1:${server.address.port}"
        baseV1 = "$root/v1/"
        baseV2 = "$root/v2/"
        for (s in specs) {
            routes["/v1/${s.file}.gz"] = s.v1.gz
            routes["/v2/${s.file}.gz"] = s.v2.gz
        }
        asrCatalog = buildAsrCatalog(baseV1)
        trCatalog = buildTrCatalog(baseV1)
        manifestV2 = manifestOf(version = 2, useV2 = true, speechRev = "srev2", transRev = "trev2", base = baseV2)
    }

    @After fun tearDown() {
        server.stop(0)
        dir.deleteRecursively()
    }

    private fun buildAsrCatalog(base: String): TinyAsrCatalog {
        val byId = specs.associateBy { it.id }
        fun pack(id: String, file: String, lang: String) = ModelPack(
            id, file, "$file.gz", "TZF7", "zapformer", 320, 1, listOf(lang),
            byId[id]!!.v1.gz.size.toLong(), byId[id]!!.v1.raw.size.toLong(), byId[id]!!.v1.shaGz, byId[id]!!.v1.shaRaw, 0.5f, 0.35f,
        )
        fun comp(id: String, file: String) = ComponentAsset(
            id, file, "$file.gz", byId[id]!!.kind, byId[id]!!.v1.gz.size.toLong(), byId[id]!!.v1.raw.size.toLong(), byId[id]!!.v1.shaGz, byId[id]!!.v1.shaRaw,
        )
        val lid = LidCatalogInfo(1, 80, 384, 6, 4, 1, listOf("asrxx"), mapOf("asrxx" to "asrxx"), listOf("asrxx"), emptyList())
        return TinyAsrCatalog(
            UpstreamInfo("r", "srev1", "m", "srev1", base, "Apache-2.0"),
            listOf(pack("p1", "p1.tzf", "asrxx")),
            listOf(LanguageInfo("asrxx", "asrxx", "asrxx", "Latn", "ASR Test", "ASR Test", "p1", true, false, WordUnits.WORD, "", ".")),
            Components(comp("vad", "vad.onnx"), comp("tinylid", "tinylid.bin"), comp("tinypar", "tinypar.tpar"), lid),
        )
    }

    private fun buildTrCatalog(base: String): TinyTranslateCatalog {
        val byId = specs.associateBy { it.id }
        fun a(id: String) = AssetDescriptor(id, byId[id]!!.file, "${byId[id]!!.file}.gz",
            byId[id]!!.v1.gz.size.toLong(), byId[id]!!.v1.raw.size.toLong(), byId[id]!!.v1.shaGz, byId[id]!!.v1.shaRaw, base)
        val assets = mapOf(
            "core" to a("core"), "tt_xx" to a("tt_xx"), "tt_xx_in" to a("tt_xx_in"), "tt_xx_out" to a("tt_xx_out"),
            "tt_yy" to a("tt_yy"), "tt_yy_in" to a("tt_yy_in"), "tt_yy_out" to a("tt_yy_out"),
        )
        return TinyTranslateCatalog(
            TranslateUpstreamInfo("tr", "trev1", base, "Apache-2.0", "modelsha"),
            assets["core"]!!,
            listOf(
                TranslateLanguageInfo("xx", listOf("xx"), "xx", "Test X", "Test X"),
                TranslateLanguageInfo("yy", listOf("yy"), "yy", "Test Y", "Test Y"),
            ),
            assets,
        )
    }

    /** Builds a manifest from specs; v2 blobs optionally; unknown future assets optional. */
    private fun manifestOf(
        version: Int,
        useV2: Boolean,
        speechRev: String,
        transRev: String,
        base: String,
        overrides: Map<String, Blob> = emptyMap(),
        extraTranslationAsset: String? = null,
        speechBase: String = base,
        transBase: String = base,
    ): String {
        fun assetJson(s: AssetSpec, blob: Blob): String =
            """{"id":"${s.id}","file":"${s.file}","downloadFile":"${s.file}.gz","kind":"${s.kind}","gzSize":${blob.gz.size},"rawSize":${blob.raw.size},"sha256Gz":"${blob.shaGz}","sha256Raw":"${blob.shaRaw}"}"""
        val speech = specs.filter { it.id in setOf("p1", "vad", "tinylid", "tinypar") }.joinToString(",") { s ->
            assetJson(s, overrides[s.id] ?: if (useV2) s.v2 else s.v1)
        }
        val trList = specs.filter { it.id !in setOf("p1", "vad", "tinylid", "tinypar") }.map { s ->
            assetJson(s, overrides[s.id] ?: if (useV2) s.v2 else s.v1)
        }.toMutableList()
        if (extraTranslationAsset != null) {
            trList.add("""{"id":"$extraTranslationAsset","file":"future.ttpack","downloadFile":"future.ttpack.gz","kind":"language","gzSize":100,"rawSize":200,"sha256Gz":"${"a".repeat(64)}","sha256Raw":"${"b".repeat(64)}"}""")
        }
        return """{"schema":1,"manifestVersion":$version,"catalogEpoch":1,"speech":{"repository":"r","revision":"rev","modelRevision":"$speechRev","downloadBase":"$speechBase","assets":[$speech]},"translation":{"repository":"tr","revision":"$transRev","downloadBase":"$transBase","assets":[${trList.joinToString(",")}]}}"""
    }

    private fun repo(
        network: Boolean = true,
        manifestUrl: String? = "https://updates.example/manifest.json",
        fetcher: ManifestFetcher? = ManifestFetcher { fetcherCalls++; fetcherResponse?.invoke() ?: manifestV2 },
        base: String = baseV1,
    ) = DefaultModelRepository(
        asrCatalog, dir, base, network, Downloader(), null, { Long.MAX_VALUE }, Dispatchers.IO,
        trCatalog, manifestUrl, fetcher,
    )

    private suspend fun installInitialInstalled(r: DefaultModelRepository) {
        r.ensurePack("p1")
        r.ensureComponent("vad")
        r.ensureComponent("tinylid")
        r.ensureComponent("tinypar")
        r.ensureTranslateAsset("core")
        r.ensureTranslateAsset("tt_xx")
        r.ensureTranslateAsset("tt_xx_in")
        r.ensureTranslateAsset("tt_yy")
        r.ensureTranslateAsset("tt_yy_out")
    }

    @Test fun checksOnlyInstalledChangedAssetsAppliesAtomicallyAndPersistsManifest() = runBlocking {
        val r = repo()
        assertTrue(r.updatesConfigured)
        installInitialInstalled(r)
        val gen0 = r.modelGeneration()
        val oldP1 = File(dir, "p1.tzf").readBytes()
        val oldCore = File(dir, "core.ttpack").readBytes()
        val oldVad = File(dir, "vad.onnx").readBytes()
        val oldTinypar = File(dir, "tinypar.tpar").readBytes()
        requests.clear()

        val check = r.checkModelUpdates()
        assertTrue(check is ModelUpdateCheck.Available)
        check as ModelUpdateCheck.Available
        assertEquals(2, check.manifestVersion)
        assertEquals(listOf("core", "p1", "tinypar", "tt_xx", "tt_yy_out", "vad"), check.updates.map { it.assetId })
        val flags = check.updates.associate { it.assetId to it.translation }
        assertEquals(mapOf("core" to true, "tt_xx" to true, "tt_yy_out" to true, "p1" to false, "tinypar" to false, "vad" to false), flags)
        val expectedBytes = specs.filter { it.id in check.updates.map { u -> u.assetId } }.sumOf { it.v2.gz.size.toLong() }
        assertEquals(expectedBytes, check.totalBytes)
        // Old files still intact before apply; cache/installed counts still include outdated receipts.
        assertArrayEquals(oldP1, File(dir, "p1.tzf").readBytes())
        assertArrayEquals(oldCore, File(dir, "core.ttpack").readBytes())
        assertEquals(gen0, r.modelGeneration())
        assertEquals(listOf("p1"), r.installedPacks())
        assertTrue(r.cacheSizeBytes() > 0)
        // Unchanged installed assets got refreshed receipts at the new revision without download.
        assertTrue(File(dir, "tinylid.bin.meta").readText().contains("\"revision\":\"srev2\""))
        assertTrue(File(dir, "xx_in.ttpack.meta").readText().contains("\"revision\":\"trev2\""))
        assertTrue(File(dir, "yy.ttpack.meta").readText().contains("\"revision\":\"trev2\""))
        assertTrue(File(dir, "core.ttpack.meta").readText().contains("\"revision\":\"trev1\"")) // outdated receipt preserved
        assertTrue(File(dir, "model-update-manifest.json").isFile)
        // No v2 network fetch happened during check.
        assertTrue(requests.none { it.startsWith("/v2/") })
        // Applying updates downloads only changed installed assets from v2 and replaces them.
        val progress = ArrayList<ModelUpdateProgress>()
        val applied = r.applyModelUpdates(check.updates) { progress.add(it) }
        assertEquals(6, applied)
        assertTrue(r.modelGeneration() > gen0)
        assertTrue(progress.isNotEmpty())
        assertEquals(1f, progress.last().overallFraction, 0.0001f)
        assertTrue(progress.last().phase == DownloadPhase.DONE)
        assertEquals(6, progress.map { it.assetId }.distinct().size)
        val v2Paths = requests.filter { it.startsWith("/v2/") }.map { it.removePrefix("/v2/") }.toSet()
        assertEquals(setOf("core.ttpack.gz", "p1.tzf.gz", "tinypar.tpar.gz", "xx.ttpack.gz", "yy_out.ttpack.gz", "vad.onnx.gz"), v2Paths)
        assertFalse(requests.contains("/v2/xx_out.ttpack.gz") && File(dir, "xx_out.ttpack").exists())
        assertFalse(File(dir, "xx_out.ttpack").exists())
        assertFalse(File(dir, "yy_in.ttpack").exists())
        // New file contents and receipts match v2.
        assertArrayEquals(specs.first { it.id == "p1" }.v2.raw, File(dir, "p1.tzf").readBytes())
        assertArrayEquals(specs.first { it.id == "core" }.v2.raw, File(dir, "core.ttpack").readBytes())
        assertArrayEquals(specs.first { it.id == "vad" }.v2.raw, File(dir, "vad.onnx").readBytes())
        assertArrayEquals(specs.first { it.id == "tinypar" }.v2.raw, File(dir, "tinypar.tpar").readBytes())
        assertTrue(File(dir, "p1.tzf.meta").readText().contains(specs.first { it.id == "p1" }.v2.shaRaw))
        assertTrue(r.installed("p1")!!.sha256 == specs.first { it.id == "p1" }.v2.shaRaw)
        assertTrue(r.resolve(Language.of("asrxx")) is com.tinyasr.sample.domain.ModelResolution.Ready)
        assertTrue(r.translatePairInstalled(Language.of("xx"), Language.of("yy")))
        assertFalse(oldVad.contentEquals(File(dir, "vad.onnx").readBytes()))
        assertFalse(oldTinypar.contentEquals(File(dir, "tinypar.tpar").readBytes()))
        // Same manifest again -> up to date, no downloads.
        requests.clear()
        val again = r.checkModelUpdates()
        assertEquals(ModelUpdateCheck.UpToDate(2), again)
        assertTrue(requests.none { it.startsWith("/v2/") })

        // A new repository instance loads the saved manifest: v2 descriptors and receipts are valid,
        // and future downloads of uninstalled assets use v2 base/hash/size.
        val requestsBefore = requests.size
        val r2 = repo()
        assertEquals(ModelUpdateCheck.UpToDate(2), r2.checkModelUpdates())
        assertEquals(specs.first { it.id == "p1" }.v2.shaRaw, r2.installed("p1")!!.sha256)
        assertEquals(specs.filter { it.id in setOf("core", "tt_xx", "tt_xx_in", "tt_yy", "tt_yy_out") }.sumOf { it.v2.gz.size.toLong() }, r2.translatePairBytes(Language.of("xx"), Language.of("yy")))
        val future = r2.ensureTranslateAsset("tt_yy_in")
        assertTrue(future.sha256 == specs.first { it.id == "tt_yy_in" }.v2.shaRaw)
        assertArrayEquals(specs.first { it.id == "tt_yy_in" }.v2.raw, File(dir, "yy_in.ttpack").readBytes())
        assertTrue(requests.drop(requestsBefore).contains("/v2/yy_in.ttpack.gz"))
        // Delete + reinstall uses saved v2 descriptor too.
        assertTrue(r2.delete("p1"))
        assertTrue(r2.resolve(Language.of("asrxx")) is com.tinyasr.sample.domain.ModelResolution.NeedsDownload)
        val reinstalled = r2.ensurePack("p1")
        assertTrue(reinstalled.sha256 == specs.first { it.id == "p1" }.v2.shaRaw)
    }

    @Test fun failurePreservesOldModelAndRetriesRemainingUpdates() = runBlocking {
        val r = repo()
        r.ensurePack("p1"); r.ensureComponent("vad")
        val gen0 = r.modelGeneration()
        routes["/v2/vad.onnx.gz"] = ByteArray(specs.first { it.id == "vad" }.v2.gz.size) // full-size corrupt payload
        val check = r.checkModelUpdates() as ModelUpdateCheck.Available
        assertEquals(listOf("p1", "vad"), check.updates.map { it.assetId })
        try {
            r.applyModelUpdates(check.updates)
            fail("expected failure")
        } catch (e: ModelRepositoryException.CorruptAsset) {
            assertEquals("vad", e.assetId)
        }
        // All-or-nothing batch: p1 (already replaced before vad failed) is rolled back too, so no
        // mixed old/new pack set is exposed and both old models remain usable offline/resolvable.
        assertArrayEquals(specs.first { it.id == "p1" }.v1.raw, File(dir, "p1.tzf").readBytes())
        assertArrayEquals(specs.first { it.id == "vad" }.v1.raw, File(dir, "vad.onnx").readBytes())
        assertTrue(File(dir, "p1.tzf.meta").readText().contains(specs.first { it.id == "p1" }.v1.shaRaw))
        assertTrue(File(dir, "vad.onnx.meta").readText().contains(specs.first { it.id == "vad" }.v1.shaRaw))
        assertTrue(File(dir, ".tmp").listFiles()?.none { it.name.endsWith(".backup") } != false)
        assertTrue(r.modelGeneration() > gen0)
        assertTrue(r.resolve(Language.of("asrxx")) is com.tinyasr.sample.domain.ModelResolution.Ready)
        assertEquals(specs.first { it.id == "p1" }.v1.shaRaw, r.installed("p1")!!.sha256)
        assertEquals(specs.first { it.id == "vad" }.v1.shaRaw, r.installed("vad")!!.sha256)
        requests.clear()
        val oldP1 = r.ensurePack("p1")
        val oldVad = r.ensureComponent("vad")
        assertEquals(specs.first { it.id == "p1" }.v1.shaRaw, oldP1.sha256)
        assertEquals(specs.first { it.id == "vad" }.v1.shaRaw, oldVad.sha256)
        assertTrue("failed update must not trigger a fallback download", requests.isEmpty())
        // Next check reports both still-outdated assets again (consistent rollback).
        val retry = r.checkModelUpdates() as ModelUpdateCheck.Available
        assertEquals(listOf("p1", "vad"), retry.updates.map { it.assetId })
        // Fix server and retry successfully; backups are dropped on commit.
        routes["/v2/vad.onnx.gz"] = specs.first { it.id == "vad" }.v2.gz
        val applied = r.applyModelUpdates(retry.updates)
        assertEquals(2, applied)
        assertArrayEquals(specs.first { it.id == "p1" }.v2.raw, File(dir, "p1.tzf").readBytes())
        assertArrayEquals(specs.first { it.id == "vad" }.v2.raw, File(dir, "vad.onnx").readBytes())
        assertTrue(File(dir, ".tmp").listFiles()?.none { it.name.endsWith(".backup") } != false)
        assertTrue(r.checkModelUpdates() is ModelUpdateCheck.UpToDate)
    }

    @Test fun stalePlanNetworkOfflineUnconfiguredAndClearAll() = runBlocking {
        val r = repo()
        r.ensurePack("p1")
        // stale plan
        try {
            r.applyModelUpdates(listOf(ModelUpdateInfo("p1", "old", "f".repeat(64), 10, 10, false)))
            fail()
        } catch (e: ModelRepositoryException.CorruptAsset) { assertEquals("p1", e.assetId) }
        assertTrue(File(dir, "p1.tzf").isFile)
        // offline
        val offline = repo(network = false)
        assertTrue(offline.updatesConfigured)
        try { offline.checkModelUpdates(); fail() } catch (e: ModelRepositoryException.Download) { assertEquals("update-manifest", e.assetId) }
        // not configured
        val uncon = repo(manifestUrl = null, fetcher = null)
        assertFalse(uncon.updatesConfigured)
        try { uncon.checkModelUpdates(); fail() } catch (e: ModelRepositoryException.InvalidInput) { assertTrue(e.message!!.contains("not configured")) }
        assertEquals(0, uncon.applyModelUpdates(emptyList()))
        // fetcher error maps to Download; malformed manifest maps to CorruptAsset
        fetcherResponse = { throw ManifestFetchException("network down") }
        try { r.checkModelUpdates(); fail() } catch (e: ModelRepositoryException.Download) { assertTrue(e.message!!.contains("network down")) }
        fetcherResponse = { "{not json" }
        try { r.checkModelUpdates(); fail() } catch (e: ModelRepositoryException.UpdateManifest) { assertTrue(e.message!!.contains("malformed")) }
        fetcherResponse = { manifestOf(2, true, "srev2", "trev2", baseV2).replace("\"catalogEpoch\":1", "\"catalogEpoch\":2") }
        try { r.checkModelUpdates(); fail() } catch (e: ModelRepositoryException.UpdateRequired) { assertTrue(e.message!!.contains("newer")) }
        // failed checks never wrote the saved manifest
        assertFalse(File(dir, "model-update-manifest.json").exists())
        // apply real manifest then clearAll resets overrides + deletes saved manifest
        fetcherResponse = null
        val check = r.checkModelUpdates() as ModelUpdateCheck.Available
        r.applyModelUpdates(check.updates)
        assertTrue(File(dir, "model-update-manifest.json").isFile)
        val gen = r.modelGeneration()
        assertTrue(r.clearAll())
        assertTrue(r.modelGeneration() > gen)
        assertFalse(File(dir, "model-update-manifest.json").exists())
        assertFalse(File(dir, "p1.tzf").exists())
        assertEquals(0L, r.cacheSizeBytes())
        requests.clear()
        val reinstalled = r.ensurePack("p1")
        assertTrue(reinstalled.sha256 == specs.first { it.id == "p1" }.v1.shaRaw)
        assertTrue(requests.any { it.startsWith("/v1/") })
        assertTrue(requests.none { it.startsWith("/v2/") })
    }

    @Test fun manifestValidationRejectsUnsafeOrMismatchedContentWithoutChangingStore() = runBlocking {
        val r = repo()
        installInitialInstalled(r)
        val saved = File(dir, "model-update-manifest.json")
        val gen = r.modelGeneration()
        val badManifests = listOf(
            manifestOf(2, true, "srev2", "trev2", "http://example.com/v2/"),
            manifestOf(2, true, "srev2", "trev2", baseV2).replace("\"file\":\"p1.tzf\"", "\"file\":\"../evil.tzf\""),
            manifestOf(2, true, "srev2", "trev2", baseV2).replace("\"file\":\"p1.tzf\"", "\"file\":\"renamed.tzf\""),
            manifestOf(2, true, "srev2", "trev2", baseV2).replace("\"id\":\"vad\"", "\"id\":\"tt_fa\""),
            manifestOf(2, true, "srev2", "trev2", baseV2).replace("\"id\":\"tinypar\"", "\"id\":\"other\""),
            manifestOf(2, true, "srev2", "trev2", baseV2, speechBase = "http://evil.example/v2/"),
            manifestOf(2, true, "srev2", "trev2", baseV2).replace("\"schema\":1", "\"schema\":2"),
            manifestOf(2, true, "srev2", "trev2", baseV2).replace("\"manifestVersion\":2", "\"manifestVersion\":-1"),
            manifestOf(2, true, "srev2", "trev2", baseV2).replace("\"gzSize\":${specs.first().v2.gz.size}", "\"gzSize\":0"),
            manifestOf(2, true, "srev2", "trev2", baseV2).replace(specs.first().v2.shaGz, "notasha"),
            manifestOf(2, true, "srev2", "trev2", baseV2).replace("\"modelRevision\":\"srev2\"", "\"modelRevision\":\"\""),
        )
        for ((idx, bad) in badManifests.withIndex()) {
            fetcherResponse = { bad }
            try {
                r.checkModelUpdates()
                fail("bad manifest #$idx accepted")
            } catch (_: ModelRepositoryException.UpdateManifest) { }
            assertFalse("bad manifest #$idx saved", saved.exists())
            assertEquals(gen, r.modelGeneration())
            assertArrayEquals(specs.first().v1.raw, File(dir, "p1.tzf").readBytes())
            assertTrue(r.installed("p1")!!.sha256 == specs.first().v1.shaRaw)
        }
        // Manifest rollback (older manifestVersion than already accepted) is rejected.
        fetcherResponse = { manifestOf(2, true, "srev2", "trev2", baseV2) }
        assertTrue(r.checkModelUpdates() is ModelUpdateCheck.Available)
        fetcherResponse = { manifestOf(1, false, "srev1", "trev1", baseV1) }
        try { r.checkModelUpdates(); fail("rollback accepted") } catch (e: ModelRepositoryException.UpdateManifest) { assertTrue(e.message!!.contains("older than accepted")) }
        assertArrayEquals(specs.first().v1.raw, File(dir, "p1.tzf").readBytes())
        // Same manifestVersion with different content is rejected (must bump version).
        fetcherResponse = { manifestOf(2, true, "srev2", "trev2", baseV2).replace("\"modelRevision\":\"srev2\"", "\"modelRevision\":\"srev3\"") }
        try { r.checkModelUpdates(); fail("same-version mutation accepted") } catch (e: ModelRepositoryException.UpdateManifest) { assertTrue(e.message!!.contains("without a version bump")) }
        fetcherResponse = { manifestOf(2, true, "srev2", "trev2", baseV2) }
        // Unknown future asset id is ignored safely; known updates still work.
        fetcherResponse = { manifestOf(3, true, "srev2", "trev2", baseV2, extraTranslationAsset = "tt_future") }
        val check = r.checkModelUpdates() as ModelUpdateCheck.Available
        assertTrue(check.updates.none { it.assetId == "tt_future" })
        assertFalse(File(dir, "future.ttpack").exists())
        // Corrupt saved manifest on disk is ignored and repository falls back to embedded descriptors.
        val dir2 = File(dir, "corrupt-saved").apply { mkdirs() }
        File(dir2, "model-update-manifest.json").writeText("{corrupt")
        val r2 = DefaultModelRepository(asrCatalog, dir2, baseV1, true, Downloader(), null, { Long.MAX_VALUE }, Dispatchers.IO, trCatalog,
            "https://updates.example/manifest.json", ManifestFetcher { manifestOf(1, false, "srev1", "trev1", baseV1) })
        assertTrue(r2.checkModelUpdates() is ModelUpdateCheck.UpToDate)
    }

    @Test fun updatedManifestOverridesFutureDownloadsAndUnchangedRevisionReceipts() = runBlocking {
        val r = repo()
        // Install only tinylid (unchanged content in v2) and verify check rewrites its receipt revision.
        r.ensureComponent("tinylid")
        val check = r.checkModelUpdates()
        assertEquals(ModelUpdateCheck.UpToDate(2), check)
        assertTrue(File(dir, "tinylid.bin.meta").readText().contains("\"revision\":\"srev2\""))
        assertTrue(r.installed("tinylid") != null)
        // tinypar was not installed, so it is not an update, but its descriptor now points to v2.
        requests.clear()
        val tinypar = r.ensureComponent("tinypar")
        assertTrue(tinypar.sha256 == specs.first { it.id == "tinypar" }.v2.shaRaw)
        assertTrue(requests.any { it == "/v2/tinypar.tpar.gz" })
    }

    @Test fun translationPairBatchFailureRollsBackWholeSetAndStaysUsable() = runBlocking {
        val r = repo()
        r.ensureTranslateAsset("core")
        r.ensureTranslateAsset("tt_xx")
        r.ensureTranslateAsset("tt_xx_in")
        r.ensureTranslateAsset("tt_yy")
        r.ensureTranslateAsset("tt_yy_out")
        assertTrue(r.translatePairInstalled(Language.of("xx"), Language.of("yy")))
        // Corrupt the last changed decoder pack so core/tt_xx are already replaced before failure.
        routes["/v2/yy_out.ttpack.gz"] = ByteArray(specs.first { it.id == "tt_yy_out" }.v2.gz.size)
        val plan = r.checkModelUpdates() as ModelUpdateCheck.Available
        assertTrue(plan.updates.map { it.assetId }.containsAll(listOf("core", "tt_xx", "tt_yy_out")))
        try { r.applyModelUpdates(plan.updates); fail("expected failure") } catch (e: ModelRepositoryException.CorruptAsset) { assertEquals("tt_yy_out", e.assetId) }
        // Every pack of the pair is back on v1 (no mixed core/encoder/decoder set).
        for (id in listOf("core", "tt_xx", "tt_xx_in", "tt_yy", "tt_yy_out")) {
            val spec = specs.first { it.id == id }
            assertArrayEquals("$id raw", spec.v1.raw, File(dir, spec.file).readBytes())
            assertEquals(spec.v1.shaRaw, r.installed(id)!!.sha256)
        }
        assertTrue(r.translatePairInstalled(Language.of("xx"), Language.of("yy")))
        routes["/v2/yy_out.ttpack.gz"] = specs.first { it.id == "tt_yy_out" }.v2.gz
        requests.clear()
        // Old pair files are still returned offline without any download.
        val files = r.translateFiles(Language.of("xx"), Language.of("yy"))!!
        assertTrue(requests.isEmpty())
        assertArrayEquals(specs.first { it.id == "core" }.v1.raw, files.core.readBytes())
        assertArrayEquals(specs.first { it.id == "tt_yy_out" }.v1.raw, files.targetOutput.readBytes())
        // Retry applies the full batch atomically.
        val retry = r.checkModelUpdates() as ModelUpdateCheck.Available
        assertEquals(plan.updates.map { it.assetId }, retry.updates.map { it.assetId })
        assertEquals(plan.updates.size, r.applyModelUpdates(retry.updates))
        assertArrayEquals(specs.first { it.id == "core" }.v2.raw, File(dir, "core.ttpack").readBytes())
        assertArrayEquals(specs.first { it.id == "tt_yy_out" }.v2.raw, File(dir, "yy_out.ttpack").readBytes())
        assertTrue(r.translatePairInstalled(Language.of("xx"), Language.of("yy")))
    }

    @Test fun deletedAssetStalePlanAndDuplicatePlanRejectedWithoutResurrection() = runBlocking {
        val r = repo()
        r.ensurePack("p1"); r.ensureComponent("vad")
        val plan = r.checkModelUpdates() as ModelUpdateCheck.Available
        // duplicate ids in plan reject
        try { r.applyModelUpdates(listOf(plan.updates[0], plan.updates[0])); fail() } catch (e: ModelRepositoryException.InvalidInput) { assertTrue(e.message!!.contains("Duplicate")) }
        // deleting an updated asset after check makes its plan stale (never resurrect a deleted model)
        assertTrue(r.deletePack("p1"))
        assertFalse(File(dir, "p1.tzf").exists())
        val vadOnly = plan.updates.filter { it.assetId == "vad" }
        // A plan that includes the deleted p1 must be rejected before touching anything.
        try { r.applyModelUpdates(plan.updates); fail() } catch (e: ModelRepositoryException.CorruptAsset) { assertEquals("p1", e.assetId) }
        assertFalse(File(dir, "p1.tzf").exists())
        assertArrayEquals(specs.first { it.id == "vad" }.v1.raw, File(dir, "vad.onnx").readBytes())
        // Plan containing only still-installed vad still matches manifest/revision and applies.
        assertEquals(1, r.applyModelUpdates(vadOnly))
        assertArrayEquals(specs.first { it.id == "vad" }.v2.raw, File(dir, "vad.onnx").readBytes())
        assertFalse(File(dir, "p1.tzf").exists())
    }

    @Test fun legacyReceiptWithoutRawSizeVerifiesHashAndBackupsRecoverOnStartup() = runBlocking {
        val r = repo()
        val inst = r.ensurePack("p1")
        // Legacy receipt format (no rawSize) + truncated file: usable fallback must hash-verify and re-download.
        File(dir, "p1.tzf").writeBytes(ByteArray(3))
        File(dir, "p1.tzf.meta").writeText("{\"id\":\"p1\",\"sha256Gz\":\"${specs.first().v1.shaGz}\",\"sha256Raw\":\"${specs.first().v1.shaRaw}\",\"revision\":\"srev1\"}\n")
        requests.clear()
        val healed = r.ensurePack("p1")
        assertArrayEquals(specs.first().v1.raw, File(healed.path).readBytes())
        assertTrue(requests.contains("/v1/p1.tzf.gz"))
        assertTrue(File(dir, "p1.tzf.meta").readText().contains("\"rawSize\":${specs.first().v1.raw.size}"))
        // Simulate an interrupted atomic replace left in .tmp: new final+meta written but old backups remain.
        val spec = specs.first()
        val tmp = File(dir, ".tmp").apply { mkdirs() }
        File(tmp, "p1.tzf.backup").writeBytes(spec.v1.raw)
        File(tmp, "p1.tzf.meta.backup").writeText("{\"id\":\"p1\",\"sha256Gz\":\"${spec.v1.shaGz}\",\"sha256Raw\":\"${spec.v1.shaRaw}\",\"revision\":\"srev1\",\"rawSize\":${spec.v1.raw.size}}\n")
        File(dir, "p1.tzf").writeBytes(spec.v2.raw)
        File(dir, "p1.tzf.meta").writeText("{\"id\":\"p1\",\"sha256Gz\":\"${spec.v2.shaGz}\",\"sha256Raw\":\"${spec.v2.shaRaw}\",\"revision\":\"srev2\",\"rawSize\":${spec.v2.raw.size}}\n")
        val restarted = repo()
        // Startup rollback restores the previous consistent raw+meta pair and removes backups.
        assertArrayEquals(spec.v1.raw, File(dir, "p1.tzf").readBytes())
        assertEquals(spec.v1.shaRaw, restarted.installed("p1")!!.sha256)
        assertFalse(File(tmp, "p1.tzf.backup").exists())
        assertFalse(File(tmp, "p1.tzf.meta.backup").exists())
        assertNotNull(inst)
    }

    @Test fun stalePartFromDifferentTargetHashIsDiscardedBeforeDownload() = runBlocking {
        val r = repo()
        val asset = asrCatalog.asset("p1")!!
        val tmp = File(dir, ".tmp").apply { mkdirs() }
        // Partial file left from a different target hash (old manifest) with matching sidecar stamp.
        val part = File(tmp, "p1.tzf.gz.part")
        part.writeBytes(ByteArray(40) { 7 })
        File(tmp, "p1.tzf.gz.part.sha256").writeText("0".repeat(64))
        val installed = r.ensurePack("p1")
        assertArrayEquals(specs.first().v1.raw, File(installed.path).readBytes())
        assertFalse(part.exists())
        assertFalse(File(tmp, "p1.tzf.gz.part.sha256").exists())
        assertTrue(asset.sha256Gz.isNotBlank())
    }


    @Test fun staleSecondRepositoryReloadsManifestMetadataAfterExternalUpdate() = runBlocking {
        val r = repo()
        r.ensurePack("p1"); r.ensureComponent("vad")
        // A second repository instance (like a long-lived keyboard service) created before the update.
        val imeRepo = repo()
        val plan = r.checkModelUpdates() as ModelUpdateCheck.Available
        assertEquals(2, r.applyModelUpdates(plan.updates))
        assertTrue(File(dir, "model-update-manifest.json").isFile)
        imeRepo.refreshModelMetadata()
        assertEquals(specs.first { it.id == "p1" }.v2.shaRaw, imeRepo.installed("p1")!!.sha256)
        assertTrue(imeRepo.modelGeneration() > 0L)
        requests.clear()
        val p1 = imeRepo.ensurePack("p1")
        assertEquals(specs.first { it.id == "p1" }.v2.shaRaw, p1.sha256)
        assertTrue(requests.isEmpty())
    }

    @Test fun clearAllDuringInFlightDownloadPreventsResurrection() = runBlocking {
        val r = repo()
        val started = CountDownLatch(1); val release = CountDownLatch(1)
        blockPath = "/v1/p1.tzf.gz"; blockStarted = started; blockRelease = release
        val job = async(Dispatchers.IO) {
            try { r.ensurePack("p1"); "ok" } catch (_: Throwable) { "err" }
        }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        assertTrue(r.clearAll())
        release.countDown()
        val outcome = job.await()
        assertEquals("err", outcome)
        assertFalse(File(dir, "p1.tzf").exists())
        assertFalse(File(dir, "p1.tzf.meta").exists())
        val tmp = File(dir, ".tmp")
        assertTrue(tmp.listFiles()?.none { it.name.contains("p1.tzf") } != false)
    }


    @Test fun cancellationDuringSecondAssetRollsBackFirstAtomically() = runBlocking {
        val r = repo()
        r.ensurePack("p1"); r.ensureComponent("vad")
        val plan = r.checkModelUpdates() as ModelUpdateCheck.Available
        assertEquals(listOf("p1", "vad"), plan.updates.map { it.assetId })
        val started = CountDownLatch(1); val release = CountDownLatch(1)
        blockPath = "/v2/vad.onnx.gz"; blockStarted = started; blockRelease = release
        val job = async(Dispatchers.IO) {
            r.applyModelUpdates(plan.updates)
        }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        job.cancel()
        release.countDown()
        job.join()
        assertTrue(job.isCancelled)
        // The first asset (p1) must be rolled back to v1 too.
        assertArrayEquals(specs.first { it.id == "p1" }.v1.raw, File(dir, "p1.tzf").readBytes())
        assertArrayEquals(specs.first { it.id == "vad" }.v1.raw, File(dir, "vad.onnx").readBytes())
        assertTrue(r.resolve(Language.of("asrxx")) is com.tinyasr.sample.domain.ModelResolution.Ready)
        assertTrue(File(dir, ".tmp").listFiles()?.none { it.name.endsWith(".backup") } != false)
        // A later check still reports both updates (nothing was half-committed).
        val retry = r.checkModelUpdates() as ModelUpdateCheck.Available
        assertEquals(listOf("p1", "vad"), retry.updates.map { it.assetId })
    }

    @Test fun newRepositoryDuringBatchDoesNotRollBackUncommittedBackups() = runBlocking {
        val r = repo()
        r.ensurePack("p1"); r.ensureComponent("vad")
        val plan = r.checkModelUpdates() as ModelUpdateCheck.Available
        assertEquals(listOf("p1", "vad"), plan.updates.map { it.assetId })
        val started = CountDownLatch(1); val release = CountDownLatch(1)
        blockPath = "/v2/vad.onnx.gz"; blockStarted = started; blockRelease = release
        val job = async(Dispatchers.IO) { r.applyModelUpdates(plan.updates) }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        // p1 is replaced and its backup is intentionally kept until the batch commits.
        assertArrayEquals(specs.first { it.id == "p1" }.v2.raw, File(dir, "p1.tzf").readBytes())
        // A second repository constructed mid-batch must not treat live backups as crash leftovers.
        val second = repo()
        assertArrayEquals(specs.first { it.id == "p1" }.v2.raw, File(dir, "p1.tzf").readBytes())
        release.countDown()
        assertEquals(2, job.await())
        assertArrayEquals(specs.first { it.id == "p1" }.v2.raw, File(dir, "p1.tzf").readBytes())
        assertArrayEquals(specs.first { it.id == "vad" }.v2.raw, File(dir, "vad.onnx").readBytes())
        assertTrue(File(dir, ".tmp").listFiles()?.none { it.name.endsWith(".backup") } != false)
        assertTrue(second.resolve(Language.of("asrxx")) is com.tinyasr.sample.domain.ModelResolution.Ready)
    }


    @Test fun staleSecondRepositoryCannotRollbackNewerPersistedManifest() = runBlocking {
        val v2 = manifestV2
        val v1 = manifestOf(version = 1, useV2 = false, speechRev = "srev1", transRev = "trev1", base = baseV1)
        // Both instances are created before the newer manifest is accepted, as MainViewModel and
        // VoiceImeService would be in the same process.
        val rA = repo(fetcher = ManifestFetcher { v2 })
        val rB = repo(fetcher = ManifestFetcher { v1 })
        rA.ensurePack("p1")
        val available = rA.checkModelUpdates() as ModelUpdateCheck.Available
        assertTrue(available.manifestVersion == 2 && available.updates.isNotEmpty())
        try {
            rB.checkModelUpdates()
            fail("stale repository accepted a rolled-back manifest")
        } catch (e: ModelRepositoryException.UpdateManifest) {
            assertTrue(e.message!!, e.message!!.contains("older than accepted 2"))
        }
        assertTrue(File(dir, "model-update-manifest.json").readText().contains("\"manifestVersion\":2"))
    }

    @Test fun startupRecoversUncommittedBatchJournalAndFinishesCommittedCleanup() = runBlocking {
        val r = repo()
        r.ensurePack("p1"); r.ensureComponent("vad")
        val p1Old = File(dir, "p1.tzf").readBytes()
        val p1MetaOld = File(dir, "p1.tzf.meta").readBytes()
        val p1New = specs.first { it.id == "p1" }.v2.raw
        val p1Spec = specs.first { it.id == "p1" }
        val catalog = asrCatalog
        val store = ModelStore(dir, catalog, trCatalog.assets, trCatalog.upstream.revision)
        val p1Asset = store.asset("p1")!!
        // Simulate a crash mid-batch: journal active, p1 replaced, old raw+meta kept as backups.
        store.writeBatchJournal(listOf("p1.tzf", "vad.onnx"))
        store.backupFile(p1Asset).writeBytes(p1Old)
        store.metaBackupFile(p1Asset).writeBytes(p1MetaOld)
        File(dir, "p1.tzf").writeBytes(p1New)
        File(dir, "p1.tzf.meta").writeText("corrupt-new-meta")
        // Constructing a repository runs startup recovery: the whole batch rolls back to old p1.
        repo()
        assertArrayEquals(p1Old, File(dir, "p1.tzf").readBytes())
        assertArrayEquals(p1MetaOld, File(dir, "p1.tzf.meta").readBytes())
        assertFalse(File(dir, ".tmp/update-batch.journal").exists())
        assertTrue(File(dir, ".tmp").listFiles()?.none { it.name.endsWith(".backup") } != false)

        // Committed marker: the new file must survive and backups are only cleaned up.
        val store2 = ModelStore(dir, catalog, trCatalog.assets, trCatalog.upstream.revision)
        store2.writeBatchJournal(listOf("p1.tzf"))
        store2.backupFile(p1Asset).writeBytes(p1Old)
        store2.metaBackupFile(p1Asset).writeBytes(p1MetaOld)
        File(dir, "p1.tzf").writeBytes(p1New)
        store2.markBatchCommitted()
        repo()
        assertArrayEquals(p1New, File(dir, "p1.tzf").readBytes())
        assertFalse(File(dir, ".tmp/update-batch.committed").exists())
        assertFalse(File(dir, ".tmp/update-batch.journal").exists())
        assertTrue(File(dir, ".tmp").listFiles()?.none { it.name.endsWith(".backup") } != false)
    }

    @Test fun installedModelInfosLabelsSpeechAndTranslationAssets() = runBlocking {
        val r = repo()
        r.ensurePack("p1")
        val files = r.translateFiles(Language.of("xx"), Language.of("yy"))
        assertNotNull(files)
        val infos = r.installedModelInfos()
        val ids = infos.map { it.assetId }.toSet()
        assertTrue(ids.containsAll(setOf("p1", "core", "tt_xx", "tt_xx_in", "tt_yy", "tt_yy_out")))
        assertTrue(infos.first { it.assetId == "p1" }.displayName.contains("speech model"))
        assertTrue(infos.first { it.assetId == "core" }.displayName.contains("Translation core"))
        val enc = infos.first { it.assetId == "tt_xx_in" }
        assertTrue(enc.translation && enc.kind.contains("encoder") && enc.bytes > 0)
        val lang = infos.first { it.assetId == "tt_xx" }
        assertTrue(lang.translation && lang.displayName.contains("Test X"))
    }
}

private data class Blob(val raw: ByteArray, val gz: ByteArray) {
    val shaRaw: String get() = sha(raw)
    val shaGz: String get() = sha(gz)
}
private fun sha(b: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
private fun blob(seed: Int, size: Int): Blob {
    val raw = ByteArray(size) { i -> ((i * 31 + seed * 17) % 251).toByte() }
    val gz = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(raw) } }.toByteArray()
    return Blob(raw, gz)
}
