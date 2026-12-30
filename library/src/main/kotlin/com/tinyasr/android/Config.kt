package com.tinyasr.android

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

data class AudioConfig(
    val sampleRate: Int = 16_000,
    val channel: Int = 1,
    val chunkMillis: Int = 20,
    val audioSource: AudioSource = AudioSource.AUTO,
)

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
)

/** Mutable builder used by the `TinyAsr.create(context) { ... }` DSL. */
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

    fun build(): TinyAsrConfig = TinyAsrConfig(
        language = language, packId = packId, beamWidth = beamWidth, lowCpuMode = lowCpuMode,
        paragraphing = paragraphing, threads = threads, modelDirectory = modelDirectory,
        downloadBaseUrl = downloadBaseUrl, contextHints = contextHints, networkAllowed = networkAllowed,
        audioConfig = audioConfig,
    )
}

internal fun validateConfig(config: TinyAsrConfig) {
    if (config.beamWidth < 0) throw TinyAsrException.InvalidInput("beamWidth must be >= 0 (0 = default)")
    val t = config.threads
    if (t is Threading.Fixed && t.threads < 1) throw TinyAsrException.InvalidInput("threads must be >= 1")
    if (config.audioConfig.channel != 1) throw TinyAsrException.InvalidInput("Only mono capture is supported (channel = 1)")
    if (config.audioConfig.sampleRate <= 0) throw TinyAsrException.InvalidInput("sampleRate must be > 0")
    if (config.audioConfig.chunkMillis <= 0) throw TinyAsrException.InvalidInput("chunkMillis must be > 0")
    if (config.paragraphing && config.packId != null) {
        // allowed: pack selection is validated at resolve time
    }
}
