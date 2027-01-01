package com.tinyasr.sample.domain

import android.net.Uri
import com.tinyasr.android.AsrEvent
import com.tinyasr.android.Language
import com.tinyasr.android.LanguageInfo
import com.tinyasr.android.ListeningOptions
import com.tinyasr.android.ListeningSession
import com.tinyasr.android.PrepareProgress
import com.tinyasr.android.TinyAsr
import com.tinyasr.android.TranscribeOptions
import com.tinyasr.android.TranscriptionProgress
import com.tinyasr.android.TranscriptionResult
import java.io.Closeable
import java.io.File

sealed interface AudioSource {
    data class LocalFile(val file: File) : AudioSource
    data class Content(val uri: Uri) : AudioSource
}

/** Thin app-side boundary over [TinyAsr] so the presentation controller is testable with fakes. */
interface AsrEngine : Closeable {
    val isPrepared: Boolean
    val preparedLanguage: LanguageInfo?
    val currentLanguage: Language
    suspend fun prepare(onProgress: (PrepareProgress) -> Unit = {})
    suspend fun switchLanguage(language: Language, onProgress: (PrepareProgress) -> Unit = {}): LanguageInfo?
    suspend fun transcribe(
        source: AudioSource,
        options: TranscribeOptions = TranscribeOptions(),
        onProgress: (TranscriptionProgress) -> Unit = {},
    ): TranscriptionResult
    fun startListening(options: ListeningOptions = ListeningOptions()): ListeningSession
    suspend fun unload()
    /** Waits for a cancelled live session to finish native teardown before reusing/switching models. */
    suspend fun awaitSessionClosed() {}
}

class TinyAsrEngineAdapter(private val engine: TinyAsr) : AsrEngine {
    override val isPrepared: Boolean get() = engine.isPrepared
    override val preparedLanguage: LanguageInfo? get() = engine.preparedLanguage
    override val currentLanguage: Language get() = engine.currentLanguage
    override suspend fun prepare(onProgress: (PrepareProgress) -> Unit) = engine.prepare(onProgress)
    override suspend fun switchLanguage(language: Language, onProgress: (PrepareProgress) -> Unit): LanguageInfo? =
        engine.switchLanguage(language, onProgress)
    override suspend fun transcribe(
        source: AudioSource,
        options: TranscribeOptions,
        onProgress: (TranscriptionProgress) -> Unit,
    ): TranscriptionResult = when (source) {
        is AudioSource.LocalFile -> engine.transcribe(source.file, options, onProgress)
        is AudioSource.Content -> engine.transcribe(source.uri, options, onProgress)
    }
    override fun startListening(options: ListeningOptions): ListeningSession = engine.startListening(options)
    override suspend fun unload() = engine.unload()
    override suspend fun awaitSessionClosed() = engine.awaitLiveSessionClosed()
    override fun close() = engine.close()
}
