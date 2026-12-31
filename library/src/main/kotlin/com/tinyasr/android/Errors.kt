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

    class UnsupportedDetectedLanguage(val detectedCode: String, val confidence: Float) :
        TinyAsrException("Detected language '$detectedCode' has no ASR model") {
        override val code: String get() = "UNSUPPORTED_DETECTED_LANGUAGE"
    }

    class NoSpeechDetected : TinyAsrException("No speech detected in the audio") {
        override val code: String get() = "NO_SPEECH"
    }

    class ModelMissing(val assetId: String) :
        TinyAsrException("Model files were not provided for: $assetId") {
        override val code: String get() = "MODEL_MISSING"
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
