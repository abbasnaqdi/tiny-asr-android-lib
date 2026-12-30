package com.tinyasr.android.internal.model

import com.tinyasr.android.AssetDescriptor
import com.tinyasr.android.InstalledAsset
import com.tinyasr.android.TinyAsrCatalog
import com.tinyasr.android.TinyAsrException
import com.tinyasr.android.internal.Json
import com.tinyasr.android.internal.JsonParseException
import com.tinyasr.android.internal.asObject
import com.tinyasr.android.internal.obj
import com.tinyasr.android.internal.string
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal fun atomicMove(from: File, to: File) {
    to.parentFile?.mkdirs()
    try {
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } catch (_: AtomicMoveNotSupportedException) {
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }
}

internal data class InstalledMeta(val id: String, val sha256Gz: String, val sha256Raw: String, val revision: String)

internal class ModelStore(val directory: File, private val catalog: TinyAsrCatalog) {
    val tmpDir: File get() = File(directory, ".tmp")

    fun finalFile(asset: AssetDescriptor): File = File(directory, asset.file)
    fun metaFile(asset: AssetDescriptor): File = File(directory, asset.file + ".meta")
    fun partFile(asset: AssetDescriptor): File = File(tmpDir, asset.downloadFile + ".part")
    fun installingFile(asset: AssetDescriptor): File = File(tmpDir, asset.file + ".installing")

    fun readMeta(asset: AssetDescriptor): InstalledMeta? {
        val f = metaFile(asset)
        if (!f.isFile) return null
        return try {
            val o = Json.parse(f.readText(Charsets.UTF_8)).asObject().let { json ->
                InstalledMeta(json.string("id"), json.string("sha256Gz"), json.string("sha256Raw"), json.string("revision"))
            }
            o
        } catch (_: JsonParseException) { null } catch (_: IOException) { null }
    }

    fun isInstalled(asset: AssetDescriptor): Boolean {
        val f = finalFile(asset)
        if (!f.isFile || f.length() != asset.rawBytes) return false
        val m = readMeta(asset) ?: return false
        return m.id == asset.id && m.sha256Gz == asset.sha256Gz && m.sha256Raw == asset.sha256Raw && m.revision == catalog.upstream.modelRevision
    }

    fun installed(asset: AssetDescriptor): InstalledAsset? =
        if (isInstalled(asset)) InstalledAsset(asset.id, finalFile(asset).absolutePath, asset.rawBytes, asset.sha256Raw) else null

    fun writeMeta(asset: AssetDescriptor) {
        directory.mkdirs()
        val text = "{\"id\":\"${asset.id}\",\"sha256Gz\":\"${asset.sha256Gz}\",\"sha256Raw\":\"${asset.sha256Raw}\",\"revision\":\"${catalog.upstream.modelRevision}\"}\n"
        val tmp = File(directory, asset.file + ".meta.tmp")
        tmp.writeText(text, Charsets.UTF_8)
        atomicMove(tmp, metaFile(asset))
    }

    fun verifyDeep(asset: AssetDescriptor): Boolean {
        if (!isInstalled(asset)) return false
        return try { Hashing.sha256(finalFile(asset)).equals(asset.sha256Raw, ignoreCase = true) } catch (_: IOException) { false }
    }

    fun delete(asset: AssetDescriptor): Boolean {
        var any = false
        for (f in listOf(finalFile(asset), metaFile(asset), partFile(asset), installingFile(asset), File(directory, asset.file + ".meta.tmp"))) {
            if (f.exists() && f.delete()) any = true
        }
        return any
    }

    fun clearAll(): Boolean {
        var any = false
        for (a in catalog.assets.values) if (delete(a)) any = true
        if (tmpDir.exists() && tmpDir.deleteRecursively()) any = true
        return any
    }

    fun cacheSizeBytes(): Long = catalog.assets.values.sumOf { installed(it)?.bytes ?: 0L }
}
