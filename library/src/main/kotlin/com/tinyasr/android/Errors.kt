package com.tinyasr.android

/** Typed errors of the tinyasr-android library. Every error carries a stable [code]. */
sealed class TinyAsrException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    abstract val code: String

    class NativeLoad(message: String, cause: Throwable? = null) : TinyAsrException(message, cause) {
        override val code: String get() = "NATIVE_LOAD"
    }

    class UnsupportedAbi(val abis: List<String>) :
        TinyAsrException("Unsupported device ABI: ${abis.joinToString()}") {
        override val code: String get() = "UNSUPPORTED_ABI"
    }

    class UnsupportedLanguage(val languageCode: String) :
        TinyAsrException("Unsupported language: $languageCode") {
        override val code: String get() = "UNSUPPORTED_LANGUAGE"
    }

    /** One installed model pack that can recognize the requested language (for ambiguity resolution). */
    data class ModelCandidate(val packId: String, val languageCode: String, val displayName: String)

    /** Several installed packs can recognize the requested language; choose one with `packId`/`selectPack`. */
    class AmbiguousModel(
        val languageCode: String,
        val candidates: List<ModelCandidate>,
    ) : TinyAsrException(
        "Language '$languageCode' matches multiple installed model packs: " +
            candidates.joinToString { "${it.packId} (${it.languageCode})" } +
            ". Choose one with packId / selectPack()."
    ) {
        override val code: String get() = "AMBIGUOUS_MODEL"
    }

    class UnsupportedDetectedLanguage(val detectedCode: String, val confidence: Float) :
        TinyAsrException("Detected language '$detectedCode' has no ASR model") {
        override val code: String get() = "UNSUPPORTED_DETECTED_LANGUAGE"
    }

    class NoSpeechDetected : TinyAsrException("No speech detected in the audio") {
        override val code: String get() = "NO_SPEECH"
    }

    class ModelMissing(val assetId: String) :
        TinyAsrException("Model asset not installed and network is disabled: $assetId") {
        override val code: String get() = "MODEL_MISSING"
    }

    class ModelDownload(val assetId: String, message: String, cause: Throwable? = null) :
        TinyAsrException("Download failed for $assetId: $message", cause) {
        override val code: String get() = "MODEL_DOWNLOAD"
    }

    class CorruptAsset(val assetId: String, val reason: String) :
        TinyAsrException("Corrupt asset $assetId: $reason") {
        override val code: String get() = "CORRUPT_ASSET"
    }

    class ModelIncompatible(val reason: String) :
        TinyAsrException("Model incompatible: $reason") {
        override val code: String get() = "MODEL_INCOMPATIBLE"
    }

    class AudioDecode(message: String, cause: Throwable? = null) : TinyAsrException(message, cause) {
        override val code: String get() = "AUDIO_DECODE"
    }

    class InvalidInput(message: String) : TinyAsrException(message) {
        override val code: String get() = "INVALID_INPUT"
    }

    class PermissionRequired(val permission: String = "android.permission.RECORD_AUDIO") :
        TinyAsrException("Permission required: $permission") {
        override val code: String get() = "PERMISSION_REQUIRED"
    }

    class InsufficientStorage(val requiredBytes: Long, val availableBytes: Long) :
        TinyAsrException("Insufficient storage: need $requiredBytes bytes, available $availableBytes") {
        override val code: String get() = "INSUFFICIENT_STORAGE"
    }

    class Inference(message: String) : TinyAsrException(message) {
        override val code: String get() = "INFERENCE"
    }

    class EngineClosed : TinyAsrException("TinyAsr engine is closed") {
        override val code: String get() = "ENGINE_CLOSED"
    }

    class Busy(val operation: String) : TinyAsrException("Engine is busy: $operation") {
        override val code: String get() = "BUSY"
    }
}
