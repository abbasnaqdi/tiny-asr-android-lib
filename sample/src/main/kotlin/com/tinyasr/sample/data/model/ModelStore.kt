package com.tinyasr.sample.data.model
import com.tinyasr.sample.domain.*

import com.tinyasr.android.AssetDescriptor
import com.tinyasr.android.TinyAsrCatalog
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.sync.Mutex
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock

internal fun atomicMove(from: File, to: File) {
    to.parentFile?.mkdirs()
    try {
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } catch (_: AtomicMoveNotSupportedException) {
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }
}

private fun writeAtomicText(target: File, text: String, tmpDir: File) {
    tmpDir.mkdirs()
    target.parentFile?.mkdirs()
    val tmp = File.createTempFile(target.name + ".", ".tmp", tmpDir)
    try {
        tmp.writeText(text, Charsets.UTF_8)
        atomicMove(tmp, target)
    } finally {
        if (tmp.exists()) tmp.delete()
    }
}

internal data class InstalledMeta(
    val id: String, val sha256Gz: String, val sha256Raw: String, val revision: String,
    val rawBytes: Long? = null,
)

internal data class InstalledReceipt(val asset: AssetDescriptor, val meta: InstalledMeta, val file: File)

internal class ModelStore(
    val directory: File,
    private val catalog: TinyAsrCatalog,
    extraAssets: Map<String, AssetDescriptor> = emptyMap(),
    private val extraRevision: String? = null,
) {
    private data class StoreState(
        val speechAssets: Map<String, AssetDescriptor>,
        val translationAssets: Map<String, AssetDescriptor>,
        val speechRevision: String,
        val translationRevision: String?,
    ) {
        val allAssets: Map<String, AssetDescriptor> get() = speechAssets + translationAssets
    }

    private val originalSpeechAssets: Map<String, AssetDescriptor> = catalog.assets
    private val originalTranslationAssets: Map<String, AssetDescriptor> = extraAssets
    @Volatile private var state = StoreState(
        originalSpeechAssets, originalTranslationAssets, catalog.upstream.modelRevision, extraRevision,
    )
    val tmpDir: File get() = File(directory, ".tmp")
    private val generationFile: File get() = File(directory, GENERATION_FILE)
    private val storageEpochFile: File get() = File(directory, STORAGE_EPOCH_FILE)
    private val dirLock: ReentrantLock get() = lockFor(directory)

    init {
        recoverBackups()
    }

    /** Serializes model-file mutations for one model directory across all repository instances in-process. */
    fun ensureLock(assetId: String): Mutex = ensureLock(directory, assetId)

    /** Marks an all-or-nothing batch with live backups so another repository instance won't roll them back mid-batch. */
    fun beginBatch() {
        activeBatches.computeIfAbsent(keyFor(directory)) { AtomicInteger() }.incrementAndGet()
    }

    fun endBatch() {
        activeBatches.compute(keyFor(directory)) { _, v ->
            if (v == null) null else {
                val next = v.decrementAndGet()
                if (next <= 0) null else v
            }
        }
    }

    /** Serializes a whole multi-asset update batch against other repositories' model resolution. */
    fun batchMutex(): Mutex = batchMutex(directory)

    private val journalFile: File get() = File(tmpDir, BATCH_JOURNAL)
    private val committedFile: File get() = File(tmpDir, BATCH_COMMITTED)

    fun writeBatchJournal(fileNames: List<String>) = withDirectoryLock {
        tmpDir.mkdirs()
        writeAtomicText(journalFile, fileNames.filter { it.isNotBlank() }.joinToString("\n"), tmpDir)
        runCatching { if (committedFile.exists()) committedFile.delete() }
    }

    fun markBatchCommitted() = withDirectoryLock {
        if (journalFile.isFile) atomicMove(journalFile, committedFile)
    }

    fun clearBatchJournal() = withDirectoryLock {
        runCatching { if (journalFile.exists()) journalFile.delete() }
        runCatching { if (committedFile.exists()) committedFile.delete() }
    }

    private fun journalNames(file: File): List<String> = try {
        file.readLines(Charsets.UTF_8).map { it.trim() }.filter { it.isNotEmpty() && !it.contains('/') && !it.contains('\\') && it != "." && it != ".." }
    } catch (_: Throwable) { emptyList() }

    fun <T> withDirectoryLock(block: () -> T): T {
        val lock = dirLock
        lock.lock()
        try { return block() } finally { lock.unlock() }
    }

    fun asset(id: String): AssetDescriptor? {
        val st = state
        return st.speechAssets[id] ?: st.translationAssets[id]
    }
    fun originalSpeechIds(): Set<String> = originalSpeechAssets.keys
    fun originalTranslationIds(): Set<String> = originalTranslationAssets.keys
    fun originalFile(id: String): String? = originalSpeechAssets[id]?.file ?: originalTranslationAssets[id]?.file
    fun isTranslationAsset(id: String): Boolean = originalTranslationAssets.containsKey(id)
    fun isOriginalSpeech(id: String): Boolean = originalSpeechAssets.containsKey(id)
    fun isOriginalTranslation(id: String): Boolean = originalTranslationAssets.containsKey(id)
    fun allAssetIds(): List<String> = state.allAssets.keys.toList()

    private fun revisionOf(asset: AssetDescriptor, st: StoreState = state): String =
        if (st.translationAssets.containsKey(asset.id)) st.translationRevision ?: catalog.upstream.modelRevision else st.speechRevision

    fun applyManifestOverrides(
        speech: Map<String, AssetDescriptor>, speechRevision: String,
        translation: Map<String, AssetDescriptor>, translationRevision: String,
    ) = withDirectoryLock {
        val st = state
        state = st.copy(
            speechAssets = if (speech.isNotEmpty()) originalSpeechAssets + speech else st.speechAssets,
            speechRevision = if (speech.isNotEmpty()) speechRevision else st.speechRevision,
            translationAssets = if (translation.isNotEmpty()) originalTranslationAssets + translation else st.translationAssets,
            translationRevision = if (translation.isNotEmpty()) translationRevision else st.translationRevision,
        )
    }

    fun resetOverrides() = withDirectoryLock {
        state = StoreState(originalSpeechAssets, originalTranslationAssets, catalog.upstream.modelRevision, extraRevision)
    }

    fun finalFile(asset: AssetDescriptor): File = File(directory, asset.file)
    fun metaFile(asset: AssetDescriptor): File = File(directory, asset.file + ".meta")
    fun partFile(asset: AssetDescriptor): File = File(tmpDir, asset.downloadFile + ".part")
    fun partStampFile(asset: AssetDescriptor): File = File(tmpDir, asset.downloadFile + ".part.sha256")
    fun installingFile(asset: AssetDescriptor): File = File(tmpDir, asset.file + ".installing")
    fun backupFile(asset: AssetDescriptor): File = File(tmpDir, asset.file + ".backup")
    fun metaBackupFile(asset: AssetDescriptor): File = File(tmpDir, asset.file + ".meta.backup")

    /** Latest metered download/update generation; bumped whenever installed model files change. */
    fun generation(): Long = readCounter(generationFile)

    @Synchronized
    fun bumpGeneration(): Long = withDirectoryLock {
        val next = maxOf(System.currentTimeMillis(), readCounter(generationFile) + 1)
        writeAtomicText(generationFile, next.toString(), tmpDir)
        next
    }

    /** Bumped on clear/delete so an in-flight install cannot resurrect deleted models. */
    fun storageEpoch(): Long = readCounter(storageEpochFile)

    @Synchronized
    fun bumpStorageEpoch(): Long = withDirectoryLock {
        val next = maxOf(1L, readCounter(storageEpochFile) + 1)
        writeAtomicText(storageEpochFile, next.toString(), tmpDir)
        next
    }

    private fun readCounter(file: File): Long = try {
        file.readText(Charsets.UTF_8).trim().toLongOrNull() ?: 0L
    } catch (_: IOException) { 0L }

    fun readMeta(asset: AssetDescriptor): InstalledMeta? {
        val f = metaFile(asset)
        if (!f.isFile) return null
        return try {
            val o = Json.parse(f.readText(Charsets.UTF_8)).asObject()
            InstalledMeta(o.string("id"), o.string("sha256Gz"), o.string("sha256Raw"), o.string("revision"), o.optLong("rawSize"))
        } catch (_: JsonParseException) { null } catch (_: IOException) { null }
    }

    /** A receipt + raw file for [assetId] regardless of whether its content matches the current target descriptor. */
    fun installedReceipt(assetId: String): InstalledReceipt? {
        val asset = asset(assetId) ?: return null
        val meta = readMeta(asset) ?: return null
        val f = finalFile(asset)
        if (!f.isFile || meta.id != asset.id || f.length() <= 0L) return null
        return InstalledReceipt(asset, meta, f)
    }

    fun hasInstalledContent(assetId: String): Boolean = installedReceipt(assetId) != null

    fun isInstalled(asset: AssetDescriptor): Boolean {
        val st = state
        val f = finalFile(asset)
        if (!f.isFile || f.length() != asset.rawBytes) return false
        val m = readMeta(asset) ?: return false
        return m.id == asset.id && m.sha256Gz.equals(asset.sha256Gz, ignoreCase = true) &&
            m.sha256Raw.equals(asset.sha256Raw, ignoreCase = true) && m.revision == revisionOf(asset, st)
    }

    fun installed(asset: AssetDescriptor): InstalledModel? =
        if (isInstalled(asset)) InstalledModel(asset.id, finalFile(asset).absolutePath, asset.rawBytes, asset.sha256Raw) else null

    /**
     * Locally usable copy: exact target match is preferred, otherwise an older verified receipt + raw
     * file is still usable offline while a model update is pending/failed (the explicit update flow
     * forces the target descriptor download/replace).
     */
    fun usableInstalled(asset: AssetDescriptor): InstalledModel? {
        installed(asset)?.let { return it }
        val receipt = installedReceipt(asset.id) ?: return null
        if (receipt.meta.id != asset.id) return null
        val expectedSize = receipt.meta.rawBytes
        if (expectedSize != null && receipt.file.length() != expectedSize) return null
        if (expectedSize == null) {
            // Legacy receipts (before rawSize was stored): verify the hash once so a truncated/corrupt
            // file is never accepted as a usable fallback.
            val sha = try { Hashing.sha256(receipt.file) } catch (_: IOException) { return null }
            if (!sha.equals(receipt.meta.sha256Raw, ignoreCase = true)) return null
        }
        return InstalledModel(asset.id, receipt.file.absolutePath, receipt.file.length(), receipt.meta.sha256Raw)
    }

    fun writeMeta(asset: AssetDescriptor) = withDirectoryLock {
        val revision = revisionOf(asset)
        if (revision.isEmpty() || revision.length > 128 || revision.any { it == '"' || it == '\\' || it.code < 0x20 }) {
            throw IOException("invalid model revision metadata")
        }
        val text = "{\"id\":\"${asset.id}\",\"sha256Gz\":\"${asset.sha256Gz}\",\"sha256Raw\":\"${asset.sha256Raw}\",\"revision\":\"$revision\",\"rawSize\":${asset.rawBytes}}\n"
        writeAtomicText(metaFile(asset), text, tmpDir)
        val readBack = readMeta(asset) ?: throw IOException("metadata read-back failed")
        if (readBack.id != asset.id || !readBack.sha256Gz.equals(asset.sha256Gz, true) ||
            !readBack.sha256Raw.equals(asset.sha256Raw, true) || readBack.revision != revision ||
            readBack.rawBytes != asset.rawBytes) {
            throw IOException("metadata read-back mismatch")
        }
    }

    fun verifyDeep(asset: AssetDescriptor): Boolean {
        if (!isInstalled(asset)) return false
        return try { Hashing.sha256(finalFile(asset)).equals(asset.sha256Raw, ignoreCase = true) } catch (_: IOException) { false }
    }

    fun delete(asset: AssetDescriptor): Boolean = withDirectoryLock {
        val targets = listOf(
            finalFile(asset), metaFile(asset), partFile(asset), partStampFile(asset),
            installingFile(asset), backupFile(asset), metaBackupFile(asset),
        )
        var any = false
        for (f in targets) if (f.exists() && f.delete()) any = true
        if (any) {
            val next = maxOf(1L, readCounter(storageEpochFile) + 1)
            writeAtomicText(storageEpochFile, next.toString(), tmpDir)
        }
        any
    }

    fun clearAll(): Boolean = withDirectoryLock {
        var any = false
        for (a in state.allAssets.values) {
            val targets = listOf(
                finalFile(a), metaFile(a), partFile(a), partStampFile(a),
                installingFile(a), backupFile(a), metaBackupFile(a),
            )
            for (f in targets) if (f.exists() && f.delete()) any = true
        }
        if (tmpDir.exists() && tmpDir.deleteRecursively()) any = true
        val next = maxOf(1L, readCounter(storageEpochFile) + 1)
        writeAtomicText(storageEpochFile, next.toString(), tmpDir)
        any
    }

    fun cacheSizeBytes(): Long = state.allAssets.keys.sumOf { id -> installedReceipt(id)?.file?.length() ?: 0L }

    /** Drops transaction backups for [asset] after a successful batch update. */
    fun commitBackup(asset: AssetDescriptor) = withDirectoryLock {
        backupFile(asset).delete()
        metaBackupFile(asset).delete()
    }

    /** Restores a transaction backup for [asset] (used to roll back a failed batch update). */
    fun restoreBackup(asset: AssetDescriptor) = withDirectoryLock {
        val rawBackup = backupFile(asset)
        val metaBackup = metaBackupFile(asset)
        if (!rawBackup.isFile) {
            metaBackup.delete()
            return@withDirectoryLock
        }
        val finalFile = finalFile(asset)
        val metaFile = metaFile(asset)
        runCatching { if (finalFile.exists()) finalFile.delete() }
        atomicMove(rawBackup, finalFile)
        if (metaBackup.isFile) {
            runCatching { if (metaFile.exists()) metaFile.delete() }
            atomicMove(metaBackup, metaFile)
        } else {
            runCatching { if (metaFile.exists()) metaFile.delete() }
        }
    }

    /**
     * Rolls back any interrupted atomic replace left in `.tmp` (raw `.backup` plus optional
     * `.meta.backup`) to the previous consistent raw+meta pair. Called at repository startup.
     */
    private fun recoverBackups() = withDirectoryLock {
        if ((activeBatches[keyFor(directory)]?.get() ?: 0) > 0) return@withDirectoryLock
        val tmp = tmpDir
        if (!tmp.isDirectory) return@withDirectoryLock
        // A committed batch marker means all replacements succeeded; finish by dropping backups.
        if (committedFile.isFile) {
            tmp.listFiles()?.forEach { if (it.name.endsWith(".backup")) runCatching { it.delete() } }
            runCatching { committedFile.delete() }
            runCatching { journalFile.delete() }
            return@withDirectoryLock
        }
        // An active (uncommitted) journal means the process died mid-batch: restore every tracked
        // asset so the set is never left half old/half new.
        if (journalFile.isFile) {
            for (rawName in journalNames(journalFile)) {
                val final = File(directory, rawName)
                val meta = File(directory, rawName + ".meta")
                val rawBackup = File(tmp, rawName + ".backup")
                val metaBackup = File(tmp, rawName + ".meta.backup")
                try {
                    if (rawBackup.isFile) {
                        runCatching { if (final.exists()) final.delete() }
                        atomicMove(rawBackup, final)
                        if (metaBackup.isFile) {
                            runCatching { if (meta.exists()) meta.delete() }
                            atomicMove(metaBackup, meta)
                        } else runCatching { if (meta.exists()) meta.delete() }
                    } else if (metaBackup.isFile) {
                        runCatching { if (meta.exists()) meta.delete() }
                        atomicMove(metaBackup, meta)
                    }
                } catch (_: Throwable) { }
            }
            tmp.listFiles()?.forEach { if (it.name.endsWith(".backup")) runCatching { it.delete() } }
            runCatching { journalFile.delete() }
            return@withDirectoryLock
        }
        // Legacy fallback: stray single-asset backups from before journals existed.
        val files = tmp.listFiles() ?: return@withDirectoryLock
        for (b in files) {
            if (!b.name.endsWith(".backup")) continue
            if (b.name.endsWith(".meta.backup")) {
                val rawBackup = File(tmp, b.name.removeSuffix(".meta.backup") + ".backup")
                if (!rawBackup.isFile) b.delete()
                continue
            }
            val rawName = b.name.removeSuffix(".backup")
            val final = File(directory, rawName)
            val meta = File(directory, rawName + ".meta")
            val metaBackup = File(tmp, rawName + ".meta.backup")
            try {
                runCatching { if (final.exists()) final.delete() }
                atomicMove(b, final)
                if (metaBackup.isFile) atomicMove(metaBackup, meta) else runCatching { if (meta.exists()) meta.delete() }
            } catch (_: Throwable) { }
        }
    }

    companion object {
        const val GENERATION_FILE = ".model-generation"
        const val STORAGE_EPOCH_FILE = ".model-storage-epoch"
        private const val BATCH_JOURNAL = "update-batch.journal"
        private const val BATCH_COMMITTED = "update-batch.committed"
        private val dirLocks = ConcurrentHashMap<String, ReentrantLock>()
        private val assetLocks = ConcurrentHashMap<String, Mutex>()
        private val activeBatches = ConcurrentHashMap<String, AtomicInteger>()
        private val batchLocks = ConcurrentHashMap<String, Mutex>()
        private fun batchMutex(dir: File): Mutex = batchLocks.computeIfAbsent(keyFor(dir)) { Mutex() }
        private fun keyFor(dir: File): String = try { dir.canonicalPath } catch (_: IOException) { dir.absolutePath }
        private fun lockFor(dir: File): ReentrantLock = dirLocks.computeIfAbsent(keyFor(dir)) { ReentrantLock() }
        /** Shared per-directory+asset suspend mutex so multiple repositories never download the same asset concurrently. */
        fun ensureLock(dir: File, assetId: String): Mutex =
            assetLocks.computeIfAbsent(keyFor(dir) + "|" + assetId) { Mutex() }
    }
}
