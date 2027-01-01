package com.tinyasr.sample.domain

/** One installed model asset whose remote descriptor/content differs from the latest manifest. */
/** Update feed channel: stable (default) or beta (pre-release manifest). */
enum class UpdateChannel(val code: String) {
    Stable("stable"),
    Beta("beta");

    companion object {
        fun fromCode(code: String?): UpdateChannel = entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: Stable
    }
}

const val STABLE_UPDATE_MANIFEST_URL =
    "https://raw.githubusercontent.com/abbasnaqdi/tiny-asr-android-lib/main/catalog/model-update-manifest.json"
const val BETA_UPDATE_MANIFEST_URL =
    "https://raw.githubusercontent.com/abbasnaqdi/tiny-asr-android-lib/main/catalog/model-update-manifest-beta.json"

internal fun manifestUrlForChannel(channel: UpdateChannel): String =
    if (channel == UpdateChannel.Beta) BETA_UPDATE_MANIFEST_URL else STABLE_UPDATE_MANIFEST_URL

data class ModelUpdateInfo(
    val assetId: String,
    val oldSha256: String,
    val newSha256: String,
    val gzipBytes: Long,
    val rawBytes: Long,
    val translation: Boolean,
    val oldSha256Gz: String = "",
    val newSha256Gz: String = "",
    val manifestVersion: Int = 0,
)

sealed interface ModelUpdateCheck {
    val manifestVersion: Int

    data class UpToDate(override val manifestVersion: Int) : ModelUpdateCheck
    data class Available(
        val updates: List<ModelUpdateInfo>,
        val totalBytes: Long,
        override val manifestVersion: Int,
    ) : ModelUpdateCheck
}

data class ModelUpdateProgress(
    val assetId: String,
    /** 0-based index of the asset currently being downloaded/applied. */
    val assetIndex: Int,
    val totalAssets: Int,
    val assetFraction: Float,
    val overallFraction: Float,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val phase: DownloadPhase?,
)
