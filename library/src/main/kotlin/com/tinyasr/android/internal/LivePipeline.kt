package com.tinyasr.android.internal

import com.tinyasr.android.AsrEvent
import com.tinyasr.android.AudioConfig
import com.tinyasr.android.ContextHints
import com.tinyasr.android.Language
import com.tinyasr.android.LanguageInfo
import com.tinyasr.android.ListeningOptions
import com.tinyasr.android.PrepareProgress
import com.tinyasr.android.ResolvedLanguage
import com.tinyasr.android.TinyAsrConfig
import com.tinyasr.android.TinyAsrException
import com.tinyasr.android.TranscriptionResult
import com.tinyasr.android.TranscriptionSegment
import com.tinyasr.android.TranscriptionWord
import com.tinyasr.android.internal.audio.AudioCapture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

/**
 * Live microphone pipeline:
 *  capture coroutine → bounded audio channel → (AUTO: progressive TinyLID on a bounded pre-roll)
 *  → native Session push → typed [AsrEvent]s on a bounded event channel.
 */
internal class LivePipeline(
    private val config: TinyAsrConfig,
    private val options: ListeningOptions,
    private val native: NativeBridge,
    private val worker: NativeWorker,
    private val ioDispatcher: CoroutineDispatcher,
    private val captureFactory: (AudioConfig) -> AudioCapture,
    private val audioConfig: AudioConfig,
    private val resolveExplicit: suspend (Language) -> ResolvedLanguage,
    private val resolveDetected: suspend (LidDetection) -> ResolvedLanguage,
    private val detectedLanguageInfo: (LidDetection) -> LanguageInfo? = { null },
    private val onActiveLanguage: (LanguageInfo) -> Unit = {},
    private val ensurePackLoaded: suspend (ResolvedLanguage, Boolean) -> Long,
    private val ensureLidLoaded: suspend () -> Long,
    private val lidDetect: suspend (FloatArray) -> LidDetection?,
    private val lidSpeechSeconds: suspend (FloatArray) -> Float,
    initialLanguage: LanguageInfo? = null,
) {
    private val eventChannel = Channel<AsrEvent>(Channel.BUFFERED)
    private val languageFlow = MutableStateFlow<LanguageInfo?>(initialLanguage)
    val events: Flow<AsrEvent> = eventChannel.receiveAsFlow()
    val language: StateFlow<LanguageInfo?> = languageFlow.asStateFlow()
    val stopRequested = AtomicBoolean(false)
    private val cancelRequested = AtomicBoolean(false)
    @Volatile private var capture: AudioCapture? = null

    private class SwitchRequest(
        val language: Language,
        val onProgress: (PrepareProgress) -> Unit,
        val reply: CompletableDeferred<Result<LanguageInfo?>>,
    )

    private val switchCommands = Channel<SwitchRequest>(16)
    private val finished = AtomicBoolean(false)

    suspend fun requestSwitch(language: Language, onProgress: (PrepareProgress) -> Unit): LanguageInfo? {
        if (stopRequested.get() || cancelRequested.get() || finished.get()) throw TinyAsrException.EngineClosed()
        val reply = CompletableDeferred<Result<LanguageInfo?>>()
        try {
            switchCommands.send(SwitchRequest(language, onProgress, reply))
        } catch (_: kotlinx.coroutines.channels.ClosedSendChannelException) {
            throw TinyAsrException.EngineClosed()
        }
        if (finished.get() || stopRequested.get() || cancelRequested.get()) {
            reply.complete(Result.failure(TinyAsrException.EngineClosed()))
        }
        return reply.await().getOrThrow()
    }

    private fun failPendingSwitches(cause: Throwable) {
        while (true) {
            val cmd = switchCommands.tryReceive().getOrNull() ?: break
            cmd.reply.complete(Result.failure(cause))
        }
    }

    fun abort() {
        cancelRequested.set(true)
        stopRequested.set(true)
        try { capture?.close() } catch (_: Throwable) { }
    }

    fun closeEvents() {
        // Discard any events still buffered so cancel() does not deliver events after cancellation.
        while (eventChannel.tryReceive().isSuccess) { }
        eventChannel.close()
    }

    private suspend fun sendError(e: TinyAsrException) {
        withContext(NonCancellable) {
            try { eventChannel.send(AsrEvent.Error(e)) } catch (_: Throwable) { }
        }
    }

    private inner class Run(
        private val channelAudio: Channel<FloatArray>,
        private val auto: Boolean,
        private val beam: Int,
        private val lowCpu: Boolean,
        private val paragraphing: Boolean,
        private val hints: ContextHints,
        private val explicit: ResolvedLanguage?,
    ) {
        var sessionHandle = 0L
        private var modelsHandle = 0L
        private var resamplerHandle = 0L
        var resolved: ResolvedLanguage? = explicit
        var detectedConfidence: Float? = null
        private val committedWords = ArrayList<TranscriptionWord>()
        private val commitGroups = ArrayList<List<TranscriptionWord>>()
        private var totalPushed = 0L
        private val preRoll = if (auto) FloatBuffer(MAX_PREROLL_SAMPLES) else null

        private suspend fun send(ev: AsrEvent) { eventChannel.send(ev) }

        suspend fun resample(samples: FloatArray, eof: Boolean): FloatArray {
            if (resamplerHandle == 0L) return if (eof) FloatArray(0) else samples
            return try {
                worker.run { native.resamplerProcess(resamplerHandle, samples, 0, samples.size, eof) }
            } catch (e: NativeFailure) {
                throw TinyAsrException.AudioDecode("Resampling failed: ${e.detail}")
            }
        }

        suspend fun openResampler(sourceRate: Int) {
            if (sourceRate == 16_000) return
            var created = 0L
            try {
                val h = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    worker.run { val x = native.resamplerNew(sourceRate); created = x; x }
                }
                try { currentCoroutineContext().ensureActive() } catch (e: kotlinx.coroutines.CancellationException) {
                    if (created != 0L) { val c = created; created = 0L; worker.submit { native.resamplerFree(c) } }
                    throw e
                }
                resamplerHandle = h
            } catch (e: Throwable) {
                if (created != 0L) { val c = created; created = 0L; worker.submit { native.resamplerFree(c) } }
                if (e is NativeFailure) throw TinyAsrException.AudioDecode("Unsupported sample rate $sourceRate: ${e.detail}")
                throw e
            }
        }

        suspend fun createSession(modelsHandle: Long, langCode: String) {
            var created = 0L
            val oldSession = sessionHandle
            if (oldSession != 0L) {
                sessionHandle = 0L
                try { worker.call { native.sessionFree(oldSession) } } catch (_: Throwable) { }
            }
            try {
                sessionHandle = worker.run {
                    val h = native.sessionNew(modelsHandle, langCode, beam, lowCpu, hints)
                    created = h
                    h
                }
            } catch (e: Throwable) {
                if (created != 0L) worker.submit { native.sessionFree(created) }
                if (e is NativeFailure) {
                    val d = e.detail
                    throw if (d.contains("language")) TinyAsrException.UnsupportedLanguage(langCode) else TinyAsrException.Inference(d)
                }
                throw e
            }
        }

        private suspend fun handleEvents(json: String) {
            for (ev in NativeEventParser.parseEvents(json)) {
                when (ev) {
                    is NativeEvent.Commit -> {
                        committedWords.addAll(ev.words)
                        commitGroups.add(ev.words)
                        send(AsrEvent.Commit(ev.words, TextAssembler.textOf(committedWords)))
                    }
                    is NativeEvent.Replace -> {
                        committedWords.clear()
                        committedWords.addAll(ev.words)
                        commitGroups.clear()
                        if (ev.words.isNotEmpty()) commitGroups.add(ev.words)
                        send(AsrEvent.Replace(ev.words, TextAssembler.textOf(committedWords)))
                    }
                    is NativeEvent.Partial -> {
                        val openText = TextAssembler.textOf(ev.open)
                        val tailText = TextAssembler.textOf(ev.tail)
                        var full = openText
                        for (w in ev.tail) full = TextAssembler.appendWord(full, w)
                        send(AsrEvent.Partial(ev.open, ev.tail, openText, tailText, full))
                    }
                    is NativeEvent.Eou -> send(AsrEvent.EndOfTurn(ev.atSeconds, ev.probability))
                }
            }
        }

        suspend fun pushPcm(pcm: FloatArray) {
            if (pcm.isEmpty()) return
            totalPushed += pcm.size
            val json = try {
                worker.run { native.sessionPush(sessionHandle, pcm, 0, pcm.size) }
            } catch (e: NativeFailure) {
                throw TinyAsrException.Inference(e.detail)
            }
            handleEvents(json)
        }

        suspend fun finishAndComplete() {
            val json = try {
                worker.run { native.sessionFinish(sessionHandle) }
            } catch (e: NativeFailure) {
                throw TinyAsrException.Inference(e.detail)
            }
            handleEvents(json)
            val r = resolved ?: throw TinyAsrException.NoSpeechDetected()
            val segments = commitGroups.map { TranscriptionSegment(it, TextAssembler.textOf(it)) }
            val result = TranscriptionResult(
                text = TextAssembler.textOf(committedWords),
                words = committedWords.toList(),
                segments = segments,
                language = r.language,
                durationSeconds = totalPushed / 16_000f,
                detectedLanguageConfidence = detectedConfidence,
            )
            send(AsrEvent.Completed(result))
        }

        /**
         * Resolves the detected language, downloads/loads the pack (emitting ModelPreparing progress)
         * while continuing to consume audio into a bounded overflow buffer, then creates the native
         * session and pushes pre-roll audio in order.
         */
        suspend fun lockAndPrepare(det: LidDetection, snapshot: FloatArray, confidence: Float, remainder: FloatArray?, drain: Boolean) {
            // Announce the detected language and download phase BEFORE resolving files so apps can
            // surface download progress and allow cancellation while the pack is fetched.
            val infoHint = detectedLanguageInfo(det)
            if (infoHint != null) {
                languageFlow.value = infoHint
                send(AsrEvent.LanguageDetected(infoHint, confidence))
                eventChannel.trySend(AsrEvent.ModelPreparing(infoHint, PrepareProgress.Loading(infoHint)))
            }
            val res = resolveDetected(det)
            resolved = res
            detectedConfidence = confidence
            onActiveLanguage(res.language)
            if (infoHint == null) {
                languageFlow.value = res.language
                send(AsrEvent.LanguageDetected(res.language, confidence))
                eventChannel.trySend(AsrEvent.ModelPreparing(res.language, PrepareProgress.Loading(res.language)))
            } else if (infoHint.code != res.language.code) {
                languageFlow.value = res.language
                send(AsrEvent.LanguageDetected(res.language, confidence))
                eventChannel.trySend(AsrEvent.ModelPreparing(res.language, PrepareProgress.Loading(res.language)))
            }
            val overflow = FloatBuffer(MAX_PREROLL_SAMPLES)
            val models: Long
            if (drain) {
                coroutineScope {
                    val loadDeferred = async { ensurePackLoaded(res, paragraphing) }
                    while (!loadDeferred.isCompleted) {
                        val item = withTimeoutOrNull(10) { channelAudio.receiveCatching() }
                        if (item == null) continue
                        val chunk = item.getOrNull()
                        if (chunk == null) break // capture ended; finish loading and flush what we have
                        val pcm = resample(chunk, false)
                        if (pcm.isNotEmpty()) overflow.appendDropOldest(pcm, 0, pcm.size)
                    }
                    models = loadDeferred.await()
                }
            } else {
                models = ensurePackLoaded(res, paragraphing)
            }
            send(AsrEvent.ModelPreparing(res.language, PrepareProgress.Ready(res.language)))
            modelsHandle = models
            createSession(models, res.language.code)
            pushPcm(snapshot)
            if (remainder != null && remainder.isNotEmpty()) pushPcm(remainder)
            val extra = overflow.toArray()
            if (extra.isNotEmpty()) pushPcm(extra)
        }

        private suspend fun switchTo(language: Language, onProgress: (PrepareProgress) -> Unit): LanguageInfo {
            if (language == Language.AUTO) {
                throw TinyAsrException.InvalidInput("Switching a live session to AUTO is not supported; stop it and start a new session")
            }
            val target = resolveExplicit(language)
            val current = resolved
            if (current != null && current.pack.id == target.pack.id && current.language.code == target.language.code && sessionHandle != 0L) {
                return current.language
            }
            // Flush and free the current native session before the model may be replaced.
            if (sessionHandle != 0L) {
                val json = try { worker.run { native.sessionFinish(sessionHandle) } } catch (e: NativeFailure) { throw TinyAsrException.Inference(e.detail) }
                handleEvents(json)
                val sh = sessionHandle
                sessionHandle = 0L
                try { worker.call { native.sessionFree(sh) } } catch (_: Throwable) { }
            }
            send(AsrEvent.ModelPreparing(target.language, PrepareProgress.Loading(target.language)))
            try { onProgress(PrepareProgress.Loading(target.language)) } catch (_: Throwable) { }
            val models = ensurePackLoaded(target, paragraphing)
            modelsHandle = models
            send(AsrEvent.ModelPreparing(target.language, PrepareProgress.Ready(target.language)))
            try { onProgress(PrepareProgress.Ready(target.language)) } catch (_: Throwable) { }
            val buffered = preRoll?.takeIf { it.size > 0 }?.toArray()
            resolved = target
            detectedConfidence = null
            languageFlow.value = target.language
            onActiveLanguage(target.language)
            createSession(models, target.language.code)
            if (buffered != null) {
                preRoll?.clear()
                pushPcm(buffered)
            }
            send(AsrEvent.LanguageChanged(target.language))
            return target.language
        }

        private suspend fun handleSwitch(cmd: SwitchRequest) {
            val previous = resolved
            try {
                val info = switchTo(cmd.language, cmd.onProgress)
                cmd.reply.complete(Result.success(info))
            } catch (e: CancellationException) {
                cmd.reply.complete(Result.failure(e))
                throw e
            } catch (e: Throwable) {
                // Restore the previous session if it was already torn down (e.g. download/load failure).
                if (previous != null && sessionHandle == 0L) {
                    try {
                        val models = ensurePackLoaded(previous, paragraphing)
                        modelsHandle = models
                        resolved = previous
                        languageFlow.value = previous.language
                        createSession(models, previous.language.code)
                    } catch (_: Throwable) { }
                }
                cmd.reply.complete(Result.failure(e))
            }
        }

        private suspend fun processPendingSwitches(): Boolean {
            var switched = false
            while (true) {
                val cmd = switchCommands.tryReceive().getOrNull() ?: break
                handleSwitch(cmd)
                switched = true
            }
            return switched
        }

        private suspend fun tryDetect(snapshot: FloatArray): Pair<LidDetection, Float>? {
            val det = lidDetect(snapshot) ?: return null
            val speech = lidSpeechSeconds(snapshot)
            return det to speech
        }

        private fun trimBufferTail(buf: FloatBuffer, snapshot: FloatArray, keep: Int) {
            buf.clear()
            val start = (snapshot.size - keep).coerceAtLeast(0)
            buf.append(snapshot, start, snapshot.size - start)
        }

        private suspend fun tryLock(snapshot: FloatArray, minConfidenceFloor: Float?, remainder: FloatArray? = null): Boolean {
            val (det, speech) = tryDetect(snapshot) ?: return false
            val req = requiredConfidence(speech) ?: return false
            val threshold = if (minConfidenceFloor != null) minOf(req, minConfidenceFloor) else req
            if (det.confidence < threshold) return false
            lockAndPrepare(det, snapshot, det.confidence, remainder, drain = true)
            return true
        }

        suspend fun run() {
            val cap = try {
                captureFactory(audioConfig)
            } catch (e: TinyAsrException) {
                throw e
            } catch (e: Exception) {
                throw TinyAsrException.AudioDecode("Cannot open microphone: ${e.message}", e)
            }
            capture = cap
            try {
                val srcRate = cap.sampleRate
                if (srcRate <= 0) throw TinyAsrException.AudioDecode("Invalid capture sample rate: $srcRate")
                if (!auto) {
                    val r = explicit!!
                    eventChannel.trySend(AsrEvent.ModelPreparing(r.language, PrepareProgress.Loading(r.language)))
                    val models = ensurePackLoaded(r, paragraphing)
                    send(AsrEvent.ModelPreparing(r.language, PrepareProgress.Ready(r.language)))
                    modelsHandle = models
                    createSession(models, r.language.code)
                } else {
                    // make sure TinyLID is available before capture starts (downloads may take long)
                    ensureLidLoaded()
                }
                openResampler(srcRate)
                cap.start()
                val chunkSamples = max(1, (srcRate.toLong() * audioConfig.chunkMillis / 1000).toInt())
                coroutineScope {
                    val capJob = launch(ioDispatcher) {
                        try {
                            val shortBuf = ShortArray(chunkSamples)
                            while (!stopRequested.get() && !cancelRequested.get()) {
                                val n = cap.read(shortBuf)
                                if (n <= 0) break
                                val floats = FloatArray(n) { shortBuf[it] / 32768f }
                                channelAudio.send(floats)
                            }
                        } finally {
                            channelAudio.close()
                        }
                    }
                    var locked = !auto
                    // Retry LID every ~1 s of buffered audio regardless of leading silence, using VAD
                    // speech seconds for the required confidence. On overflow keep a sliding window
                    // and require a confidence threshold (never lock a silent/low-confidence window).
                    var nextAttemptSecs = 0.5f
                    try {
                    for (chunk in channelAudio) {
                        val switched = processPendingSwitches()
                        if (switched && !locked && resolved != null) {
                            // An explicit session-level switch before AUTO detection locked: the switch
                            // already created a native session, so treat the session as locked and drop
                            // the AUTO pre-roll (buffered audio was pushed by switchTo).
                            locked = true
                            preRoll?.clear()
                        }
                        val pcm = resample(chunk, false)
                        if (pcm.isEmpty()) continue
                        if (locked) {
                            pushPcm(pcm)
                            continue
                        }
                        val buf = preRoll!!
                        val wouldOverflow = buf.size + pcm.size > MAX_PREROLL_SAMPLES
                        var lockedNow = false
                        if (!wouldOverflow) {
                            buf.append(pcm, 0, pcm.size)
                            val secs = buf.size / 16_000f
                            if (secs >= nextAttemptSecs) {
                                nextAttemptSecs = secs + 1f
                                val snapshot = buf.toArray()
                                val d = tryDetect(snapshot)
                                if (d != null) {
                                    val (det, speech) = d
                                    val req = requiredConfidence(speech)
                                    if (req != null && det.confidence >= req) {
                                        buf.clear()
                                        lockAndPrepare(det, snapshot, det.confidence, null, drain = true)
                                        lockedNow = true
                                    } else if (secs > 4f && speech < 0.25f) {
                                        // No speech detected yet: keep only the newest ~2 s of pre-roll so
                                        // leading silence never exhausts milestones or scans a growing buffer.
                                        trimBufferTail(buf, snapshot, 2 * 16_000)
                                        nextAttemptSecs = (buf.size / 16_000f) + 0.5f
                                    }
                                } else if (secs > 4f) {
                                    trimBufferTail(buf, snapshot, 2 * 16_000)
                                    nextAttemptSecs = (buf.size / 16_000f) + 0.5f
                                }
                            }
                        } else {
                            val snapshot = buf.toArray()
                            if (snapshot.isNotEmpty() && tryLock(snapshot, minConfidenceFloor = 0.5f, remainder = pcm)) {
                                buf.clear()
                                lockedNow = true
                            } else {
                                val keep = 8 * 16_000
                                val pcmTail = if (pcm.size > keep) pcm.copyOfRange(pcm.size - keep, pcm.size) else pcm
                                val src = if (snapshot.isNotEmpty()) snapshot else pcmTail
                                val keepFromSrc = (keep - pcmTail.size).coerceAtLeast(0).coerceAtMost(src.size)
                                buf.clear()
                                if (keepFromSrc > 0) buf.append(src, src.size - keepFromSrc, keepFromSrc)
                                if (snapshot.isEmpty()) {
                                    if (keepFromSrc == 0) buf.append(pcmTail, 0, pcmTail.size)
                                } else if (pcmTail.isNotEmpty()) {
                                    val room = buf.capacity - buf.size
                                    if (room > 0) buf.append(pcmTail, 0, minOf(room, pcmTail.size))
                                }
                                nextAttemptSecs = (buf.size / 16_000f) + 500f / 16_000f
                            }
                        }
                        if (lockedNow) locked = true
                    }
                    // capture ended
                    processPendingSwitches()
                    if (!locked && resolved == null) {
                        val snapshot = preRoll!!.toArray()
                        if (snapshot.isEmpty()) throw TinyAsrException.NoSpeechDetected()
                        val det = lidDetect(snapshot) ?: throw TinyAsrException.NoSpeechDetected()
                        lockAndPrepare(det, snapshot, det.confidence, null, drain = false)
                        locked = true
                    }
                    } catch (t: Throwable) {
                        try { cap.close() } catch (_: Throwable) { }
                        capJob.cancel()
                        throw t
                    }
                    capJob.join()
                }
                if (sessionHandle != 0L && resamplerHandle != 0L) {
                    val tail = resample(FloatArray(0), true)
                    if (tail.isNotEmpty()) pushPcm(tail)
                }
                finishAndComplete()
            } finally {
                try { cap.close() } catch (_: Throwable) { }
                capture = null
                val sh = sessionHandle
                sessionHandle = 0L
                if (sh != 0L) { try { worker.call { native.sessionFree(sh) } } catch (_: Throwable) { } }
                val rs = resamplerHandle
                resamplerHandle = 0L
                if (rs != 0L) { try { worker.call { native.resamplerFree(rs) } } catch (_: Throwable) { } }
            }
        }
    }

    private fun requiredConfidence(speechSeconds: Float): Float? =
        LID_AT.lastOrNull { speechSeconds >= it.first }?.second

    suspend fun run() {
        val requested = options.language ?: config.language
        val auto = requested == Language.AUTO
        val beam = options.beamWidth ?: config.beamWidth
        val lowCpu = options.lowCpuMode ?: config.lowCpuMode
        val paragraphing = options.paragraphing ?: config.paragraphing
        val hints = options.contextHints ?: config.contextHints
        val channelAudio = Channel<FloatArray>(AUDIO_CHANNEL_CAPACITY)
        try {
            val explicit: ResolvedLanguage? = if (auto) null else {
                val r = resolveExplicit(requested)
                languageFlow.value = r.language
                r
            }
            val run = Run(channelAudio, auto, beam, lowCpu, paragraphing, hints, explicit)
            run.run()
        } catch (e: CancellationException) {
            throw e
        } catch (e: TinyAsrException) {
            sendError(e)
        } catch (e: NativeFailure) {
            sendError(TinyAsrException.Inference(e.detail))
        } catch (e: Throwable) {
            sendError(TinyAsrException.Inference(e.message ?: "live transcription failed"))
        } finally {
            finished.set(true)
            switchCommands.close()
            failPendingSwitches(TinyAsrException.EngineClosed())
            channelAudio.cancel()
            eventChannel.close()
        }
    }

    companion object {
        const val AUDIO_CHANNEL_CAPACITY = 256
        const val MAX_PREROLL_SAMPLES = 32 * 16_000
        /**
         * (speech seconds, required confidence): earlier, slightly more permissive thresholds than the
         * upstream web demo so short Persian/English utterances lock quickly; capture-end always detects.
         */
        val LID_AT = listOf(0.5f to 0.72f, 1f to 0.65f, 2f to 0.60f, 5f to 0.55f, 10f to 0.55f, 20f to 0.55f)
    }
}
