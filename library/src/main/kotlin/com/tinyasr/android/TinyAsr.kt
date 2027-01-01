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
    /**
     * Switches the running live session to another explicit language: flushes the current session (final
     * Commit), asks the app's [ModelSource] for local files, loads/switches the model, starts a new native
     * session and emits [AsrEvent.LanguageChanged]; audio keeps flowing while preparing.
     */
    suspend fun switchLanguage(language: Language, onProgress: (PrepareProgress) -> Unit = {}): LanguageInfo?
    /** Immediate stop: cancel processing and release native resources. Idempotent. */
    fun cancel()
    override fun close() = cancel()
}

interface TinyAsr : Closeable {
    /** Immutable language/model metadata catalog shipped with the library (no I/O). */
    val catalog: TinyAsrCatalog
    val config: TinyAsrConfig
    val isPrepared: Boolean
    val preparedLanguage: LanguageInfo?
    /** Currently active language (initially [TinyAsrConfig.language], changed by [switchLanguage]). */
    val currentLanguage: Language

    suspend fun prepare(onProgress: (PrepareProgress) -> Unit = {})

    /**
     * Changes the active language/model while the engine is open: for a live session delegates the switch
     * to it; otherwise asks the app's [ModelSource]/[TinyAsrConfig.models] for local files, loads them
     * and marks the engine prepared. [Language.AUTO] prepares TinyLID.
     */
    suspend fun switchLanguage(language: Language, onProgress: (PrepareProgress) -> Unit = {}): LanguageInfo?

    /** Frees loaded native models/LID while keeping the engine open; the next prepare/transcribe/live call reloads them. */
    suspend fun unload()

    suspend fun transcribe(uri: Uri, options: TranscribeOptions = TranscribeOptions(), onProgress: (TranscriptionProgress) -> Unit = {}): TranscriptionResult
    suspend fun transcribe(file: File, options: TranscribeOptions = TranscribeOptions(), onProgress: (TranscriptionProgress) -> Unit = {}): TranscriptionResult
    suspend fun transcribe(input: InputStream, options: TranscribeOptions = TranscribeOptions(), onProgress: (TranscriptionProgress) -> Unit = {}): TranscriptionResult

    fun startListening(options: ListeningOptions = ListeningOptions()): ListeningSession

    /**
     * Waits for any cancelled/stopping live session to finish releasing its native session/resampler
     * handles. Call this after [ListeningSession.cancel] before unloading/removing models or starting
     * a new session on the same engine.
     */
    suspend fun awaitLiveSessionClosed() {}

    override fun close()

    companion object
}
