package com.tinyasr.sample.data.model
import com.tinyasr.sample.domain.*

import com.tinyasr.android.AssetDescriptor
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

internal class ModelInstaller(private val store: ModelStore) {
    private fun sha256Cancellable(file: File, checkCancelled: () -> Unit): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                checkCancelled()
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return Hashing.hex(md.digest())
    }

    /**
     * Verifies [partFile] (gzip SHA-256, gzip CRC/size, raw size and raw SHA-256) and atomically
     * installs the decompressed payload. The old raw file + receipt are kept as backups until the
     * new pair is verified and read back; any failure/cancellation restores the old model intact.
     */
    fun verifyAndInstall(
        asset: AssetDescriptor, partFile: File, checkCancelled: () -> Unit = {}, keepBackup: Boolean = false,
    ): InstalledModel {
        checkCancelled()
        if (!partFile.isFile) throw ModelRepositoryException.CorruptAsset(asset.id, "download file missing")
        val gzSha = try { sha256Cancellable(partFile, checkCancelled) } catch (e: IOException) {
            throw ModelRepositoryException.CorruptAsset(asset.id, "cannot read download: ${e.message}")
        }
        if (!gzSha.equals(asset.sha256Gz, ignoreCase = true)) {
            throw ModelRepositoryException.CorruptAsset(asset.id, "gzip sha256 mismatch")
        }
        val installing = store.installingFile(asset)
        installing.parentFile?.mkdirs()
        try {
            val md = MessageDigest.getInstance("SHA-256")
            var total = 0L
            GZIPInputStream(FileInputStream(partFile), 64 * 1024).use { gz ->
                FileOutputStream(installing).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        checkCancelled()
                        val n = gz.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > asset.rawBytes) {
                            throw ModelRepositoryException.CorruptAsset(asset.id, "decompressed payload exceeds expected ${asset.rawBytes} bytes")
                        }
                        md.update(buf, 0, n)
                        out.write(buf, 0, n)
                    }
                    out.flush()
                    out.fd.sync()
                }
            }
            if (total != asset.rawBytes) {
                throw ModelRepositoryException.CorruptAsset(asset.id, "raw size mismatch: got $total, expected ${asset.rawBytes}")
            }
            val rawSha = Hashing.hex(md.digest())
            if (!rawSha.equals(asset.sha256Raw, ignoreCase = true)) {
                throw ModelRepositoryException.CorruptAsset(asset.id, "raw sha256 mismatch")
            }
            val installed = store.withDirectoryLock {
                checkCancelled()
                val finalFile = store.finalFile(asset)
                val metaFile = store.metaFile(asset)
                val rawBackup = store.backupFile(asset)
                val metaBackup = store.metaBackupFile(asset)
                rawBackup.delete()
                metaBackup.delete()
                val hadOldRaw = finalFile.isFile
                val hadOldMeta = metaFile.isFile
                try {
                    if (hadOldMeta) {
                        metaBackup.parentFile?.mkdirs()
                        metaFile.copyTo(metaBackup, overwrite = true)
                    }
                    if (hadOldRaw) atomicMove(finalFile, rawBackup)
                } catch (e: Throwable) {
                    runCatching { metaBackup.delete() }
                    if (e is IOException) throw ModelRepositoryException.CorruptAsset(asset.id, "backup failed: ${e.message}")
                    throw e
                }
                var committed = false
                try {
                    checkCancelled()
                    atomicMove(installing, finalFile)
                    store.writeMeta(asset)
                    val result = store.installed(asset)
                        ?: throw ModelRepositoryException.CorruptAsset(asset.id, "installed file missing after move")
                    committed = true
                    if (!keepBackup) {
                        rawBackup.delete()
                        metaBackup.delete()
                    }
                    result
                } catch (e: Throwable) {
                    // Roll back to the previous consistent raw + metadata pair.
                    runCatching { if (finalFile.exists()) finalFile.delete() }
                    runCatching { if (hadOldRaw && rawBackup.isFile) atomicMove(rawBackup, finalFile) }
                    runCatching {
                        if (hadOldMeta && metaBackup.isFile) atomicMove(metaBackup, metaFile)
                        else if (!hadOldMeta && metaFile.exists()) metaFile.delete()
                    }
                    if (e is IOException) throw ModelRepositoryException.CorruptAsset(asset.id, "metadata write failed: ${e.message}")
                    throw e
                } finally {
                    if (committed && !keepBackup) {
                        runCatching { rawBackup.delete() }
                        runCatching { metaBackup.delete() }
                    }
                }
            }
            partFile.delete()
            store.partStampFile(asset).delete()
            return installed
        } catch (e: ModelRepositoryException.CorruptAsset) {
            installing.delete()
            throw e
        } catch (e: IOException) {
            installing.delete()
            throw ModelRepositoryException.CorruptAsset(asset.id, "gzip decode failed: ${e.message}")
        } catch (t: Throwable) {
            installing.delete()
            throw t
        }
    }
}
