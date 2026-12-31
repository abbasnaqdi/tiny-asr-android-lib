package com.tinyasr.android

import com.tinyasr.android.internal.CatalogParser
import java.io.File

sealed interface Threading {
    /** Pin the native worker to the big CPU cluster and use its core count (falls back to 1). */
    data object Auto : Threading
    data class Fixed(val threads: Int) : Threading
}

data class ContextHints(
    val title: String? = null,
    val description: String? = null,
    val caption: String? = null,
    val phrases: List<String> = emptyList(),
    /** Context-biasing boost; <= 0 uses the upstream default (1.5). */
    val boost: Float = 0f,
)

enum class AudioSource { AUTO, VOICE_RECOGNITION, MIC }

data class AudioConfig(
    val sampleRate: Int = 16_000,
    val channel: Int = 1,
    val chunkMillis: Int = 20,
    val audioSource: AudioSource = AudioSource.AUTO,
)

/**
 * Decoding accuracy/speed preset. TinyASR ships one INT4 weight set per language pack; the trade-off
 * comes from the full-context search width and live re-decoding: Fast = greedy (beam 1) + low-CPU live,
 * Balanced = upstream default beam (4), Accurate = beam 8 full-context search (slower, most accurate).
 * An explicit [TinyAsrConfig.beamWidth] overrides the preset's beam.
 */
enum class RecognitionMode { Fast, Balanced, Accurate }

/** Power/battery profile. [Automatic] becomes [LowPower] when Android battery saver is on. */
enum class PowerMode {
    /** Let the library choose: Balanced, or LowPower when the system power-save mode is active. */
    Automatic,
    /** Default accuracy/performance balance. */
    Balanced,
    /** Battery-friendly: single worker thread, low-CPU live re-decoding, greedy default beam. */
    LowPower,
}

/** How to handle a language that matches more than one installed model pack. */
enum class AmbiguityPolicy {
    /** Throw [TinyAsrException.AmbiguousModel] listing the installed candidates (explicit languages). */
    Error,
    /** Use the catalog's canonical default pack for that language. */
    PreferDefault,
}

data class TranscribeOptions(
    val language: Language? = null,
    val packId: String? = null,
    val beamWidth: Int? = null,
    val contextHints: ContextHints? = null,
    val paragraphing: Boolean? = null,
)

data class ListeningOptions(
    val language: Language? = null,
    val packId: String? = null,
    val beamWidth: Int? = null,
    val lowCpuMode: Boolean? = null,
    val audioConfig: AudioConfig? = null,
    val contextHints: ContextHints? = null,
    val stopOnSilence: Boolean = false,
)

data class TinyAsrConfig(
    val language: Language = Language.AUTO,
    /** Force a specific model pack (otherwise installed-aware resolution chooses; see [AmbiguityPolicy]). */
    val packId: String? = null,
    /** Full-context beam width: 0 = upstream default (4), 1 = greedy. Overrides [recognitionMode]. */
    val beamWidth: Int = 0,
    val lowCpuMode: Boolean = false,
    /** Enable the optional `tinypar` paragraph/line-break model (downloads 0.7 MB when not bundled). */
    val paragraphing: Boolean = true,
    val threads: Threading = Threading.Auto,
    val modelDirectory: File? = null,
    val downloadBaseUrl: String? = null,
    val contextHints: ContextHints = ContextHints(),
    val networkAllowed: Boolean = true,
    val audioConfig: AudioConfig = AudioConfig(),
    val powerMode: PowerMode = PowerMode.Automatic,
    val ambiguityPolicy: AmbiguityPolicy = AmbiguityPolicy.Error,
    val recognitionMode: RecognitionMode = RecognitionMode.Balanced,
    /**
     * Local runtime model files supplied by the caller, keyed by asset id (`"fa"`, `"en-fa"`, `"vad"`,
     * `"tinylid"`, `"tinypar"`). Values may be uncompressed runtime files (`.tzf`, `silero_vad.onnx`, …)
     * or official `.gz` distribution files (verified against the catalog SHA-256 and installed).
     */
    val modelFiles: Map<String, File> = emptyMap(),
)

/**
 * Flat, natural builder for `TinyAsr.create(context) { … }`. Every property has a default; the
 * immutable [TinyAsrConfig] is equally valid (`TinyAsr.create(context, TinyAsrConfig(...))`).
 */
class TinyAsrConfigBuilder {
    var language: Language = Language.AUTO
    var packId: String? = null
    var beamWidth: Int = 0
    var lowCpuMode: Boolean = false
    var paragraphing: Boolean = true
    var threads: Threading = Threading.Auto
    var modelDirectory: File? = null
    var downloadBaseUrl: String? = null
    var contextHints: ContextHints = ContextHints()
    var networkAllowed: Boolean = true
    var audioConfig: AudioConfig = AudioConfig()
    var powerMode: PowerMode = PowerMode.Automatic
    var ambiguityPolicy: AmbiguityPolicy = AmbiguityPolicy.Error
    var recognitionMode: RecognitionMode = RecognitionMode.Balanced
    val modelFiles: MutableMap<String, File> = LinkedHashMap()

    /** Shorthand for `networkAllowed = !value`. */
    var offline: Boolean
        get() = !networkAllowed
        set(value) { networkAllowed = !value }

    fun model(assetId: String, file: File) {
        modelFiles[assetId] = file
    }

    /** Infers the asset id from the catalog file name (`fa.tzf`, `fa.tzf.gz`, `silero_vad.onnx`, …). */
    fun model(file: File) {
        val catalog = CatalogParser.loadEmbedded()
        val id = catalog.assets.values.firstOrNull { it.file == file.name || it.downloadFile == file.name || file.name == it.id + ".tzf" }?.id
            ?: throw TinyAsrException.InvalidInput("Unknown model file name '${file.name}'; use model(assetId, file)")
        modelFiles[id] = file
    }

    fun build(): TinyAsrConfig = TinyAsrConfig(
        language = language, packId = packId, beamWidth = beamWidth, lowCpuMode = lowCpuMode,
        paragraphing = paragraphing, threads = threads, modelDirectory = modelDirectory,
        downloadBaseUrl = downloadBaseUrl, contextHints = contextHints, networkAllowed = networkAllowed,
        audioConfig = audioConfig, powerMode = powerMode, ambiguityPolicy = ambiguityPolicy,
        recognitionMode = recognitionMode, modelFiles = modelFiles.toMap(),
    )
}

internal fun validateConfig(config: TinyAsrConfig) {
    if (config.beamWidth < 0) throw TinyAsrException.InvalidInput("beamWidth must be >= 0 (0 = default)")
    val t = config.threads
    if (t is Threading.Fixed && t.threads < 1) throw TinyAsrException.InvalidInput("threads must be >= 1")
    if (config.audioConfig.channel != 1) throw TinyAsrException.InvalidInput("Only mono capture is supported (channel = 1)")
    if (config.audioConfig.sampleRate <= 0) throw TinyAsrException.InvalidInput("sampleRate must be > 0")
    if (config.audioConfig.chunkMillis <= 0) throw TinyAsrException.InvalidInput("chunkMillis must be > 0")
}
