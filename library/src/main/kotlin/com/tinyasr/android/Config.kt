package com.tinyasr.android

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

data class TranscribeOptions(
    val language: Language? = null,
    val beamWidth: Int? = null,
    val contextHints: ContextHints? = null,
    val paragraphing: Boolean? = null,
)

data class ListeningOptions(
    val language: Language? = null,
    val beamWidth: Int? = null,
    val lowCpuMode: Boolean? = null,
    val paragraphing: Boolean? = null,
    val audioConfig: AudioConfig? = null,
    val contextHints: ContextHints? = null,
    val stopOnSilence: Boolean = false,
)

/**
 * Engine configuration. Model files are supplied by the host application via [modelSource] (or
 * directly through [models] for the initial language); the library itself performs no network,
 * downloading or model-storage management.
 */
data class TinyAsrConfig(
    val language: Language = Language.AUTO,
    /** App-provided source of local model files for explicit languages, switches and AUTO detection. */
    val modelSource: ModelSource? = null,
    /** Optional direct files for the initial [language] (takes precedence over [modelSource]). */
    val models: ModelFiles? = null,
    /** Full-context beam width: 0 = upstream default (4), 1 = greedy. Overrides [recognitionMode]. */
    val beamWidth: Int = 0,
    val lowCpuMode: Boolean = false,
    /** Use the optional `tinypar` paragraph model when the model files provide it. */
    val paragraphing: Boolean = true,
    val threads: Threading = Threading.Auto,
    val contextHints: ContextHints = ContextHints(),
    val audioConfig: AudioConfig = AudioConfig(),
    val powerMode: PowerMode = PowerMode.Automatic,
    val recognitionMode: RecognitionMode = RecognitionMode.Balanced,
)

internal fun validateTranscribeOptions(options: TranscribeOptions) {
    options.beamWidth?.let { if (it !in 0..8) throw TinyAsrException.InvalidInput("beamWidth must be in 0..8") }
}

internal fun validateListeningOptions(options: ListeningOptions) {
    options.beamWidth?.let { if (it !in 0..8) throw TinyAsrException.InvalidInput("beamWidth must be in 0..8") }
    val audio = options.audioConfig
    if (audio != null) {
        if (audio.channel != 1) throw TinyAsrException.InvalidInput("Only mono capture is supported (channel = 1)")
        if (audio.sampleRate !in 8_000..192_000) throw TinyAsrException.InvalidInput("sampleRate must be in 8000..192000")
        if (audio.chunkMillis !in 1..2_000) throw TinyAsrException.InvalidInput("chunkMillis must be in 1..2000")
    }
}

internal fun validateConfig(config: TinyAsrConfig) {
    if (config.beamWidth < 0) throw TinyAsrException.InvalidInput("beamWidth must be >= 0 (0 = default)")
    val t = config.threads
    if (t is Threading.Fixed && t.threads < 1) throw TinyAsrException.InvalidInput("threads must be >= 1")
    if (config.audioConfig.channel != 1) throw TinyAsrException.InvalidInput("Only mono capture is supported (channel = 1)")
    if (config.audioConfig.sampleRate <= 0) throw TinyAsrException.InvalidInput("sampleRate must be > 0")
    if (config.audioConfig.chunkMillis <= 0) throw TinyAsrException.InvalidInput("chunkMillis must be > 0")
    if (config.modelSource == null && config.models == null) {
        throw TinyAsrException.InvalidInput("Provide TinyAsrConfig.modelSource or TinyAsrConfig.models")
    }
}
