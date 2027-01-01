package com.tinyasr.sample.domain

import com.tinyasr.android.Language
import com.tinyasr.android.LanguageInfo
import com.tinyasr.android.ModelPack
import com.tinyasr.android.TinyAsrCatalog
import com.tinyasr.android.TinyTranslateCatalog
import com.tinyasr.android.TranslateFiles
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.InputStream

/** A verified model asset installed by the app in its private storage. */
data class InstalledModel(
    val assetId: String,
    val path: String,
    val bytes: Long,
    val sha256: String,
)

enum class DownloadPhase { CONNECTING, DOWNLOADING, VERIFYING, INSTALLING, DONE }

/** User-visible installed model asset entry for per-asset management. */
data class InstalledModelInfo(
    val assetId: String,
    val displayName: String,
    val bytes: Long,
    val translation: Boolean,
    val kind: String = "asset",
)

data class DownloadProgress(
    val assetId: String,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val fraction: Float,
    val phase: DownloadPhase,
)

/** Result of local/bundled model preflight for a language. */
sealed interface ModelResolution {
    data class Ready(val language: LanguageInfo, val pack: ModelPack, val installed: InstalledModel) : ModelResolution
    data class Bundled(val language: LanguageInfo, val pack: ModelPack) : ModelResolution
    data class NeedsDownload(val language: LanguageInfo, val pack: ModelPack, val gzipBytes: Long) : ModelResolution
    data class Ambiguous(val languageCode: String, val installed: List<LanguageInfo>) : ModelResolution
    data class Unsupported(val languageCode: String) : ModelResolution
    data class Auto(val lidInstalled: Boolean, val vadInstalled: Boolean, val lidGzipBytes: Long) : ModelResolution
}

/** App-side model errors (the library itself never downloads or stores models). */
sealed class ModelRepositoryException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    abstract val code: String

    class InvalidInput(message: String) : ModelRepositoryException(message) {
        override val code: String get() = "INVALID_INPUT"
    }

    class InsufficientStorage(val requiredBytes: Long, val availableBytes: Long) :
        ModelRepositoryException("Insufficient storage: need $requiredBytes bytes, available $availableBytes") {
        override val code: String get() = "INSUFFICIENT_STORAGE"
    }

    class ModelMissing(val assetId: String) :
        ModelRepositoryException("Model asset not installed and network is disabled: $assetId") {
        override val code: String get() = "MODEL_MISSING"
    }

    class Download(val assetId: String, message: String, cause: Throwable? = null) :
        ModelRepositoryException("Download failed for $assetId: $message", cause) {
        override val code: String get() = "MODEL_DOWNLOAD"
    }

    class CorruptAsset(val assetId: String, val reason: String) :
        ModelRepositoryException("Corrupt asset $assetId: $reason") {
        override val code: String get() = "CORRUPT_ASSET"
    }

    class UpdateManifest(reason: String) :
        ModelRepositoryException("Model update manifest error: $reason") {
        override val code: String get() = "UPDATE_MANIFEST"
    }

    class UpdateRequired(reason: String) :
        ModelRepositoryException("App update required for model manifest: $reason") {
        override val code: String get() = "UPDATE_REQUIRED"
    }
}

/**
 * App-owned model catalog, downloading and storage. Models are downloaded from the pinned
 * Hugging Face revision (or installed from bundled assets / files / streams) and persisted in
 * `modelDirectory`; the library only receives the resulting local file paths through
 * [com.tinyasr.android.ModelSource].
 */
interface ModelRepository {
    val catalog: TinyAsrCatalog
    val modelDirectory: File
    /** Latest download progress, or null when idle. */
    val progress: StateFlow<DownloadProgress?>

    fun resolve(language: Language, packId: String? = null): ModelResolution
    fun installed(assetId: String): InstalledModel?
    fun installedPacks(): List<String>
    /** Number of installed model assets across speech + translation catalogs. */
    fun installedAssetCount(): Int = installedPacks().size
    fun cacheSizeBytes(): Long

    suspend fun ensurePack(packId: String, onProgress: (DownloadProgress) -> Unit = {}): InstalledModel
    suspend fun ensureComponent(componentId: String, onProgress: (DownloadProgress) -> Unit = {}): InstalledModel
    suspend fun installFromFile(assetId: String, source: File, onProgress: (DownloadProgress) -> Unit = {}): InstalledModel
    suspend fun installFromUrl(assetId: String, url: String, onProgress: (DownloadProgress) -> Unit = {}): InstalledModel
    suspend fun installFromStream(assetId: String, input: InputStream, onProgress: (DownloadProgress) -> Unit = {}): InstalledModel
    suspend fun installFromAssets(assetPath: String, onProgress: (DownloadProgress) -> Unit = {}): InstalledModel

    fun delete(assetId: String): Boolean
    fun deletePack(packId: String): Boolean
    fun clearAll(): Boolean
    /** Installed assets with localized-ish display labels and sizes for per-model management UI. */
    fun installedModelInfos(): List<InstalledModelInfo> = emptyList()
    /** Updates the manifest URL when the user switches update channel (no-op if unconfigured). */
    fun setUpdateManifestUrl(url: String?) {}

    /** Optional app-owned TinyTranslate catalog; null when translation isn't configured. */
    val translateCatalog: TinyTranslateCatalog? get() = null
    /** True when all five packs for the directed pair are installed locally. */
    fun translatePairInstalled(source: Language, target: Language): Boolean = false
    /** Total compressed download size for the directed pair (0 if unavailable). */
    fun translatePairBytes(source: Language, target: Language): Long = 0L
    /** Downloads/verifies/installs the five packs and returns local files for the library engine. */
    suspend fun translateFiles(source: Language, target: Language): TranslateFiles? = null

    /** True when a remote update-manifest source is configured (always in the production app). */
    val updatesConfigured: Boolean get() = false
    /** Monotonic marker bumped whenever model files are installed/updated/deleted (for warm-engine invalidation). */
    fun modelGeneration(): Long = 0L
    /** Reloads persisted update-manifest descriptors/receipts from disk (used by long-lived IME repositories). */
    fun refreshModelMetadata() {}
    /**
     * Fetches/validates the remote update manifest, persists its metadata, rewrites receipts for
     * unchanged installed assets and returns the installed assets whose content changed.
     * Throws [ModelRepositoryException] on network/manifest errors.
     */
    suspend fun checkModelUpdates(): ModelUpdateCheck =
        throw ModelRepositoryException.InvalidInput("Model updates are not configured")
    /** Downloads/verifies/atomically replaces each updated asset; returns the number applied. */
    suspend fun applyModelUpdates(updates: List<ModelUpdateInfo>, onProgress: (ModelUpdateProgress) -> Unit = {}): Int = 0
}
