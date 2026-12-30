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
    val boost: Float = 0f,
)

enum class AudioSource { AUTO, VOICE_RECOGNITION, MIC }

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

data class AudioConfig(
    val sampleRate: Int = 16_000,
    val channel: Int = 1,
    val chunkMillis: Int = 20,
    val audioSource: AudioSource = AudioSource.AUTO,
)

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
    val packId: String? = null,
    val beamWidth: Int = 0,
    val lowCpuMode: Boolean = false,
    val paragraphing: Boolean = true,
    val threads: Threading = Threading.Auto,
    val modelDirectory: File? = null,
    val downloadBaseUrl: String? = null,
    val contextHints: ContextHints = ContextHints(),
    val networkAllowed: Boolean = true,
    val audioConfig: AudioConfig = AudioConfig(),
    val powerMode: PowerMode = PowerMode.Automatic,
    val ambiguityPolicy: AmbiguityPolicy = AmbiguityPolicy.Error,
    /**
     * Local runtime model files supplied by the caller, keyed by asset id (`"fa"`, `"en-fa"`, `"vad"`,
     * `"tinylid"`, `"tinypar"`). Values may be uncompressed runtime files (`.tzf`, `silero_vad.onnx`, …)
     * or official `.gz` distribution files (verified against the catalog SHA-256 and installed).
     */
    val modelFiles: Map<String, File> = emptyMap(),
)

/** Mutable builder for the idiomatic `TinyAsr.create(context) { … }` DSL. */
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
    val modelFiles: MutableMap<String, File> = LinkedHashMap()

    /** `recognition { beam = 4; paragraphing = true }` */
    fun recognition(block: RecognitionConfigBuilder.() -> Unit) {
        RecognitionConfigBuilder().apply(block).applyTo(this)
    }

    /** `models { directory = …; offline = true; model("fa", file) }` */
    fun models(block: ModelsConfigBuilder.() -> Unit) {
        ModelsConfigBuilder(this).apply(block)
    }

    /** `hints { title = "Family chat"; phrase("TinyASR") }` */
    fun hints(block: ContextHintsBuilder.() -> Unit) {
        contextHints = ContextHintsBuilder().apply(block).build(contextHints)
    }

    /** `live { lowCpu = true; threads = Threading.Auto; powerMode = PowerMode.LowPower; audio { chunkMillis = 20 } }` */
    fun live(block: LiveConfigBuilder.() -> Unit) {
        LiveConfigBuilder(config = audioConfig).apply(block).applyTo(this)
    }

    /** `models { ambiguityPolicy = AmbiguityPolicy.Error }` is also available via [ModelsConfigBuilder]. */
    fun power(block: PowerConfigBuilder.() -> Unit) {
        PowerConfigBuilder(this).apply(block)
    }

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
        modelFiles = modelFiles.toMap(),
    )
}

class PowerConfigBuilder(private val config: TinyAsrConfigBuilder) {
    var mode: PowerMode
        get() = config.powerMode
        set(value) { config.powerMode = value }
}

class RecognitionConfigBuilder {
    /** 0 = upstream default (4), 1 = greedy. */
    var beam: Int = 0
    var paragraphing: Boolean = true

    internal fun applyTo(b: TinyAsrConfigBuilder) {
        b.beamWidth = beam
        b.paragraphing = paragraphing
    }
}

class ModelsConfigBuilder(private val config: TinyAsrConfigBuilder) {
    var directory: File?
        get() = config.modelDirectory
        set(value) { config.modelDirectory = value }

    var baseUrl: String?
        get() = config.downloadBaseUrl
        set(value) { config.downloadBaseUrl = value }

    var offline: Boolean
        get() = !config.networkAllowed
        set(value) { config.networkAllowed = !value }

    var online: Boolean
        get() = config.networkAllowed
        set(value) { config.networkAllowed = value }

    var ambiguityPolicy: AmbiguityPolicy
        get() = config.ambiguityPolicy
        set(value) { config.ambiguityPolicy = value }

    fun model(assetId: String, file: File) { config.model(assetId, file) }
    fun model(file: File) { config.model(file) }
}

class ContextHintsBuilder {
    var title: String? = null
    var description: String? = null
    var caption: String? = null
    var boost: Float = 0f
    private val phrases = mutableListOf<String>()

    fun phrase(text: String) { phrases.add(text) }
    fun phrases(vararg texts: String) { phrases.addAll(texts) }

    internal fun build(base: ContextHints): ContextHints = ContextHints(
        title = title ?: base.title,
        description = description ?: base.description,
        caption = caption ?: base.caption,
        phrases = base.phrases + phrases,
        boost = boost,
    )
}

class AudioConfigBuilder {
    var sampleRate: Int = 16_000
    var chunkMillis: Int = 20
    var source: AudioSource = AudioSource.AUTO

    internal fun build(): AudioConfig = AudioConfig(sampleRate = sampleRate, channel = 1, chunkMillis = chunkMillis, audioSource = source)
}

class LiveConfigBuilder(private val config: AudioConfig) {
    var lowCpu: Boolean = false
    var threads: Threading = Threading.Auto
    var powerMode: PowerMode = PowerMode.Automatic
    private var audioOverride: AudioConfig? = null
    private val audioBuilder = AudioConfigBuilder().apply {
        sampleRate = config.sampleRate; chunkMillis = config.chunkMillis; source = config.audioSource
    }

    fun audio(block: AudioConfigBuilder.() -> Unit) {
        audioBuilder.apply(block)
        audioOverride = audioBuilder.build()
    }

    internal fun applyTo(b: TinyAsrConfigBuilder) {
        b.lowCpuMode = lowCpu
        b.threads = threads
        b.audioConfig = audioOverride ?: config
        if (powerMode != PowerMode.Automatic) b.powerMode = powerMode
    }
}

internal fun validateConfig(config: TinyAsrConfig) {
    if (config.beamWidth < 0) throw TinyAsrException.InvalidInput("beam must be >= 0 (0 = default)")
    val t = config.threads
    if (t is Threading.Fixed && t.threads < 1) throw TinyAsrException.InvalidInput("threads must be >= 1")
    if (config.audioConfig.channel != 1) throw TinyAsrException.InvalidInput("Only mono capture is supported (channel = 1)")
    if (config.audioConfig.sampleRate <= 0) throw TinyAsrException.InvalidInput("sampleRate must be > 0")
    if (config.audioConfig.chunkMillis <= 0) throw TinyAsrException.InvalidInput("chunkMillis must be > 0")
}
