package com.tinyasr.android.internal

import com.tinyasr.android.AsrEvent
import com.tinyasr.android.Language
import com.tinyasr.android.LanguageInfo
import com.tinyasr.android.PrepareProgress
import com.tinyasr.android.ListeningSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicBoolean

internal class LiveSessionImpl(
    private val scope: CoroutineScope,
    private val job: Job,
    private val pipeline: LivePipeline,
) : ListeningSession {
    override val events: Flow<AsrEvent> = pipeline.events
    override val language: StateFlow<LanguageInfo?> = pipeline.language
    private val cancelDone = AtomicBoolean(false)

    override suspend fun stop() {
        pipeline.stopRequested.set(true)
        job.join()
    }

    override suspend fun switchLanguage(language: Language, onProgress: (PrepareProgress) -> Unit): LanguageInfo? =
        pipeline.requestSwitch(language, onProgress)

    override fun cancel() {
        if (cancelDone.compareAndSet(false, true)) {
            pipeline.abort()
            scope.cancel()
            pipeline.closeEvents()
            // The engine clears its live-session slot from job.invokeOnCompletion only, after the
            // pipeline has released its native session/resampler handles.
        }
    }

    suspend fun awaitClosed() { job.join() }
}
