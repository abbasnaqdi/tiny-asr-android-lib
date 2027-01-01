package com.tinyasr.sample.data.model

import com.tinyasr.sample.domain.InstalledModel
import com.tinyasr.sample.domain.ModelRepository
import com.tinyasr.sample.domain.ModelRepositoryException
import com.tinyasr.sample.domain.ModelResolution
import com.tinyasr.sample.domain.ModelUpdateCheck
import com.tinyasr.sample.domain.ModelUpdateInfo
import com.tinyasr.sample.domain.DownloadProgress
import com.tinyasr.sample.domain.UpdateChannel
import com.tinyasr.sample.domain.BETA_UPDATE_MANIFEST_URL
import com.tinyasr.sample.domain.STABLE_UPDATE_MANIFEST_URL
import com.tinyasr.sample.domain.manifestUrlForChannel
import com.tinyasr.android.Language
import com.tinyasr.android.TinyAsrCatalog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.InputStream
import java.util.concurrent.atomic.AtomicInteger

class ModelUpdateWorkerTest {
    private val catalog: TinyAsrCatalog = com.tinyasr.android.loadTinyAsrCatalog()

    private class FakeRepo(private val cat: TinyAsrCatalog) : ModelRepository {
        override val catalog: TinyAsrCatalog = cat
        override val modelDirectory: File = File("/tmp/worker-test")
        override val progress: StateFlow<DownloadProgress?> = MutableStateFlow(null)
        var configured = true
        var bytes = 1000L
        var checkResult: ModelUpdateCheck = ModelUpdateCheck.UpToDate(1)
        var checkError: Throwable? = null
        var applyError: Throwable? = null
        var applyCount = 0
        var applyBlock: (suspend () -> Unit)? = null
        override var updatesConfigured: Boolean = true
        override fun resolve(language: Language, packId: String?): ModelResolution = ModelResolution.Unsupported(language.code)
        override fun installed(assetId: String): InstalledModel? = null
        override fun installedPacks(): List<String> = emptyList()
        override fun cacheSizeBytes(): Long = bytes
        override suspend fun ensurePack(packId: String, onProgress: (DownloadProgress) -> Unit): InstalledModel = error("unused")
        override suspend fun ensureComponent(componentId: String, onProgress: (DownloadProgress) -> Unit): InstalledModel = error("unused")
        override suspend fun installFromFile(assetId: String, source: File, onProgress: (DownloadProgress) -> Unit): InstalledModel = error("unused")
        override suspend fun installFromUrl(assetId: String, url: String, onProgress: (DownloadProgress) -> Unit): InstalledModel = error("unused")
        override suspend fun installFromStream(assetId: String, input: InputStream, onProgress: (DownloadProgress) -> Unit): InstalledModel = error("unused")
        override suspend fun installFromAssets(assetPath: String, onProgress: (DownloadProgress) -> Unit): InstalledModel = error("unused")
        override fun delete(assetId: String): Boolean = false
        override fun deletePack(packId: String): Boolean = false
        override fun clearAll(): Boolean = false
        override suspend fun checkModelUpdates(): ModelUpdateCheck {
            checkError?.let { throw it }
            return checkResult
        }
        override suspend fun applyModelUpdates(updates: List<ModelUpdateInfo>, onProgress: (com.tinyasr.sample.domain.ModelUpdateProgress) -> Unit): Int {
            applyBlock?.let { it() }
            applyError?.let { throw it }
            updates.forEachIndexed { i, u ->
                onProgress(com.tinyasr.sample.domain.ModelUpdateProgress(u.assetId, i, updates.size, 0.5f, (i + 0.5f) / updates.size, 400, 800, com.tinyasr.sample.domain.DownloadPhase.DOWNLOADING))
            }
            applyCount++
            return updates.size
        }
    }

    private fun plan() = ModelUpdateCheck.Available(listOf(ModelUpdateInfo("p1", "a", "b", 100, 120, false)), 100, 2)

    @Test fun channelsSelectExpectedManifestUrls() {
        assertEquals(STABLE_UPDATE_MANIFEST_URL, manifestUrlForChannel(UpdateChannel.Stable))
        assertEquals(BETA_UPDATE_MANIFEST_URL, manifestUrlForChannel(UpdateChannel.Beta))
        assertTrue(BETA_UPDATE_MANIFEST_URL.endsWith("-beta.json"))
        assertEquals(UpdateChannel.Stable, UpdateChannel.fromCode(null))
        assertEquals(UpdateChannel.Stable, UpdateChannel.fromCode("unknown"))
        assertEquals(UpdateChannel.Beta, UpdateChannel.fromCode("BETA"))
        assertEquals("stable", UpdateChannel.fromCode("stable").code)
    }

    @Test fun executeSkipsWhenDisabledUnconfiguredOrNoModels() = runBlocking {
        val r = FakeRepo(catalog)
        assertEquals(ModelUpdateRunResult.Ignored, executeModelUpdate(r, autoEnabled = false))
        r.updatesConfigured = false
        assertEquals(ModelUpdateRunResult.Ignored, executeModelUpdate(r, autoEnabled = true))
        r.updatesConfigured = true; r.bytes = 0
        assertEquals(ModelUpdateRunResult.Ignored, executeModelUpdate(r, autoEnabled = true))
    }

    @Test fun executeUpToDateUpdateProgressAndFailures() = runBlocking {
        val r = FakeRepo(catalog)
        var checkCalls = 0
        r.checkResult = ModelUpdateCheck.UpToDate(3)
        assertEquals(ModelUpdateRunResult.UpToDate, executeModelUpdate(r, true) { checkCalls++ })
        assertEquals(0, checkCalls)
        r.checkResult = plan()
        val progress = ArrayList<Float>()
        assertEquals(ModelUpdateRunResult.Updated(1), executeModelUpdate(r, true) { progress.add(it.overallFraction) })
        assertEquals(listOf(0.5f), progress)
        assertEquals(1, r.applyCount)
        // Permanent manifest failures return Failed; transient network/apply failures return Retry.
        r.checkError = ModelRepositoryException.UpdateManifest("bad")
        val failed = executeModelUpdate(r, true) as ModelUpdateRunResult.Failed
        assertTrue(failed.message.contains("bad"))
        r.checkError = ModelRepositoryException.UpdateRequired("new app")
        assertTrue(executeModelUpdate(r, true) is ModelUpdateRunResult.Failed)
        r.checkError = ModelRepositoryException.Download("manifest", "offline")
        assertTrue(executeModelUpdate(r, true) is ModelUpdateRunResult.Retry)
        r.checkError = null
        r.applyError = ModelRepositoryException.UpdateManifest("stale plan")
        assertTrue(executeModelUpdate(r, true) is ModelUpdateRunResult.Failed)
        r.applyError = ModelRepositoryException.Download("p1", "net")
        assertTrue(executeModelUpdate(r, true) is ModelUpdateRunResult.Retry)
        r.applyError = null
    }

    @Test fun cancellationDuringCheckOrApplyIsRethrown() = runBlocking {
        val r = FakeRepo(catalog)
        r.checkResult = plan()
        r.applyBlock = { throw CancellationException("apply cancelled") }
        try {
            executeModelUpdate(r, true)
            fail("expected cancellation")
        } catch (e: CancellationException) { assertEquals("apply cancelled", e.message) }
        // Cancellation from check as well.
        val r2 = FakeRepo(catalog)
        r2.checkError = CancellationException("check cancelled")
        try { executeModelUpdate(r2, true); fail() } catch (e: CancellationException) { assertEquals("check cancelled", e.message) }
    }
}
