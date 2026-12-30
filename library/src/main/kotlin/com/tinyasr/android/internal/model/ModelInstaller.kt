package com.tinyasr.android.internal.model

import com.tinyasr.android.AssetDescriptor
import com.tinyasr.android.InstalledAsset
import com.tinyasr.android.TinyAsrException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

internal class ModelInstaller(private val store: ModelStore) {
    /**
     * Verifies [partFile] (gzip SHA-256, gzip CRC/size, raw size and raw SHA-256) and atomically
     * installs the decompressed payload. A valid already-installed file is never touched on
     * failure; temp files are cleaned up.
     */
    fun verifyAndInstall(asset: AssetDescriptor, partFile: File): InstalledAsset {
        if (!partFile.isFile) throw TinyAsrException.CorruptAsset(asset.id, "download file missing")
        val gzSha = try { Hashing.sha256(partFile) } catch (e: IOException) {
            throw TinyAsrException.CorruptAsset(asset.id, "cannot read download: ${e.message}")
        }
        if (!gzSha.equals(asset.sha256Gz, ignoreCase = true)) {
            throw TinyAsrException.CorruptAsset(asset.id, "gzip sha256 mismatch")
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
                        val n = gz.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > asset.rawBytes) {
                            throw TinyAsrException.CorruptAsset(asset.id, "decompressed payload exceeds expected ${asset.rawBytes} bytes")
                        }
                        md.update(buf, 0, n)
                        out.write(buf, 0, n)
                    }
                    out.flush()
                    out.fd.sync()
                }
            }
            if (total != asset.rawBytes) {
                throw TinyAsrException.CorruptAsset(asset.id, "raw size mismatch: got $total, expected ${asset.rawBytes}")
            }
            val rawSha = Hashing.hex(md.digest())
            if (!rawSha.equals(asset.sha256Raw, ignoreCase = true)) {
                throw TinyAsrException.CorruptAsset(asset.id, "raw sha256 mismatch")
            }
            atomicMove(installing, store.finalFile(asset))
            try {
                store.writeMeta(asset)
            } catch (e: IOException) {
                store.finalFile(asset).delete()
                throw TinyAsrException.CorruptAsset(asset.id, "metadata write failed: ${e.message}")
            }
            partFile.delete()
            return store.installed(asset) ?: throw TinyAsrException.CorruptAsset(asset.id, "installed file missing after move")
        } catch (e: TinyAsrException.CorruptAsset) {
            installing.delete()
            throw e
        } catch (e: IOException) {
            installing.delete()
            throw TinyAsrException.CorruptAsset(asset.id, "gzip decode failed: ${e.message}")
        } catch (t: Throwable) {
            installing.delete()
            throw t
        }
    }
}
