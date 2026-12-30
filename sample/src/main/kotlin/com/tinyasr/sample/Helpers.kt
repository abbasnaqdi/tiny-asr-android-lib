package com.tinyasr.sample

import com.tinyasr.android.TinyAsrException
import androidx.compose.ui.text.style.TextDirection

/** Bidi direction heuristic: any strong RTL letter (Arabic/Hebrew blocks) in the text wins. */
internal fun isRtlText(text: String): Boolean {
    for (c in text) {
        if (c.code in 0x0590..0x08FF || c.code in 0xFB1D..0xFEFF || c.code in 0x0750..0x077F) return true
        if (c in 'A'..'Z' || c in 'a'..'z' || c.code in 0x00C0..0x024F || c.code in 0x0370..0x04FF || c.code in 0x0900..0x0DFF || c.code in 0x3040..0x9FFF || c.code in 0xAC00..0xD7AF) return false
    }
    return false
}

internal fun textDirectionFor(text: String): TextDirection = if (isRtlText(text)) TextDirection.Rtl else TextDirection.Ltr

/** User-facing copy for typed TinyASR failures. */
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

internal fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format("%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format("%.1f MB", mb)
    return String.format("%.2f GB", mb / 1024.0)
}
