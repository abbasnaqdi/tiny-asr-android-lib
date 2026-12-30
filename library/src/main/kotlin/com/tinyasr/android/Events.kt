package com.tinyasr.android

sealed interface PrepareProgress {
    data class Downloading(val assetId: String, val bytesDownloaded: Long, val totalBytes: Long, val fraction: Float) : PrepareProgress
    data class Loading(val language: LanguageInfo?) : PrepareProgress
    data class Ready(val language: LanguageInfo?) : PrepareProgress
}

sealed interface AsrEvent {
    data class LanguageDetected(val language: LanguageInfo, val confidence: Float) : AsrEvent
    data class ModelPreparing(val language: LanguageInfo, val progress: PrepareProgress? = null) : AsrEvent
    /** The live session switched to another language (previous session was flushed with a final Commit). */
    data class LanguageChanged(val language: LanguageInfo) : AsrEvent
    data class Partial(
        val open: List<TranscriptionWord>,
        val tail: List<TranscriptionWord>,
        val openText: String,
        val tailText: String,
        val text: String,
    ) : AsrEvent
    data class Commit(val words: List<TranscriptionWord>, val text: String) : AsrEvent
    data class Replace(val words: List<TranscriptionWord>, val text: String) : AsrEvent
    data class EndOfTurn(val atSeconds: Float, val probability: Float) : AsrEvent
    data class Completed(val result: TranscriptionResult) : AsrEvent
    data class Error(val error: TinyAsrException) : AsrEvent
}
