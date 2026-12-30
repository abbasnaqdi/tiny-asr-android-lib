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

/** Result of preflight model resolution for a language (installed / download needed / ambiguous / unsupported). */
sealed interface ModelResolution {
    /** Exactly one usable pack is installed (or the requested `packId` is installed). */
    data class Ready(val language: LanguageInfo, val pack: ModelPack, val installed: InstalledAsset) : ModelResolution
    /** No matching pack is installed, but a bundled asset in the app/AAR can install it offline. */
    data class Bundled(val language: LanguageInfo, val pack: ModelPack) : ModelResolution
    /** No matching pack is installed; this canonical/selected pack must be downloaded first. */
    data class NeedsDownload(val language: LanguageInfo, val pack: ModelPack, val gzipBytes: Long) : ModelResolution
    /** Several installed packs can recognize the language; choose one via `packId`. */
    data class Ambiguous(val languageCode: String, val installed: List<LanguageInfo>) : ModelResolution
    /** Language code not in the catalog (or pack does not contain it). */
    data class Unsupported(val languageCode: String) : ModelResolution
    /** `Language.AUTO`: reports whether TinyLID and VAD are installed. */
    data class Auto(val lidInstalled: Boolean, val vadInstalled: Boolean, val lidGzipBytes: Long) : ModelResolution
}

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

    /** Resolves which model pack would be used for [language] (installed-aware, ambiguity-aware). */
    fun resolve(language: Language, packId: String? = null): ModelResolution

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
