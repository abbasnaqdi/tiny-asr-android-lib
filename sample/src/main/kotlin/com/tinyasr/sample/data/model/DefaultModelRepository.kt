package com.tinyasr.sample.data.model

import com.tinyasr.android.AssetDescriptor
import com.tinyasr.android.Language
import com.tinyasr.android.ModelFiles
import com.tinyasr.android.ModelSource
import com.tinyasr.sample.domain.*
import com.tinyasr.android.TinyAsrCatalog
import com.tinyasr.android.TinyTranslateCatalog
import com.tinyasr.android.TranslateFiles
import kotlinx.coroutines.CancellationException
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
import java.security.MessageDigest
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
    manifestUrl: String? = null,
    private val manifestFetcher: ManifestFetcher? = null,
    private val fallbackBases: (assetId: String, primaryBase: String) -> List<String> = DownloadMirrors::candidates,
) : ModelRepository {
    @Volatile private var manifestUrl: String? = manifestUrl
    private val store = ModelStore(
        modelDirectory, catalog,
        translateCatalog?.assets ?: emptyMap(),
        translateCatalog?.upstream?.revision,
    )
    private val installer = ModelInstaller(store)
    private val callbacks = HashMap<String, MutableList<(DownloadProgress) -> Unit>>()
    private val callbacksLock = Any()
    @Volatile private var acceptedManifestVersion: Int? = null
    @Volatile private var acceptedManifestSha256: String? = null
    private val _progress = kotlinx.coroutines.flow.MutableStateFlow<DownloadProgress?>(null)
    override val progress: kotlinx.coroutines.flow.StateFlow<DownloadProgress?> = _progress

    init {
        validateBaseUrl(baseUrl)
        translateCatalog?.upstream?.downloadBase?.let { validateBaseUrl(it) }
        manifestUrl?.let { validateBaseUrl(it) }
        loadSavedManifest()
    }

    override val updatesConfigured: Boolean get() = manifestUrl != null && manifestFetcher != null
    override fun setUpdateManifestUrl(url: String?) {
        if (url != null) validateBaseUrl(url)
        manifestUrl = url
    }
    override fun modelGeneration(): Long = store.generation()

    override fun installedAssetCount(): Int = store.allAssetIds().count { store.hasInstalledContent(it) }

    override fun installedModelInfos(): List<InstalledModelInfo> = store.withDirectoryLock {
        val out = ArrayList<InstalledModelInfo>()
        for (id in store.allAssetIds()) {
            val receipt = store.installedReceipt(id) ?: continue
            val translation = store.isTranslationAsset(id)
            val bytes = if (receipt.file.isFile) receipt.file.length() else 0L
            val (name, kind) = displayNameFor(id, receipt.asset.file)
            out += InstalledModelInfo(id, name, bytes, translation, kind)
        }
        out.sortedWith(compareBy<InstalledModelInfo> { it.translation }.thenBy { it.displayName.lowercase() })
    }

    private fun displayNameFor(id: String, fileName: String): Pair<String, String> = when {
        id == "vad" -> "Voice activity detection (VAD)" to "speech component"
        id == "tinylid" -> "Language detection (TinyLID)" to "speech component"
        id == "tinypar" -> "Paragraph formatting (tinypar)" to "speech component"
        catalog.packsById.containsKey(id) -> {
            val pack = catalog.packsById.getValue(id)
            val names = pack.languages.mapNotNull { code -> catalog.findLanguage(code)?.displayName ?: code }.distinct()
            (names.joinToString(", ").ifBlank { id } + " speech model") to "speech pack"
        }
        id == "core" -> "Translation core" to "translation core"
        id.startsWith("tt_") -> {
            val raw = id.removePrefix("tt_")
            val suffix = when {
                raw.endsWith("_in") -> "encoder"
                raw.endsWith("_out") -> "decoder"
                else -> "language"
            }
            val base = raw.removeSuffix("_in").removeSuffix("_out")
            val lang = translateCatalog?.language(base)?.displayName ?: base
            "$lang translation $suffix ($fileName)" to "translation $suffix"
        }
        else -> id to "asset"
    }

    override fun refreshModelMetadata() = store.withDirectoryLock {
        store.resetOverrides()
        acceptedManifestVersion = null
        acceptedManifestSha256 = null
        loadSavedManifest()
    }

    private fun sha256Text(text: String): String =
        Hashing.hex(MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)))

    private fun validateBaseUrl(url: String) {
        val u = try { URL(url) } catch (e: MalformedURLException) { throw ModelRepositoryException.InvalidInput("Invalid download base URL: $url") }
        if (u.protocol == "https") return
        if (u.protocol == "http" && u.host in setOf("127.0.0.1", "localhost", "10.0.2.2")) return
        throw ModelRepositoryException.InvalidInput("Insecure download base URL: $url")
    }

    private fun findAsset(assetId: String): AssetDescriptor? = store.asset(assetId)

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
    private fun installRawBundled(asset: AssetDescriptor, input: InputStream, partFile: File, check: () -> Unit, storageEpoch: Long) {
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
            store.withDirectoryLock {
                check()
                val finalFile = store.finalFile(asset)
                val metaFile = store.metaFile(asset)
                val rawBackup = store.backupFile(asset)
                val metaBackup = store.metaBackupFile(asset)
                rawBackup.delete(); metaBackup.delete()
                val hadOld = finalFile.isFile
                val hadOldMeta = metaFile.isFile
                try {
                    if (hadOldMeta) { metaBackup.parentFile?.mkdirs(); metaFile.copyTo(metaBackup, overwrite = true) }
                    if (hadOld) atomicMove(finalFile, rawBackup)
                } catch (e: Throwable) {
                    runCatching { metaBackup.delete() }
                    throw e
                }
                var committed = false
                try {
                    atomicMove(installing, finalFile)
                    store.writeMeta(asset)
                    val installed = store.installed(asset)
                        ?: throw ModelRepositoryException.CorruptAsset(asset.id, "installed file missing after move")
                    committed = true
                    rawBackup.delete(); metaBackup.delete()
                    installed
                } catch (e: Throwable) {
                    runCatching { if (finalFile.exists()) finalFile.delete() }
                    runCatching { if (hadOld && rawBackup.isFile) atomicMove(rawBackup, finalFile) }
                    runCatching {
                        if (hadOldMeta && metaBackup.isFile) atomicMove(metaBackup, metaFile)
                        else if (!hadOldMeta && metaFile.exists()) metaFile.delete()
                    }
                    throw e
                } finally {
                    if (committed) { runCatching { rawBackup.delete() }; runCatching { metaBackup.delete() } }
                }
            }
            if (store.storageEpoch() != storageEpoch) throw ModelRepositoryException.InvalidInput("Model storage changed during install")
            store.bumpGeneration()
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

    private suspend fun ensureAsset(
        assetId: String,
        onProgress: (DownloadProgress) -> Unit = {},
        forceTarget: Boolean = false,
        keepBackup: Boolean = false,
        batchLocked: Boolean = false,
    ): InstalledModel {
        if (batchLocked) return ensureAssetBody(assetId, onProgress, forceTarget, keepBackup)
        return store.batchMutex().withLock { ensureAssetBody(assetId, onProgress, forceTarget, keepBackup) }
    }

    private suspend fun ensureAssetBody(
        assetId: String,
        onProgress: (DownloadProgress) -> Unit = {},
        forceTarget: Boolean = false,
        keepBackup: Boolean = false,
    ): InstalledModel {
        val asset = requireAsset(assetId)
        register(assetId, onProgress)
        try {
            if (forceTarget) store.installed(asset)?.let { return it }
            else store.usableInstalled(asset)?.let { return it }
            val lock = store.ensureLock(assetId)
            return lock.withLock {
                if (forceTarget) store.installed(asset)?.let { return@withLock it }
                else store.usableInstalled(asset)?.let { return@withLock it }
                // Bundled payloads only match the embedded catalog revision; never use stale bundled
                // bytes after a manifest update changed the target descriptor.
                val embedded = catalog.asset(assetId)
                val bundledMatches = embedded != null && embedded.sha256Gz.equals(asset.sha256Gz, true) &&
                    embedded.sha256Raw.equals(asset.sha256Raw, true) && embedded.rawBytes == asset.rawBytes &&
                    embedded.gzipBytes == asset.gzipBytes
                val bundled = if (bundledMatches) openBundled(asset) else null
                if (bundled != null) {
                    val (stream, isGzip) = bundled
                    val context = currentCoroutineContext()
                    try {
                        return@withLock withContext(ioDispatcher) {
                        val epoch = store.storageEpoch()
                        val check = {
                            context.ensureActive()
                            if (store.storageEpoch() != epoch) throw ModelRepositoryException.InvalidInput("Model storage changed during install")
                        }
                        check()
                        val replacing = if (store.installed(asset) == null && store.hasInstalledContent(asset.id)) store.finalFile(asset).length() else 0L
                        checkStorage(asset, replacing)
                        val part = store.partFile(asset)
                        emit(progress(asset, 0, DownloadPhase.CONNECTING))
                        stream.use {
                            if (isGzip) {
                                try { copyToPart(asset, it, part, check) } catch (e: ModelRepositoryException.InvalidInput) {
                                    throw ModelRepositoryException.CorruptAsset(asset.id, "bundled asset unreadable: ${e.message}")
                                }
                                check()
                                installVerified(asset, part, check, keepBackup)
                            } else {
                                emit(progress(asset, asset.rawBytes, DownloadPhase.INSTALLING))
                                installRawBundled(asset, it, part, check, epoch)
                                emit(progress(asset, asset.rawBytes, DownloadPhase.DONE))
                                store.installed(asset) ?: throw ModelRepositoryException.CorruptAsset(asset.id, "installed file missing")
                            }
                        }
                        }
                    } finally {
                        runCatching { stream.close() }
                    }
                }
                if (!networkAllowed) throw ModelRepositoryException.ModelMissing(assetId)
                val context = currentCoroutineContext()
                withContext(ioDispatcher) {
                    val epoch = store.storageEpoch()
                    val check = {
                        context.ensureActive()
                        if (store.storageEpoch() != epoch) throw ModelRepositoryException.InvalidInput("Model storage changed during download")
                    }
                    check()
                    val replacing = if (store.installed(asset) == null && store.hasInstalledContent(asset.id)) store.finalFile(asset).length() else 0L
                    checkStorage(asset, replacing)
                    val part = store.partFile(asset)
                    val stamp = store.partStampFile(asset)
                    // Never resume a partial download created for a different target hash.
                    if (part.isFile && stamp.isFile && stamp.readText(Charsets.UTF_8).trim() != asset.sha256Gz) {
                        part.delete()
                        stamp.delete()
                    }
                    try {
                        stamp.parentFile?.mkdirs()
                        stamp.writeText(asset.sha256Gz, Charsets.UTF_8)
                    } catch (_: IOException) { }
                    emit(progress(asset, if (part.isFile) part.length() else 0L, DownloadPhase.CONNECTING))
                    val primaryBase = asset.downloadBase ?: baseUrl
                    val bases = fallbackBases(asset.id, primaryBase).ifEmpty { listOf(primaryBase) }
                    var lastFailure: DownloadException? = null
                    for (base in bases) {
                        try {
                            downloader.download(asset, base, part,
                                onProgress = { got, _ -> emit(DownloadProgress(asset.id, got, asset.gzipBytes, if (asset.gzipBytes > 0) (got.toDouble() / asset.gzipBytes).toFloat().coerceIn(0f, 1f) else 0f, DownloadPhase.DOWNLOADING)) },
                                checkCancelled = check)
                            lastFailure = null
                            break
                        } catch (e: DownloadException) {
                            lastFailure = e
                            val msg = e.message.orEmpty()
                            // Drop partial/corrupt payloads before trying the next mirror; keep resumable partials otherwise.
                            if (!part.isFile || part.length() > asset.gzipBytes ||
                                msg.contains("incomplete", true) || msg.contains("exceeds", true) || msg.contains("HTTP", true)) {
                                part.delete(); stamp.delete()
                                try { stamp.parentFile?.mkdirs(); stamp.writeText(asset.sha256Gz, Charsets.UTF_8) } catch (_: IOException) { }
                            }
                        } catch (e: ModelRepositoryException.InvalidInput) {
                            part.delete(); stamp.delete(); throw e
                        }
                    }
                    if (lastFailure != null) {
                        throw ModelRepositoryException.Download(asset.id, lastFailure.message ?: "download failed", lastFailure)
                    }
                    try {
                        installVerified(asset, part, check, keepBackup)
                    } catch (e: ModelRepositoryException.InvalidInput) {
                        part.delete(); stamp.delete(); throw e
                    }
                }
            }
        } finally {
            unregister(assetId, onProgress)
        }
    }

    private fun installVerified(asset: AssetDescriptor, part: File, check: () -> Unit = {}, keepBackup: Boolean = false): InstalledModel {
        emit(progress(asset, asset.gzipBytes, DownloadPhase.VERIFYING))
        emit(progress(asset, asset.rawBytes, DownloadPhase.INSTALLING))
        val installed = try {
            installer.verifyAndInstall(asset, part, check, keepBackup)
        } catch (e: ModelRepositoryException.CorruptAsset) {
            part.delete()
            store.partStampFile(asset).delete()
            throw e
        }
        store.bumpGeneration()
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
            val lock = store.ensureLock(assetId)
            return lock.withLock {
                store.installed(asset)?.let { return@withLock it }
                if (!networkAllowed) throw ModelRepositoryException.ModelMissing(assetId)
                val context = currentCoroutineContext()
                withContext(ioDispatcher) {
                    val epoch = store.storageEpoch()
                    val check = {
                        context.ensureActive()
                        if (store.storageEpoch() != epoch) throw ModelRepositoryException.InvalidInput("Model storage changed during download")
                    }
                    check()
                    val replacing = if (store.installed(asset) == null && store.hasInstalledContent(asset.id)) store.finalFile(asset).length() else 0L
                    checkStorage(asset, replacing)
                    val part = store.partFile(asset)
                    emit(progress(asset, 0, DownloadPhase.CONNECTING))
                    try {
                        downloader.downloadFrom(url, asset, part,
                            onProgress = { got, _ -> emit(DownloadProgress(asset.id, got, asset.gzipBytes, if (asset.gzipBytes > 0) (got.toDouble() / asset.gzipBytes).toFloat().coerceIn(0f, 1f) else 0f, DownloadPhase.DOWNLOADING)) },
                            checkCancelled = check)
                    } catch (e: DownloadException) {
                        throw ModelRepositoryException.Download(asset.id, e.message ?: "download failed", e)
                    }
                    installVerified(asset, part, check)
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
            val lock = store.ensureLock(asset.id)
            return lock.withLock {
                val context = currentCoroutineContext()
                withContext(ioDispatcher) {
                    val epoch = store.storageEpoch()
                    val check = {
                        context.ensureActive()
                        if (store.storageEpoch() != epoch) throw ModelRepositoryException.InvalidInput("Model storage changed during install")
                    }
                    check()
                    val replacing = if (store.installed(asset) == null && store.hasInstalledContent(asset.id)) store.finalFile(asset).length() else 0L
                    checkStorage(asset, replacing)
                    val part = store.partFile(asset)
                    copy(part, check)
                    check()
                    installVerified(asset, part, check)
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
        val embedded = catalog.asset(asset.id) ?: return false
        if (!embedded.sha256Gz.equals(asset.sha256Gz, true) || !embedded.sha256Raw.equals(asset.sha256Raw, true) ||
            embedded.rawBytes != asset.rawBytes || embedded.gzipBytes != asset.gzipBytes) return false
        val opener = assetOpener ?: return false
        val opened = openBundled(asset) ?: return false
        try { opened.first.close() } catch (_: IOException) { }
        return true
    }

    override fun resolve(language: Language, packId: String?): ModelResolution {
        if (language == Language.AUTO) {
            val lidAsset = store.asset("tinylid") ?: catalog.asset("tinylid")!!
            val vadAsset = store.asset("vad") ?: catalog.asset("vad")!!
            return ModelResolution.Auto(
                lidInstalled = store.usableInstalled(lidAsset) != null,
                vadInstalled = store.usableInstalled(vadAsset) != null,
                lidGzipBytes = lidAsset.gzipBytes,
            )
        }
        if (packId != null) {
            val resolved = catalog.resolve(language.code, packId) ?: return ModelResolution.Unsupported(language.code)
            val asset = store.asset(resolved.pack.id) ?: catalog.asset(resolved.pack.id)!!
            val inst = store.usableInstalled(asset)
            return when {
                inst != null -> ModelResolution.Ready(resolved.language, resolved.pack, inst)
                hasBundled(asset) -> ModelResolution.Bundled(resolved.language, resolved.pack)
                else -> ModelResolution.NeedsDownload(resolved.language, resolved.pack, asset.gzipBytes)
            }
        }
        val candidates = catalog.packs.mapNotNull { p -> catalog.resolve(language.code, p.id) }
        if (candidates.isEmpty()) return ModelResolution.Unsupported(language.code)
        val installed = candidates.filter { store.usableInstalled(store.asset(it.pack.id) ?: catalog.asset(it.pack.id)!!) != null }
        if (installed.size == 1) {
            val r = installed[0]
            val asset = store.asset(r.pack.id) ?: catalog.asset(r.pack.id)!!
            return ModelResolution.Ready(r.language, r.pack, store.usableInstalled(asset)!!)
        }
        if (installed.size > 1) {
            // Prefer the catalog's canonical pack (or an exact-code match) so installing a shared
            // multilingual pack never breaks resolving the base language.
            val canonical = catalog.resolve(language.code, null)
            val chosen = installed.firstOrNull { canonical != null && it.pack.id == canonical.pack.id }
                ?: installed.firstOrNull { it.language.code.equals(language.code, ignoreCase = true) }
            if (chosen != null) {
                val asset = store.asset(chosen.pack.id) ?: catalog.asset(chosen.pack.id)!!
                return ModelResolution.Ready(chosen.language, chosen.pack, store.usableInstalled(asset)!!)
            }
            return ModelResolution.Ambiguous(language.code, installed.map { it.language })
        }
        val bundled = candidates.filter { hasBundled(store.asset(it.pack.id) ?: catalog.asset(it.pack.id)!!) }
        if (bundled.size == 1) return ModelResolution.Bundled(bundled[0].language, bundled[0].pack)
        if (bundled.size > 1) return ModelResolution.Ambiguous(language.code, bundled.map { it.language })
        val canonical = catalog.resolve(language.code, null) ?: candidates.first()
        val canonicalAsset = store.asset(canonical.pack.id) ?: catalog.asset(canonical.pack.id)!!
        return ModelResolution.NeedsDownload(canonical.language, canonical.pack, canonicalAsset.gzipBytes)
    }

    internal fun deepVerify(assetId: String): Boolean {
        val asset = findAsset(assetId) ?: return false
        return store.verifyDeep(asset)
    }

    override fun installed(assetId: String): InstalledModel? = findAsset(assetId)?.let { store.usableInstalled(it) }

    override fun installedPacks(): List<String> = catalog.packs.filter { store.hasInstalledContent(it.id) }.map { it.id }

    override fun cacheSizeBytes(): Long = store.cacheSizeBytes()

    override fun delete(assetId: String): Boolean {
        val asset = findAsset(assetId) ?: return false
        val deleted = store.delete(asset)
        if (deleted) store.bumpGeneration()
        return deleted
    }

    override fun deletePack(packId: String): Boolean {
        if (catalog.packsById[packId] == null) return false
        val deleted = store.delete(requireAsset(packId))
        if (deleted) store.bumpGeneration()
        return deleted
    }

    override fun clearAll(): Boolean = store.withDirectoryLock {
        var any = store.clearAll()
        modelDirectory.listFiles()?.forEach { f ->
            if (f.name == MANIFEST_FILE || (f.name.startsWith("$MANIFEST_FILE.") && f.name.endsWith(".tmp"))) {
                if (f.exists() && f.delete()) any = true
            }
        }
        store.resetOverrides()
        acceptedManifestVersion = null
        acceptedManifestSha256 = null
        store.bumpGeneration()
        any
    }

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
        return c.assetsFor(pair.source, pair.target).all { a -> store.asset(a.id)?.let { store.usableInstalled(it) != null } ?: false }
    }

    override fun translatePairBytes(source: Language, target: Language): Long {
        val c = translateCatalog ?: return 0L
        val pair = try { translatePair(source, target) } catch (_: ModelRepositoryException.InvalidInput) { return 0L }
        return c.assetsFor(pair.source, pair.target).sumOf { a -> store.asset(a.id)?.gzipBytes ?: a.gzipBytes }
    }

    override suspend fun translateFiles(source: Language, target: Language): TranslateFiles? = withContext(ioDispatcher) {
        val c = translateCatalog ?: return@withContext null
        val pair = translatePair(source, target)
        val installed = c.assetsFor(pair.source, pair.target).map { ensureAsset(it.id) }
        TranslateFiles(
            core = File(installed[0].path), source = File(installed[1].path), sourceInput = File(installed[2].path),
            target = File(installed[3].path), targetOutput = File(installed[4].path),
        )
    }

    // ------------------------------------------------------------------ model updates (remote manifest)

    private fun validateManifestOverrides(manifest: ModelUpdateManifest): Pair<Map<String, AssetDescriptor>, Map<String, AssetDescriptor>> {
        val speechManifest = manifest.speech.assets.associateBy { it.id }
        val transManifest = manifest.translation.assets.associateBy { it.id }
        val missingSpeech = store.originalSpeechIds() - speechManifest.keys
        val missingTrans = store.originalTranslationIds() - transManifest.keys
        if (missingSpeech.isNotEmpty()) throw ManifestException("manifest is missing speech assets: ${missingSpeech.take(4).joinToString()}")
        if (missingTrans.isNotEmpty()) throw ManifestException("manifest is missing translation assets: ${missingTrans.take(4).joinToString()}")
        val speech = LinkedHashMap<String, AssetDescriptor>()
        val translation = LinkedHashMap<String, AssetDescriptor>()
        for (a in manifest.speech.assets) {
            if (store.isOriginalTranslation(a.id)) throw ManifestException("translation asset in speech catalog: ${a.id}")
            val originalFile = store.originalFile(a.id)
            if (originalFile == null) {
                // Unknown future assets are validated syntactically but ignored by older apps.
                continue
            }
            if (a.file != originalFile) throw ManifestException("asset file rename not supported for ${a.id}")
            speech[a.id] = a.toDescriptor(manifest.speech.downloadBase)
        }
        for (a in manifest.translation.assets) {
            if (store.isOriginalSpeech(a.id)) throw ManifestException("speech asset in translation catalog: ${a.id}")
            val originalFile = store.originalFile(a.id)
            if (originalFile == null) continue
            if (a.file != originalFile) throw ManifestException("asset file rename not supported for ${a.id}")
            translation[a.id] = a.toDescriptor(manifest.translation.downloadBase)
        }
        return speech to translation
    }


    override suspend fun checkModelUpdates(): ModelUpdateCheck {
        val url = manifestUrl ?: throw ModelRepositoryException.InvalidInput("Model updates are not configured")
        val fetcher = manifestFetcher ?: throw ModelRepositoryException.InvalidInput("Model updates are not configured")
        if (!networkAllowed) throw ModelRepositoryException.Download(MANIFEST_ID, "Network is disabled")
        val context = currentCoroutineContext()
        return withContext(ioDispatcher) {
            context.ensureActive()
            val text = try {
                fetcher.fetch(url)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ManifestFetchException) {
                throw ModelRepositoryException.Download(MANIFEST_ID, e.message ?: "manifest fetch failed", e)
            } catch (e: Exception) {
                throw ModelRepositoryException.Download(MANIFEST_ID, e.message ?: "manifest fetch failed", e)
            }
            context.ensureActive()
            if (text.toByteArray(Charsets.UTF_8).size > UPDATE_MANIFEST_MAX_BYTES) {
                throw ModelRepositoryException.UpdateManifest("manifest too large")
            }
            val manifest = try { ModelUpdateManifestParser.parse(text) } catch (e: ManifestException) {
                throw if (e.appUpdateRequired) ModelRepositoryException.UpdateRequired(e.message ?: "newer app required")
                else ModelRepositoryException.UpdateManifest(e.message ?: "invalid manifest")
            }
            val (speechOverrides, transOverrides) = try { validateManifestOverrides(manifest) } catch (e: ManifestException) {
                throw if (e.appUpdateRequired) ModelRepositoryException.UpdateRequired(e.message ?: "newer app required")
                else ModelRepositoryException.UpdateManifest(e.message ?: "invalid manifest")
            }
            val speechRevision = manifest.speech.modelRevision
                ?: throw ModelRepositoryException.UpdateManifest("missing speech modelRevision")
            val textSha = sha256Text(text)
            acceptedManifestVersion?.let { prev ->
                if (manifest.manifestVersion < prev) {
                    throw ModelRepositoryException.UpdateManifest("manifestVersion ${manifest.manifestVersion} is older than accepted $prev")
                }
                val prevSha = acceptedManifestSha256
                if (manifest.manifestVersion == prev && prevSha != null && textSha != prevSha) {
                    throw ModelRepositoryException.UpdateManifest("manifestVersion ${manifest.manifestVersion} changed without a version bump")
                }
            }
            context.ensureActive()
            return@withContext store.withDirectoryLock {
                context.ensureActive()
                // Re-validate against both this instance and the persisted on-disk manifest under the
                // shared lock so a stale second repository can never roll back a newer accepted manifest.
                val persisted = try {
                    val f = File(modelDirectory, MANIFEST_FILE)
                    if (f.isFile && f.length() in 1..UPDATE_MANIFEST_MAX_BYTES) {
                        val pt = f.readText(Charsets.UTF_8)
                        val pm = ModelUpdateManifestParser.parse(pt)
                        pm.manifestVersion to sha256Text(pt)
                    } else null
                } catch (_: Throwable) { null }
                val diskVersion = persisted?.first ?: 0
                val instanceVersion = acceptedManifestVersion ?: 0
                val acceptedVersion = maxOf(diskVersion, instanceVersion)
                val acceptedSha = when {
                    persisted != null && persisted.first == acceptedVersion -> persisted.second
                    acceptedManifestVersion == acceptedVersion -> acceptedManifestSha256
                    else -> null
                }
                if (manifest.manifestVersion < acceptedVersion) {
                    throw ModelRepositoryException.UpdateManifest("manifestVersion ${manifest.manifestVersion} is older than accepted $acceptedVersion")
                }
                if (manifest.manifestVersion == acceptedVersion && acceptedSha != null && textSha != acceptedSha) {
                    throw ModelRepositoryException.UpdateManifest("manifestVersion ${manifest.manifestVersion} changed without a version bump")
                }
                val installed = HashMap<String, InstalledReceipt>()
                for (id in store.allAssetIds()) store.installedReceipt(id)?.let { installed[id] = it }
                // Persist the accepted manifest FIRST (atomically). If writing fails, neither the in-memory
                // target descriptors nor installed receipts have been mutated yet.
                saveManifest(text)
                acceptedManifestVersion = manifest.manifestVersion
                acceptedManifestSha256 = textSha
                store.applyManifestOverrides(speechOverrides, speechRevision, transOverrides, manifest.translation.revision)
                // Compute changes against receipts captured before applying the new descriptors.
                val updates = ArrayList<ModelUpdateInfo>()
                for ((id, receipt) in installed) {
                    val target = store.asset(id) ?: continue
                    val isTranslation = store.isTranslationAsset(id)
                    if (!(if (isTranslation) transOverrides else speechOverrides).containsKey(id)) continue
                    val changed = !receipt.meta.sha256Raw.equals(target.sha256Raw, ignoreCase = true) ||
                        !receipt.meta.sha256Gz.equals(target.sha256Gz, ignoreCase = true) ||
                        receipt.file.length() != target.rawBytes
                    if (changed) {
                        updates += ModelUpdateInfo(
                            assetId = id, oldSha256 = receipt.meta.sha256Raw, newSha256 = target.sha256Raw,
                            gzipBytes = target.gzipBytes, rawBytes = target.rawBytes, translation = isTranslation,
                            oldSha256Gz = receipt.meta.sha256Gz, newSha256Gz = target.sha256Gz,
                            manifestVersion = manifest.manifestVersion,
                        )
                    } else {
                        try { store.writeMeta(target) } catch (_: IOException) { }
                    }
                }
                val sorted = updates.sortedBy { it.assetId }
                if (sorted.isEmpty()) ModelUpdateCheck.UpToDate(manifest.manifestVersion)
                else ModelUpdateCheck.Available(sorted, sorted.sumOf { it.gzipBytes }, manifest.manifestVersion)
            }
        }
    }

    override suspend fun applyModelUpdates(updates: List<ModelUpdateInfo>, onProgress: (ModelUpdateProgress) -> Unit): Int {
        if (updates.isEmpty()) return 0
        if (updates.map { it.assetId }.toSet().size != updates.size) {
            throw ModelRepositoryException.InvalidInput("Duplicate asset in update plan")
        }
        val totalAssets = updates.size
        val totalBytes = updates.sumOf { it.gzipBytes }.coerceAtLeast(1L)
        val assets = updates.associate { it.assetId to requireAsset(it.assetId) }
        // Hold the directory-wide batch lock for the whole transaction so other repository instances
        // cannot load a half-updated core/encoder/decoder set while this batch is in progress.
        return store.batchMutex().withLock {
            var bytesBefore = 0L
            var updated = 0
            val replaced = ArrayList<AssetDescriptor>()
            store.beginBatch()
            try {
                store.writeBatchJournal(assets.values.map { it.file })
                for ((index, update) in updates.withIndex()) {
                    currentCoroutineContext().ensureActive()
                    val asset = assets.getValue(update.assetId)
                    val accepted = acceptedManifestVersion
                    val validPlan = update.manifestVersion > 0 && accepted != null && update.manifestVersion == accepted &&
                        asset.sha256Raw.equals(update.newSha256, ignoreCase = true) &&
                        asset.sha256Gz.equals(update.newSha256Gz, ignoreCase = true) &&
                        asset.gzipBytes == update.gzipBytes && asset.rawBytes == update.rawBytes &&
                        store.isTranslationAsset(update.assetId) == update.translation
                    if (!validPlan) {
                        throw ModelRepositoryException.CorruptAsset(update.assetId, "stale update plan; check for updates again")
                    }
                    val receipt = store.installedReceipt(update.assetId)
                        ?: throw ModelRepositoryException.CorruptAsset(update.assetId, "asset is no longer installed")
                    if (!receipt.meta.sha256Raw.equals(update.oldSha256, ignoreCase = true) ||
                        !receipt.meta.sha256Gz.equals(update.oldSha256Gz, ignoreCase = true)) {
                        throw ModelRepositoryException.CorruptAsset(update.assetId, "stale update plan; check for updates again")
                    }
                    val offset = bytesBefore
                    ensureAsset(
                        update.assetId, onProgress = { p ->
                            val frac = p.fraction.coerceIn(0f, 1f)
                            val overallBytes = offset + (frac * update.gzipBytes).toLong()
                            onProgress(ModelUpdateProgress(
                                assetId = p.assetId, assetIndex = index, totalAssets = totalAssets,
                                assetFraction = frac, overallFraction = (overallBytes.toFloat() / totalBytes).coerceIn(0f, 1f),
                                bytesDownloaded = overallBytes, totalBytes = totalBytes, phase = p.phase,
                            ))
                        }, forceTarget = true, keepBackup = true, batchLocked = true,
                    )
                    replaced += asset
                    val installed = store.installed(asset)
                        ?: throw ModelRepositoryException.CorruptAsset(update.assetId, "updated asset missing after install")
                    if (!installed.sha256.equals(update.newSha256, ignoreCase = true)) {
                        throw ModelRepositoryException.CorruptAsset(update.assetId, "updated asset hash mismatch")
                    }
                    updated++
                    bytesBefore += update.gzipBytes
                    onProgress(ModelUpdateProgress(
                        assetId = update.assetId, assetIndex = index, totalAssets = totalAssets,
                        assetFraction = 1f, overallFraction = (bytesBefore.toFloat() / totalBytes).coerceIn(0f, 1f),
                        bytesDownloaded = bytesBefore, totalBytes = totalBytes, phase = DownloadPhase.DONE,
                    ))
                }
                // Commit point: generation is bumped before marking committed; the journal→committed
                // atomic rename means a crash afterwards finishes cleanup instead of rolling back.
                if (updated > 0) store.bumpGeneration()
                store.markBatchCommitted()
                store.withDirectoryLock { replaced.forEach { store.commitBackup(it) } }
                store.clearBatchJournal()
                updated
            } catch (e: Throwable) {
                // All-or-nothing: restore only assets this batch actually replaced, then drop journal.
                withContext(kotlinx.coroutines.NonCancellable) {
                    store.withDirectoryLock {
                        replaced.forEach { store.restoreBackup(it) }
                        store.clearBatchJournal()
                    }
                    if (replaced.isNotEmpty()) runCatching { store.bumpGeneration() }
                }
                throw e
            } finally {
                store.endBatch()
            }
        }
    }

    private fun saveManifest(text: String) {
        try {
            modelDirectory.mkdirs()
            val tmp = File.createTempFile("$MANIFEST_FILE.", ".tmp", modelDirectory)
            try {
                tmp.writeText(text, Charsets.UTF_8)
                atomicMove(tmp, File(modelDirectory, MANIFEST_FILE))
            } finally {
                if (tmp.exists()) tmp.delete()
            }
        } catch (e: IOException) {
            throw ModelRepositoryException.UpdateManifest("cannot save update manifest: ${e.message}")
        }
    }

    private fun loadSavedManifest() = store.withDirectoryLock {
        val f = File(modelDirectory, MANIFEST_FILE)
        if (!f.isFile || f.length() <= 0L || f.length() > UPDATE_MANIFEST_MAX_BYTES) return@withDirectoryLock
        try {
            val text = f.readText(Charsets.UTF_8)
            val manifest = ModelUpdateManifestParser.parse(text)
            val (speech, trans) = validateManifestOverrides(manifest)
            val speechRevision = manifest.speech.modelRevision ?: return@withDirectoryLock
            store.applyManifestOverrides(speech, speechRevision, trans, manifest.translation.revision)
            acceptedManifestVersion = manifest.manifestVersion
            acceptedManifestSha256 = sha256Text(text)
            // Heal receipts whose content already matches the saved manifest (e.g. crash between save and rewrite).
            for (id in store.allAssetIds()) {
                val target = store.asset(id) ?: continue
                val receipt = store.installedReceipt(id) ?: continue
                if (receipt.meta.sha256Raw.equals(target.sha256Raw, true) && receipt.file.length() == target.rawBytes) {
                    try { store.writeMeta(target) } catch (_: IOException) { }
                }
            }
        } catch (_: Throwable) {
            // Corrupt/incompatible saved manifest: fall back to embedded catalog descriptors/receipts.
            acceptedManifestVersion = null
            acceptedManifestSha256 = null
        }
    }

    /** Resolves/downloads/bundled-installs local files for the library [ModelSource] contract. */
    suspend fun modelFiles(language: Language): ModelFiles? = withContext(ioDispatcher) {
        if (language == Language.AUTO) {
            val lid = ensureComponent("tinylid")
            val vad = ensureComponent("vad")
            return@withContext ModelFiles(packId = "tinylid", vad = File(vad.path), detector = File(lid.path))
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
        return@withContext ModelFiles(packId = packId, asr = File(asr.path), vad = File(vad.path), paragraph = File(para.path))
    }
    companion object {
        private const val MANIFEST_FILE = "model-update-manifest.json"
        private const val MANIFEST_ID = "update-manifest"
    }
}

/** Adapter exposing the app repository to the library [ModelSource]/[TranslateModelSource] contracts. */
class RepositoryModelSource(private val repository: DefaultModelRepository) : ModelSource, com.tinyasr.android.TranslateModelSource {
    override suspend fun resolve(language: Language): ModelFiles? = repository.modelFiles(language)
    override suspend fun resolve(source: Language, target: Language): TranslateFiles? = repository.translateFiles(source, target)
}
