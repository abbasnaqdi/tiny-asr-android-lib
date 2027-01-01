package com.tinyasr.sample.data.model

import com.tinyasr.android.AssetDescriptor
import com.tinyasr.android.loadTinyAsrCatalog
import com.tinyasr.sample.domain.ModelRepositoryException
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream

class ModelInstallerSafetyTest {
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun gzip(b: ByteArray) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()

    @Test fun rejectsGzipBombRawSizeMismatchRawHashMismatchAndMissingPart() {
        val dir = File.createTempFile("tinyasr-installer", "").apply { delete(); mkdirs() }
        try {
            val store = ModelStore(dir, loadTinyAsrCatalog())
            val installer = ModelInstaller(store)
            val raw = ByteArray(4096) { (it % 97).toByte() }
            val gz = gzip(raw)
            val part = File(dir, "payload.gz").apply { writeBytes(gz) }
            // Declared raw size smaller than decompressed payload: aborts while streaming (gzip-bomb guard).
            val declaredSmall = AssetDescriptor("p1", "p1.tzf", "p1.tzf.gz", gz.size.toLong(), 100, sha(gz), sha(raw))
            try { installer.verifyAndInstall(declaredSmall, part); fail("gzip bomb accepted") }
            catch (e: ModelRepositoryException.CorruptAsset) { assertTrue(e.reason, e.reason.contains("exceeds expected")) }
            // Declared raw size larger than payload.
            val declaredLarge = declaredSmall.copy(rawBytes = raw.size + 10L)
            try { installer.verifyAndInstall(declaredLarge, part); fail("short payload accepted") }
            catch (e: ModelRepositoryException.CorruptAsset) { assertTrue(e.reason, e.reason.contains("raw size mismatch")) }
            // Raw hash mismatch.
            val badHash = declaredSmall.copy(rawBytes = raw.size.toLong(), sha256Raw = "0".repeat(64))
            try { installer.verifyAndInstall(badHash, part); fail("bad raw hash accepted") }
            catch (e: ModelRepositoryException.CorruptAsset) { assertTrue(e.reason, e.reason.contains("raw sha256 mismatch")) }
            // Gzip hash mismatch.
            val badGz = declaredSmall.copy(rawBytes = raw.size.toLong(), sha256Raw = sha(raw), sha256Gz = "f".repeat(64))
            try { installer.verifyAndInstall(badGz, part); fail("bad gz hash accepted") }
            catch (e: ModelRepositoryException.CorruptAsset) { assertTrue(e.reason, e.reason.contains("gzip sha256 mismatch")) }
            // Missing part and truncated/corrupt gzip.
            val good = declaredSmall.copy(rawBytes = raw.size.toLong(), sha256Raw = sha(raw))
            try { installer.verifyAndInstall(good, File(dir, "missing.gz")); fail("missing part accepted") }
            catch (e: ModelRepositoryException.CorruptAsset) { assertTrue(e.reason.contains("download file missing")) }
            val corrupt = File(dir, "corrupt.gz").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
            try { installer.verifyAndInstall(good.copy(sha256Gz = sha(corrupt.readBytes())), corrupt); fail("corrupt gzip accepted") }
            catch (e: ModelRepositoryException.CorruptAsset) { assertTrue(e.reason, e.reason.contains("gzip decode failed")) }
            // Success path installs raw payload + meta and removes part.
            val installed = installer.verifyAndInstall(good, part)
            assertEquals("p1", installed.assetId)
            assertArrayEquals(raw, File(installed.path).readBytes())
            assertFalse(part.exists())
            assertTrue(File(dir, "p1.tzf.meta").isFile)
            // Second install with a broken meta target rolls back via backup path if possible; at least idempotent success.
            assertEquals(installed.path, installer.verifyAndInstall(good, File(dir, "payload.gz").apply { writeBytes(gz) }).path)
        } finally { dir.deleteRecursively() }
    }
}
