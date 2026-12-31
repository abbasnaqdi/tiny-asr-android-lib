package com.tinyasr.sample.data.model

import com.tinyasr.android.AssetDescriptor
import com.tinyasr.android.Language
import com.tinyasr.android.ModelFiles
import com.tinyasr.android.ModelSource
import com.tinyasr.sample.domain.*
import com.tinyasr.android.TinyAsrCatalog
import com.tinyasr.android.TinyTranslateCatalog
import com.tinyasr.android.TranslateFiles
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.MalformedURLException
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

internal const val STORAGE_SLACK_BYTES = 8L * 1024 * 1024

class DefaultModelRepository(
    override val catalog: TinyAsrCatalog,
    override val modelDirectory: File,
    private val baseUrl: String,
    private val networkAllowed: Boolean,
    private val downloader: Downloader,
    private val assetOpener: ((String) -> InputStream)?,
    private val spaceProvider: (File) -> Long,
    private val ioDispatcher: CoroutineDispatcher,
    override val translateCatalog: TinyTranslateCatalog? = null,
) : ModelRepository {
    private val store = ModelStore(
        modelDirectory, catalog,
        translateCatalog?.assets ?: emptyMap(),
        translateCatalog?.upstream?.revision,
    )
    private val installer = ModelInstaller(store)
    private val locks = ConcurrentHashMap<String, Mutex>()
    private val callbacks = HashMap<String, MutableList<(DownloadProgress) -> Unit>>()
    private val callbacksLock = Any()
    private val _progress = kotlinx.coroutines.flow.MutableStateFlow<DownloadProgress?>(null)
    override val progress: kotlinx.coroutines.flow.StateFlow<DownloadProgress?> = _progress

    init {
        validateBaseUrl(baseUrl)
        translateCatalog?.upstream?.downloadBase?.let { validateBaseUrl(it) }
    }

    private fun validateBaseUrl(url: String) {
        val u = try { URL(url) } catch (e: MalformedURLException) { throw ModelRepositoryException.InvalidInput("Invalid download base URL: $url") }
        if (u.protocol == "https") return
        if (u.protocol == "http" && u.host in setOf("127.0.0.1", "localhost", "10.0.2.2")) return
        throw ModelRepositoryException.InvalidInput("Insecure download base URL: $url")
    }

    private fun findAsset(assetId: String): AssetDescriptor? =
        catalog.asset(assetId) ?: translateCatalog?.asset(assetId)

    private fun requireAsset(assetId: String): AssetDescriptor =
        findAsset(assetId) ?: throw ModelRepositoryException.InvalidInput("Unknown asset: $assetId")

    private fun register(assetId: String, cb: (DownloadProgress) -> Unit) {
        synchronized(callbacksLock) { callbacks.getOrPut(assetId) { ArrayList() }.add(cb) }
    }

    private fun unregister(assetId: String, cb: (DownloadProgress) -> Unit) {
        synchronized(callbacksLock) {
            val list = callbacks[assetId] ?: return
            val it = list.listIterator()
            while (it.hasNext()) if (it.next() === cb) { it.remove(); break }
            if (list.isEmpty()) callbacks.remove(assetId)
        }
    }

    private fun emit(p: DownloadProgress) {
        _progress.value = if (p.phase == DownloadPhase.DONE) null else p
        val list = synchronized(callbacksLock) { callbacks[p.assetId]?.toList() } ?: return
        for (cb in list) {
            try { cb(p) } catch (_: Throwable) { /* user callbacks must not break a shared download */ }
        }
    }

    private fun progress(asset: AssetDescriptor, got: Long, phase: DownloadPhase): DownloadProgress {
        val total = if (phase == DownloadPhase.INSTALLING || phase == DownloadPhase.DONE) asset.rawBytes else asset.gzipBytes
        val fraction = if (total > 0) (got.toDouble() / total).toFloat().coerceIn(0f, 1f) else 0f
        return DownloadProgress(asset.id, got, total, fraction, phase)
    }

    private fun checkStorage(asset: AssetDescriptor, extraBytes: Long = 0L) {
        modelDirectory.mkdirs()
        val available = spaceProvider(modelDirectory)
        val required = asset.gzipBytes + asset.rawBytes + STORAGE_SLACK_BYTES + extraBytes
        if (available < required) throw ModelRepositoryException.InsufficientStorage(required, available)
    }

    /** Returns (stream, isGzip) for a bundled asset; tries the `.gz` name first, then the raw name. */
    private fun openBundled(asset: AssetDescriptor): Pair<InputStream, Boolean>? {
        val opener = assetOpener ?: return null
        val gz = try { opener("models/${asset.downloadFile}") } catch (_: IOException) { null }
        if (gz != null) return gz to true
        val raw = try { opener("models/${asset.file}") } catch (_: IOException) { null }
        if (raw != null) return raw to false
        return null
    }

    /** Verifies and installs a raw (already decompressed) bundled stream using the catalog's raw SHA-256. */
    private fun installRawBundled(asset: AssetDescriptor, input: InputStream, partFile: File, check: () -> Unit) {
        val installing = store.installingFile(asset)
        installing.parentFile?.mkdirs()
        try {
            val md = java.security.MessageDigest.getInstance("SHA-256")
            var total = 0L
            installing.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    check()
                    val n = try { input.read(buf) } catch (e: IOException) { throw ModelRepositoryException.CorruptAsset(asset.id, "cannot read bundled asset: ${e.message}") }
                    if (n < 0) break
                    total += n
                    if (total > asset.rawBytes) throw ModelRepositoryException.CorruptAsset(asset.id, "bundled payload exceeds expected ${asset.rawBytes} bytes")
                    md.update(buf, 0, n)
                    out.write(buf, 0, n)
                    emit(DownloadProgress(asset.id, total, asset.rawBytes, (total.toDouble() / asset.rawBytes).toFloat().coerceIn(0f, 1f), DownloadPhase.DOWNLOADING))
                }
                out.flush()
            }
            if (total != asset.rawBytes) throw ModelRepositoryException.CorruptAsset(asset.id, "bundled raw size mismatch: got $total, expected ${asset.rawBytes}")
            if (!Hashing.hex(md.digest()).equals(asset.sha256Raw, ignoreCase = true)) throw ModelRepositoryException.CorruptAsset(asset.id, "bundled raw sha256 mismatch")
            atomicMove(installing, store.finalFile(asset))
            try { store.writeMeta(asset) } catch (e: IOException) {
                store.finalFile(asset).delete()
                throw ModelRepositoryException.CorruptAsset(asset.id, "metadata write failed: ${e.message}")
            }
            partFile.delete()
        } catch (e: ModelRepositoryException) {
            installing.delete()
            throw e
        } catch (e: IOException) {
            installing.delete()
            throw ModelRepositoryException.CorruptAsset(asset.id, "bundled install failed: ${e.message}")
        } catch (t: Throwable) {
            installing.delete()
            throw t
        }
    }

    private suspend fun ensureAsset(assetId: String, onProgress: (DownloadProgress) -> Unit = {}): InstalledModel {
        val asset = requireAsset(assetId)
        register(assetId, onProgress)
        try {
            store.installed(asset)?.let { return it }
            val lock = locks.computeIfAbsent(assetId) { Mutex() }
            return lock.withLock {
                store.installed(asset)?.let { return@withLock it }
                val bundled = openBundled(asset)
                if (bundled != null) {
                    val (stream, isGzip) = bundled
                    val context = currentCoroutineContext()
                    return@withLock withContext(ioDispatcher) {
                        val check = { context.ensureActive() }
                        check()
                        checkStorage(asset)
                        val part = store.partFile(asset)
                        emit(progress(asset, 0, DownloadPhase.CONNECTING))
                        stream.use {
                            if (isGzip) {
                                try { copyToPart(asset, it, part, check) } catch (e: ModelRepositoryException.InvalidInput) {
                                    throw ModelRepositoryException.CorruptAsset(asset.id, "bundled asset unreadable: ${e.message}")
                                }
                                check()
                                installVerified(asset, part)
                            } else {
                                emit(progress(asset, asset.rawBytes, DownloadPhase.INSTALLING))
                                installRawBundled(asset, it, part, check)
                                emit(progress(asset, asset.rawBytes, DownloadPhase.DONE))
                                store.installed(asset) ?: throw ModelRepositoryException.CorruptAsset(asset.id, "installed file missing")
                            }
                        }
                    }
                }
                if (!networkAllowed) throw ModelRepositoryException.ModelMissing(assetId)
                val context = currentCoroutineContext()
                withContext(ioDispatcher) {
                    val check = { context.ensureActive() }
                    check()
                    checkStorage(asset)
                    val part = store.partFile(asset)
                    emit(progress(asset, if (part.isFile) part.length() else 0L, DownloadPhase.CONNECTING))
                    try {
                        downloader.download(asset, asset.downloadBase ?: baseUrl, part,
                            onProgress = { got, _ -> emit(DownloadProgress(asset.id, got, asset.gzipBytes, if (asset.gzipBytes > 0) (got.toDouble() / asset.gzipBytes).toFloat().coerceIn(0f, 1f) else 0f, DownloadPhase.DOWNLOADING)) },
                            checkCancelled = check)
                    } catch (e: DownloadException) {
                        throw ModelRepositoryException.Download(asset.id, e.message ?: "download failed", e)
                    }
                    installVerified(asset, part)
                }
            }
        } finally {
            unregister(assetId, onProgress)
        }
    }

    private fun installVerified(asset: AssetDescriptor, part: File): InstalledModel {
        emit(progress(asset, asset.gzipBytes, DownloadPhase.VERIFYING))
        emit(progress(asset, asset.rawBytes, DownloadPhase.INSTALLING))
        val installed = try {
            installer.verifyAndInstall(asset, part)
        } catch (e: ModelRepositoryException.CorruptAsset) {
            part.delete()
            throw e
        }
        emit(progress(asset, asset.rawBytes, DownloadPhase.DONE))
        return installed
    }

    override suspend fun ensurePack(packId: String, onProgress: (DownloadProgress) -> Unit): InstalledModel {
        if (catalog.packsById[packId] == null) throw ModelRepositoryException.InvalidInput("Unknown model pack: $packId")
        return ensureAsset(packId, onProgress)
    }

    override suspend fun ensureComponent(componentId: String, onProgress: (DownloadProgress) -> Unit): InstalledModel {
        val c = catalog.assets[componentId]
        if (c == null || catalog.packsById.containsKey(componentId)) {
            throw ModelRepositoryException.InvalidInput("Unknown component: $componentId")
        }
        return ensureAsset(componentId, onProgress)
    }

    override suspend fun installFromFile(assetId: String, source: File, onProgress: (DownloadProgress) -> Unit): InstalledModel {
        val asset = requireAsset(assetId)
        if (!source.isFile) throw ModelRepositoryException.InvalidInput("Source file not found: ${source.path}")
        if (source.length() > asset.gzipBytes) throw ModelRepositoryException.InvalidInput("Source file larger than expected (${asset.gzipBytes} bytes)")
        return installLocal(asset, onProgress) { part, check ->
            emit(progress(asset, 0, DownloadPhase.CONNECTING))
            val input = try { java.io.FileInputStream(source) } catch (e: IOException) {
                throw ModelRepositoryException.InvalidInput("Cannot read source file: ${e.message}")
            }
            input.use { copyToPart(asset, it, part, check) }
        }
    }

    override suspend fun installFromUrl(assetId: String, url: String, onProgress: (DownloadProgress) -> Unit): InstalledModel {
        val asset = requireAsset(assetId)
        register(assetId, onProgress)
        try {
            val lock = locks.computeIfAbsent(assetId) { Mutex() }
            return lock.withLock {
                store.installed(asset)?.let { return@withLock it }
                if (!networkAllowed) throw ModelRepositoryException.ModelMissing(assetId)
                val context = currentCoroutineContext()
                withContext(ioDispatcher) {
                    val check = { context.ensureActive() }
                    check()
                    checkStorage(asset)
                    val part = store.partFile(asset)
                    emit(progress(asset, 0, DownloadPhase.CONNECTING))
                    try {
                        downloader.downloadFrom(url, asset, part,
                            onProgress = { got, _ -> emit(DownloadProgress(asset.id, got, asset.gzipBytes, if (asset.gzipBytes > 0) (got.toDouble() / asset.gzipBytes).toFloat().coerceIn(0f, 1f) else 0f, DownloadPhase.DOWNLOADING)) },
                            checkCancelled = check)
                    } catch (e: DownloadException) {
                        throw ModelRepositoryException.Download(asset.id, e.message ?: "download failed", e)
                    }
                    installVerified(asset, part)
                }
            }
        } finally {
            unregister(assetId, onProgress)
        }
    }

    override suspend fun installFromStream(assetId: String, input: InputStream, onProgress: (DownloadProgress) -> Unit): InstalledModel {
        val asset = requireAsset(assetId)
        return installLocal(asset, onProgress) { part, check ->
            emit(progress(asset, 0, DownloadPhase.CONNECTING))
            copyToPart(asset, input, part, check)
        }
    }

    override suspend fun installFromAssets(assetPath: String, onProgress: (DownloadProgress) -> Unit): InstalledModel {
        val asset = catalog.assets.values.firstOrNull { assetPath == it.downloadFile || assetPath.endsWith("/" + it.downloadFile) }
            ?: throw ModelRepositoryException.InvalidInput("Asset path is not in the catalog: $assetPath")
        val opener = assetOpener ?: throw ModelRepositoryException.InvalidInput("Asset import is not configured")
        val stream = try { opener(assetPath) } catch (e: IOException) { throw ModelRepositoryException.InvalidInput("Cannot open asset $assetPath: ${e.message}") }
        return stream.use { installFromStream(asset.id, it, onProgress) }
    }

    private suspend fun installLocal(
        asset: AssetDescriptor,
        onProgress: (DownloadProgress) -> Unit,
        copy: (File, () -> Unit) -> Unit,
    ): InstalledModel {
        register(asset.id, onProgress)
        try {
            val lock = locks.computeIfAbsent(asset.id) { Mutex() }
            return lock.withLock {
                val context = currentCoroutineContext()
                withContext(ioDispatcher) {
                    val check = { context.ensureActive() }
                    check()
                    checkStorage(asset)
                    val part = store.partFile(asset)
                    copy(part, check)
                    check()
                    installVerified(asset, part)
                }
            }
        } finally {
            unregister(asset.id, onProgress)
        }
    }

    private fun copyToPart(asset: AssetDescriptor, input: InputStream, part: File, check: () -> Unit) {
        part.parentFile?.mkdirs()
        var total = 0L
        try {
            java.io.FileOutputStream(part).use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    check()
                    val n = try { input.read(buf) } catch (e: IOException) { throw ModelRepositoryException.InvalidInput("Failed reading source: ${e.message}") }
                    if (n < 0) break
                    total += n
                    if (total > asset.gzipBytes) {
                        throw ModelRepositoryException.InvalidInput("Source larger than expected (${asset.gzipBytes} bytes)")
                    }
                    try { out.write(buf, 0, n) } catch (e: IOException) { throw ModelRepositoryException.InvalidInput("Failed writing download file: ${e.message}") }
                    emit(DownloadProgress(asset.id, total, asset.gzipBytes, (total.toDouble() / asset.gzipBytes).toFloat().coerceIn(0f, 1f), DownloadPhase.DOWNLOADING))
                }
                out.flush()
            }
        } catch (e: Throwable) {
            part.delete()
            if (e is IOException) throw ModelRepositoryException.InvalidInput("Installation failed: ${e.message}")
            throw e
        }
    }

    private fun hasBundled(asset: AssetDescriptor): Boolean {
        val opener = assetOpener ?: return false
        val opened = openBundled(asset) ?: return false
        try { opened.first.close() } catch (_: IOException) { }
        return true
    }

    override fun resolve(language: Language, packId: String?): ModelResolution {
        if (language == Language.AUTO) {
            val lidAsset = catalog.asset("tinylid")!!
            val vadAsset = catalog.asset("vad")!!
            return ModelResolution.Auto(
                lidInstalled = store.isInstalled(lidAsset),
                vadInstalled = store.isInstalled(vadAsset),
                lidGzipBytes = lidAsset.gzipBytes,
            )
        }
        if (packId != null) {
            val resolved = catalog.resolve(language.code, packId) ?: return ModelResolution.Unsupported(language.code)
            val asset = catalog.asset(resolved.pack.id)!!
            val inst = store.installed(asset)
            return when {
                inst != null -> ModelResolution.Ready(resolved.language, resolved.pack, inst)
                hasBundled(asset) -> ModelResolution.Bundled(resolved.language, resolved.pack)
                else -> ModelResolution.NeedsDownload(resolved.language, resolved.pack, resolved.pack.gzipBytes)
            }
        }
        val candidates = catalog.packs.mapNotNull { p -> catalog.resolve(language.code, p.id) }
        if (candidates.isEmpty()) return ModelResolution.Unsupported(language.code)
        val installed = candidates.filter { store.isInstalled(catalog.asset(it.pack.id)!!) }
        if (installed.size == 1) {
            val r = installed[0]
            return ModelResolution.Ready(r.language, r.pack, store.installed(catalog.asset(r.pack.id)!!)!!)
        }
        if (installed.size > 1) return ModelResolution.Ambiguous(language.code, installed.map { it.language })
        val bundled = candidates.filter { hasBundled(catalog.asset(it.pack.id)!!) }
        if (bundled.size == 1) return ModelResolution.Bundled(bundled[0].language, bundled[0].pack)
        if (bundled.size > 1) return ModelResolution.Ambiguous(language.code, bundled.map { it.language })
        val canonical = catalog.resolve(language.code, null) ?: candidates.first()
        return ModelResolution.NeedsDownload(canonical.language, canonical.pack, canonical.pack.gzipBytes)
    }

    internal fun deepVerify(assetId: String): Boolean {
        val asset = findAsset(assetId) ?: return false
        return store.verifyDeep(asset)
    }

    override fun installed(assetId: String): InstalledModel? = findAsset(assetId)?.let { store.installed(it) }

    override fun installedPacks(): List<String> = catalog.packs.filter { store.isInstalled(requireAsset(it.id)) }.map { it.id }

    override fun cacheSizeBytes(): Long = store.cacheSizeBytes()

    override fun delete(assetId: String): Boolean {
        val asset = findAsset(assetId) ?: return false
        return store.delete(asset)
    }

    override fun deletePack(packId: String): Boolean {
        if (catalog.packsById[packId] == null) return false
        return store.delete(requireAsset(packId))
    }

    override fun clearAll(): Boolean = store.clearAll()

    /** Ensures one translator asset (core / language / encoder / decoder) is installed and verified. */
    suspend fun ensureTranslateAsset(assetId: String, onProgress: (DownloadProgress) -> Unit = {}): InstalledModel {
        val asset = translateCatalog?.asset(assetId)
            ?: throw ModelRepositoryException.InvalidInput("Unknown translation asset: $assetId")
        return ensureAsset(asset.id, onProgress)
    }

    private fun translatePair(source: Language, target: Language): com.tinyasr.android.TranslatePair {
        val c = translateCatalog ?: throw ModelRepositoryException.InvalidInput("Translation catalog is not configured")
        val s = c.resolve(source) ?: throw ModelRepositoryException.InvalidInput("Unsupported translation language: ${source.code}")
        val t = c.resolve(target) ?: throw ModelRepositoryException.InvalidInput("Unsupported translation language: ${target.code}")
        if (s.code == t.code) throw ModelRepositoryException.InvalidInput("Source and target translation languages must differ")
        return com.tinyasr.android.TranslatePair(s, t)
    }

    override fun translatePairInstalled(source: Language, target: Language): Boolean {
        val c = translateCatalog ?: return false
        val pair = try { translatePair(source, target) } catch (_: ModelRepositoryException.InvalidInput) { return false }
        return c.assetsFor(pair.source, pair.target).all { store.isInstalled(it) }
    }

    override fun translatePairBytes(source: Language, target: Language): Long {
        val c = translateCatalog ?: return 0L
        val pair = try { translatePair(source, target) } catch (_: ModelRepositoryException.InvalidInput) { return 0L }
        return c.assetsFor(pair.source, pair.target).sumOf { it.gzipBytes }
    }

    override suspend fun translateFiles(source: Language, target: Language): TranslateFiles? {
        val c = translateCatalog ?: return null
        val pair = translatePair(source, target)
        val installed = c.assetsFor(pair.source, pair.target).map { ensureAsset(it.id) }
        return TranslateFiles(
            core = File(installed[0].path), source = File(installed[1].path), sourceInput = File(installed[2].path),
            target = File(installed[3].path), targetOutput = File(installed[4].path),
        )
    }

    /** Resolves/downloads/bundled-installs local files for the library [ModelSource] contract. */
    suspend fun modelFiles(language: Language): ModelFiles? {
        if (language == Language.AUTO) {
            val lid = ensureComponent("tinylid")
            val vad = ensureComponent("vad")
            return ModelFiles(packId = "tinylid", vad = File(vad.path), detector = File(lid.path))
        }
        val packId = when (val r = resolve(language)) {
            is ModelResolution.Ready -> r.pack.id
            is ModelResolution.Bundled -> r.pack.id
            is ModelResolution.NeedsDownload -> r.pack.id
            is ModelResolution.Ambiguous -> throw ModelRepositoryException.InvalidInput(
                "Language '${language.code}' matches multiple installed model packs: " +
                    r.installed.joinToString { "${it.packId} (${it.code})" }
            )
            is ModelResolution.Unsupported -> throw ModelRepositoryException.InvalidInput("Unsupported language: ${language.code}")
            is ModelResolution.Auto -> throw ModelRepositoryException.InvalidInput("Unexpected AUTO resolution")
        }
        val asr = ensurePack(packId)
        val vad = ensureComponent("vad")
        val para = ensureComponent("tinypar")
        return ModelFiles(packId = packId, asr = File(asr.path), vad = File(vad.path), paragraph = File(para.path))
    }
}

/** Adapter exposing the app repository to the library [ModelSource]/[TranslateModelSource] contracts. */
class RepositoryModelSource(private val repository: DefaultModelRepository) : ModelSource, com.tinyasr.android.TranslateModelSource {
    override suspend fun resolve(language: Language): ModelFiles? = repository.modelFiles(language)
    override suspend fun resolve(source: Language, target: Language): TranslateFiles? = repository.translateFiles(source, target)
}
