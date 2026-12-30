package com.tinyasr.android

import android.net.Uri
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.io.Closeable
import java.io.File
import java.io.InputStream

interface ListeningSession : Closeable {
    /** Single-consumer event stream; completes after [stop] or an error is emitted. */
    val events: Flow<AsrEvent>
    /** Resolved language (immediately for explicit; after detection for AUTO). */
    val language: StateFlow<LanguageInfo?>
    /** Graceful stop: flush the recognizer, emit final events and [AsrEvent.Completed], then complete. */
    suspend fun stop()
    /** Immediate stop: cancel processing and release native resources. Idempotent. */
    fun cancel()
    override fun close() = cancel()
}

interface TinyAsr : Closeable {
    val catalog: TinyAsrCatalog
    val modelManager: ModelManager
    val config: TinyAsrConfig
    val isPrepared: Boolean
    val preparedLanguage: LanguageInfo?

    suspend fun prepare(onProgress: (PrepareProgress) -> Unit = {})

    suspend fun transcribe(uri: Uri, options: TranscribeOptions = TranscribeOptions(), onProgress: (TranscriptionProgress) -> Unit = {}): TranscriptionResult
    suspend fun transcribe(file: File, options: TranscribeOptions = TranscribeOptions(), onProgress: (TranscriptionProgress) -> Unit = {}): TranscriptionResult
    suspend fun transcribe(input: InputStream, options: TranscribeOptions = TranscribeOptions(), onProgress: (TranscriptionProgress) -> Unit = {}): TranscriptionResult

    fun startListening(options: ListeningOptions = ListeningOptions()): ListeningSession

    override fun close()

    companion object
}
