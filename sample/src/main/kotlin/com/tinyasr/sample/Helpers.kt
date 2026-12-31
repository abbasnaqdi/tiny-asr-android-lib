package com.tinyasr.sample

import android.content.Context
import androidx.compose.ui.text.style.TextDirection
import com.tinyasr.android.TinyAsrException

/** Bidi direction heuristic: any strong RTL letter (Arabic/Hebrew blocks) in the text wins. */
internal fun isRtlText(text: String): Boolean {
    for (c in text) {
        if (c.code in 0x0590..0x08FF || c.code in 0xFB1D..0xFEFF || c.code in 0x0750..0x077F) return true
        if (c in 'A'..'Z' || c in 'a'..'z' || c.code in 0x00C0..0x024F || c.code in 0x0370..0x04FF || c.code in 0x0900..0x0DFF || c.code in 0x3040..0x9FFF || c.code in 0xAC00..0xD7AF) return false
    }
    return false
}

internal fun textDirectionFor(text: String): TextDirection = if (isRtlText(text)) TextDirection.Rtl else TextDirection.Ltr

/** User-facing copy for typed TinyASR failures (English fallback for non-Android callers/tests). */
internal fun friendlyErrorMessage(e: TinyAsrException): String = when (e) {
    is TinyAsrException.NativeLoad -> "The speech engine could not be loaded on this device."
    is TinyAsrException.UnsupportedAbi -> "This device's CPU architecture is not supported."
    is TinyAsrException.UnsupportedLanguage -> "That language is not available (${e.languageCode})."
    is TinyAsrException.UnsupportedDetectedLanguage -> "Detected language \"${e.detectedCode}\" has no recognition model yet."
    is TinyAsrException.AmbiguousModel -> "Multiple installed models match ${e.languageCode} (${e.candidates.joinToString { it.packId }}). Choose one in settings."
    is TinyAsrException.NoSpeechDetected -> "No speech was found. Try speaking a little longer or choose another recording."
    is TinyAsrException.ModelMissing -> "The model for this language is not installed."
    is TinyAsrException.ModelDownload -> "Download failed. Check your connection and try again."
    is TinyAsrException.CorruptAsset -> "A model file was damaged and has been removed. Please try again."
    is TinyAsrException.ModelIncompatible -> "The installed model is not compatible with this version."
    is TinyAsrException.AudioDecode -> "This audio file could not be decoded on this device."
    is TinyAsrException.InvalidInput -> e.message ?: "The input is not valid."
    is TinyAsrException.PermissionRequired -> "Microphone permission is needed to record."
    is TinyAsrException.InsufficientStorage -> "Not enough free storage to download the model."
    is TinyAsrException.Inference -> "Recognition failed: ${e.message ?: "unknown error"}"
    is TinyAsrException.EngineClosed -> "The engine is closed."
    is TinyAsrException.Busy -> "Another transcription is still running."
}

/** Localized copy for typed TinyASR failures using the app's current interface language context. */
internal fun friendlyErrorMessage(context: Context, e: TinyAsrException): String = when (e) {
    is TinyAsrException.NativeLoad -> context.getString(R.string.error_native_load)
    is TinyAsrException.UnsupportedAbi -> context.getString(R.string.error_unsupported_abi)
    is TinyAsrException.UnsupportedLanguage -> context.getString(R.string.error_unsupported_language, e.languageCode)
    is TinyAsrException.UnsupportedDetectedLanguage -> context.getString(R.string.error_unsupported_detected, e.detectedCode)
    is TinyAsrException.AmbiguousModel -> context.getString(R.string.error_ambiguous_model, e.languageCode, e.candidates.joinToString { it.packId })
    is TinyAsrException.NoSpeechDetected -> context.getString(R.string.error_no_speech)
    is TinyAsrException.ModelMissing -> context.getString(R.string.error_model_missing)
    is TinyAsrException.ModelDownload -> context.getString(R.string.error_download)
    is TinyAsrException.CorruptAsset -> context.getString(R.string.error_corrupt)
    is TinyAsrException.ModelIncompatible -> context.getString(R.string.error_incompatible)
    is TinyAsrException.AudioDecode -> context.getString(R.string.error_audio_decode)
    is TinyAsrException.InvalidInput -> e.message ?: context.getString(R.string.error_invalid_input_generic)
    is TinyAsrException.PermissionRequired -> context.getString(R.string.error_permission)
    is TinyAsrException.InsufficientStorage -> context.getString(R.string.error_storage)
    is TinyAsrException.Inference -> context.getString(R.string.error_inference, e.message ?: "unknown error")
    is TinyAsrException.EngineClosed -> context.getString(R.string.error_closed)
    is TinyAsrException.Busy -> context.getString(R.string.error_busy)
}

internal fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format("%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format("%.1f MB", mb)
    return String.format("%.2f GB", mb / 1024.0)
}
