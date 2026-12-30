package com.tinyasr.android

import android.net.Uri
import kotlinx.coroutines.coroutineScope
import java.io.File
import java.io.InputStream

/** File transcription with an explicit per-call language: `asr.transcribe(uri, Language.PERSIAN)`. */
suspend fun TinyAsr.transcribe(uri: Uri, language: Language, onProgress: (TranscriptionProgress) -> Unit = {}): TranscriptionResult =
    transcribe(uri, TranscribeOptions(language = language), onProgress)

suspend fun TinyAsr.transcribe(file: File, language: Language, onProgress: (TranscriptionProgress) -> Unit = {}): TranscriptionResult =
    transcribe(file, TranscribeOptions(language = language), onProgress)

suspend fun TinyAsr.transcribe(input: InputStream, language: Language, onProgress: (TranscriptionProgress) -> Unit = {}): TranscriptionResult =
    transcribe(input, TranscribeOptions(language = language), onProgress)

/** Starts listening with an explicit language. */
fun TinyAsr.startListening(language: Language): ListeningSession = startListening(ListeningOptions(language = language))

/**
 * Collects a live session until it completes and returns the final result, throwing
 * [TinyAsrException] if the session reports an error. Call [ListeningSession.stop] (or cancel)
 * from another coroutine when using a microphone.
 */
suspend fun ListeningSession.awaitResult(onPartial: suspend (String) -> Unit = {}): TranscriptionResult = coroutineScope {
    var result: TranscriptionResult? = null
    events.collect { event ->
        when (event) {
            is AsrEvent.Partial -> onPartial(event.text)
            is AsrEvent.Completed -> result = event.result
            is AsrEvent.Error -> throw event.error
            else -> Unit
        }
    }
    result ?: throw TinyAsrException.Inference("Live session ended without a result")
}
