package com.tinyasr.android

/** A recognized word with times in seconds from the start of the audio. `join` = written without a space before it. */
data class TranscriptionWord(
    val text: String,
    val startSeconds: Float,
    val endSeconds: Float,
    val join: Boolean,
)

/** One decoded piece (sentence / bounded piece) with its words and assembled text. */
data class TranscriptionSegment(
    val words: List<TranscriptionWord>,
    val text: String,
)

data class TranscriptionResult(
    val text: String,
    val words: List<TranscriptionWord>,
    val segments: List<TranscriptionSegment>,
    val language: LanguageInfo,
    val durationSeconds: Float,
    val detectedLanguageConfidence: Float?,
)

data class TranscriptionProgress(
    val fraction: Float,
    val positionSeconds: Float,
    val durationSeconds: Float,
)
