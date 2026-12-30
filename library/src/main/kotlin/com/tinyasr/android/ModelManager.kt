package com.tinyasr.android

import java.io.File
import java.io.InputStream

data class InstalledAsset(
    val assetId: String,
    val path: String,
    val bytes: Long,
    val sha256: String,
)

enum class DownloadPhase { CONNECTING, DOWNLOADING, VERIFYING, INSTALLING, DONE }

data class DownloadProgress(
    val assetId: String,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val fraction: Float,
    val phase: DownloadPhase,
)

/** Model catalog and local model storage management. */
interface ModelManager {
    val catalog: TinyAsrCatalog
    val modelDirectory: File

    fun installed(assetId: String): InstalledAsset?
    fun installedPacks(): List<String>
    fun cacheSizeBytes(): Long

    suspend fun ensurePack(packId: String, onProgress: (DownloadProgress) -> Unit = {}): InstalledAsset
    suspend fun ensureComponent(componentId: String, onProgress: (DownloadProgress) -> Unit = {}): InstalledAsset

    suspend fun installFromFile(assetId: String, source: File, onProgress: (DownloadProgress) -> Unit = {}): InstalledAsset

    /** Downloads one catalog asset from an explicit URL (HTTPS, or loopback HTTP for tests), verifies its SHA-256 and installs it atomically. */
    suspend fun installFromUrl(assetId: String, url: String, onProgress: (DownloadProgress) -> Unit = {}): InstalledAsset
    suspend fun installFromStream(assetId: String, input: InputStream, onProgress: (DownloadProgress) -> Unit = {}): InstalledAsset
    suspend fun installFromAssets(assetPath: String, onProgress: (DownloadProgress) -> Unit = {}): InstalledAsset

    fun delete(assetId: String): Boolean
    fun deletePack(packId: String): Boolean
    fun clearAll(): Boolean
}
