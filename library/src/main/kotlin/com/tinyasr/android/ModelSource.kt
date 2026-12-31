package com.tinyasr.android

import java.io.File

/**
 * Local TinyASR runtime files for one request. The library never downloads or stores models; the
 * host application (or a library bundle/helper) provides already-local files.
 *
 * - For an explicit language: [asr] + [vad] (+ optional [paragraph] for `tinypar`).
 * - For [Language.AUTO]: [detector] (`tinylid.bin`) + [vad]; the target language files are requested
 *   later with `resolve(detectedLanguage)`.
 */
data class ModelFiles(
    /** Catalog pack id (used for diagnostics/caching by the caller; e.g. `"fa"`, `"en-ru-uk"`). */
    val packId: String,
    /** Voice activity model (`silero_vad.onnx`). */
    val vad: File,
    /** ASR model for the requested language (`*.tzf`); null only for an AUTO detector request. */
    val asr: File? = null,
    /** Optional paragraph model (`tinypar.tpar`). */
    val paragraph: File? = null,
    /** Spoken-language detector (`tinylid.bin`) for [Language.AUTO] requests. */
    val detector: File? = null,
)

/**
 * Application-supplied source of local model files. Implementations own downloading, storage,
 * integrity checks, bundled-asset extraction and ambiguity resolution; the library only asks for
 * local files for a language. Returning `null` means the model is unavailable.
 */
interface ModelSource {
    suspend fun resolve(language: Language): ModelFiles?
}
