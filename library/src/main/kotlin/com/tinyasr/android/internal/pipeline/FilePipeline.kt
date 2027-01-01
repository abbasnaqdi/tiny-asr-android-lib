package com.tinyasr.android.internal.pipeline

import com.tinyasr.android.Language
import com.tinyasr.android.ResolvedLanguage
import com.tinyasr.android.TinyAsrConfig
import com.tinyasr.android.TinyAsrException
import com.tinyasr.android.TranscribeOptions
import com.tinyasr.android.TranscriptionProgress
import com.tinyasr.android.TranscriptionResult
import com.tinyasr.android.TranscriptionSegment
import com.tinyasr.android.TranscriptionWord
import com.tinyasr.android.internal.FloatBuffer
import com.tinyasr.android.internal.NativeBridge
import com.tinyasr.android.internal.NativeEventParser
import com.tinyasr.android.internal.NativeFailure
import com.tinyasr.android.internal.NativeWorker
import com.tinyasr.android.internal.TextAssembler
import com.tinyasr.android.internal.audio.DecodedAudio
import com.tinyasr.android.internal.audio.PcmChunk
import com.tinyasr.android.internal.LidDetection
import com.tinyasr.android.internal.LivePipeline
import com.tinyasr.android.internal.parseLidDetect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * File transcription: decode → resample → (optional LID) → native chunked Transcription → result.
 * Memory is bounded: decoder chunks (~100 ms), a ≤60 s LID prefix buffer for AUTO, and the native
 * sliding window.
 */
internal class FilePipeline(
    private val config: TinyAsrConfig,
    private val native: NativeBridge,
    private val worker: NativeWorker,
    private val ioDispatcher: CoroutineDispatcher,
    private val decoded: DecodedAudio,
    private val options: TranscribeOptions,
    private val resolveExplicit: suspend (Language) -> ResolvedLanguage,
    private val resolveDetected: suspend (LidDetection) -> ResolvedLanguage,
    private val ensurePackLoaded: suspend (ResolvedLanguage, Boolean) -> Long,
    private val ensureLidLoaded: suspend () -> Long,
    private val lidSpeechSeconds: suspend (FloatArray) -> Float,
    private val onProgress: (TranscriptionProgress) -> Unit,
) {
    private val requestedLanguage: Language = options.language ?: config.language
    private val auto: Boolean = requestedLanguage == Language.AUTO
    private val beam: Int = options.beamWidth ?: config.beamWidth
    private val paragraphing: Boolean = options.paragraphing ?: config.paragraphing
    private val hints = options.contextHints ?: config.contextHints

    private var fileHandle = 0L
    private var resampler = 0L
    private var sourceRate = decoded.sourceRate
    private val allWords = ArrayList<TranscriptionWord>()
    private val segments = ArrayList<TranscriptionSegment>()
    private var lastEmitFraction = -1f
    private var lastEmitNanos = 0L

    private fun mapNative(e: NativeFailure, languageCode: String): TinyAsrException {
        val d = e.detail
        return if (d.contains("language")) TinyAsrException.UnsupportedLanguage(languageCode) else TinyAsrException.Inference(d)
    }

    private suspend fun createFileHandle(modelsHandle: Long, languageCode: String): Long {
        var created = 0L
        return try {
            val h = worker.run {
                val x = native.fileNew(modelsHandle, languageCode, beam, hints)
                created = x
                x
            }
            h
        } catch (e: Throwable) {
            if (created != 0L) worker.submit { native.fileFree(created) }
            if (e is NativeFailure) throw mapNative(e, languageCode)
            throw e
        }
    }

    private suspend fun openResampler(rate: Int) {
        if (rate == 16_000) return
        var created = 0L
        try {
            val h = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                worker.run { val x = native.resamplerNew(rate); created = x; x }
            }
            try { kotlinx.coroutines.currentCoroutineContext().ensureActive() } catch (e: kotlinx.coroutines.CancellationException) {
                if (created != 0L) { val c = created; created = 0L; worker.submit { native.resamplerFree(c) } }
                throw e
            }
            resampler = h
        } catch (e: Throwable) {
            if (created != 0L) { val c = created; created = 0L; worker.submit { native.resamplerFree(c) } }
            if (e is NativeFailure) throw TinyAsrException.AudioDecode("Unsupported sample rate $rate: ${e.detail}")
            throw e
        }
    }

    private suspend fun resample(samples: FloatArray, eof: Boolean): FloatArray {
        if (sourceRate == 16_000) return if (eof) FloatArray(0) else samples
        return try {
            worker.run { native.resamplerProcess(resampler, samples, 0, samples.size, eof) }
        } catch (e: NativeFailure) {
            throw TinyAsrException.AudioDecode("Resampling failed: ${e.detail}")
        }
    }

    private suspend fun drainPieces(): Unit {
        val raws = worker.run {
            val list = ArrayList<String>()
            while (true) {
                val j = native.fileNext(fileHandle) ?: break
                list.add(j)
            }
            list
        }
        for (raw in raws) {
            val ws = NativeEventParser.parseWords(raw)
            if (ws.isNotEmpty()) {
                segments.add(TranscriptionSegment(ws, TextAssembler.textOf(ws)))
                allWords.addAll(ws)
            }
        }
    }

    private suspend fun push(pcm: FloatArray): Unit {
        if (pcm.isEmpty()) return
        try {
            worker.run { native.filePush(fileHandle, pcm, 0, pcm.size) }
        } catch (e: NativeFailure) {
            throw mapNative(e, (ensureLanguage?.language?.code) ?: "?")
        }
        drainPieces()
    }

    private var ensureLanguage: ResolvedLanguage? = null
    private var detectedConfidence: Float? = null
    private var consumedSamples = 0L
    private var sourceSamples = 0L

    private suspend fun detectOrNull(pcm: FloatArray): com.tinyasr.android.internal.LidDetection? {
        val lid = ensureLidLoaded()
        return parseLidDetect(worker.run { native.lidDetect(lid, pcm, 0, pcm.size) })
    }

    private fun emitProgress(force: Boolean) {
        val duration = decoded.durationSeconds ?: (consumedSamples.coerceAtLeast(0L) / 16_000f)
        val fraction = when {
            decoded.durationSeconds != null && decoded.durationSeconds!! > 0f ->
                (consumedSamples / 16_000f / decoded.durationSeconds!!).coerceIn(0f, 1f)
            else -> 0f
        }
        val now = System.nanoTime()
        if (!force && fraction - lastEmitFraction < 0.01f && now - lastEmitNanos < 250_000_000L) return
        lastEmitFraction = fraction
        lastEmitNanos = now
        val position = if (decoded.durationSeconds != null) fraction * duration else consumedSamples / 16_000f
        onProgress(TranscriptionProgress(fraction, position, duration))
    }

    suspend fun run(): TranscriptionResult {
        val lidBuffer = if (auto) FloatBuffer(MAX_LID_PREFIX_SAMPLES) else null
        var lidTried30 = false
        var anySourceSamples = false
        try {
            val explicitResolved = if (auto) null else resolveExplicit(requestedLanguage)
            if (!auto) {
                val r = explicitResolved!!
                val modelsHandle = ensurePackLoaded(r, paragraphing)
                ensureLanguage = r
                fileHandle = createFileHandle(modelsHandle, r.language.code)
            } else {
                ensureLidLoaded()
            }
            openResampler(sourceRate)
            var eof = false
            while (!eof) {
                kotlin.coroutines.coroutineContext.ensureActive()
                val chunk: PcmChunk? = try {
                    withContext(ioDispatcher) { decoded.read() }
                } catch (e: TinyAsrException) { throw e } catch (e: IOException) {
                    throw TinyAsrException.AudioDecode("Audio decode failed: ${e.message}", e)
                }
                if (chunk == null) {
                    eof = true
                } else {
                    if (chunk.samples.isEmpty()) continue
                    anySourceSamples = true
                    sourceSamples += chunk.samples.size
                    if (chunk.sampleRate != sourceRate) {
                        val old = resampler
                        resampler = 0L
                        if (old != 0L) { try { worker.call { native.resamplerFree(old) } } catch (_: Throwable) { } }
                        sourceRate = chunk.sampleRate
                        openResampler(sourceRate)
                    }
                }
                val pcm = if (chunk != null) resample(chunk.samples, false) else resample(FloatArray(0), true)
                if (pcm.isNotEmpty()) {
                    consumedSamples += pcm.size
                    if (ensureLanguage == null) {
                        val buf = lidBuffer!!
                        val appended = buf.append(pcm, 0, pcm.size)
                        val overflowRemainder = if (appended < pcm.size) pcm.copyOfRange(appended, pcm.size) else null
                        val snapshot = buf.toArray()
                        val secs = snapshot.size / 16_000f
                        val tryNow = eof || (secs >= LID_FIRST_SECONDS && !lidTried30) || secs >= LID_MAX_SECONDS
                        if (tryNow) {
                            val det = detectOrNull(snapshot)
                            val accept = when {
                                det == null -> false
                                eof -> true
                                else -> {
                                    val speech = lidSpeechSeconds(snapshot)
                                    val required = LivePipeline.LID_AT.lastOrNull { speech >= it.first }?.second ?: 0.55f
                                    speech >= 0.25f && det.confidence >= required
                                }
                            }
                            if (accept && det != null) {
                                val resolved = resolveDetected(det)
                                val modelsHandle = ensurePackLoaded(resolved, paragraphing)
                                ensureLanguage = resolved
                                detectedConfidence = det.confidence
                                fileHandle = createFileHandle(modelsHandle, resolved.language.code)
                                push(snapshot)
                                buf.clear()
                                if (appended < pcm.size) push(pcm.copyOfRange(appended, pcm.size))
                            } else if (eof) {
                                throw TinyAsrException.NoSpeechDetected()
                            } else if (secs >= LID_MAX_SECONDS) {
                                // 60 s of non-speech so far: slide the window (drop the silence) and keep
                                // listening without losing the overflow tail of the current chunk.
                                buf.clear()
                                if (overflowRemainder != null && overflowRemainder.isNotEmpty()) {
                                    val keep = minOf(overflowRemainder.size, buf.capacity)
                                    buf.append(overflowRemainder, overflowRemainder.size - keep, keep)
                                }
                                lidTried30 = false
                            } else {
                                lidTried30 = true
                            }
                        }
                    } else {
                        push(pcm)
                    }
                }
                if (eof) {
                    if (ensureLanguage == null) {
                        val snapshot = lidBuffer!!.toArray()
                        if (snapshot.isEmpty()) throw TinyAsrException.NoSpeechDetected()
                        val det = detectOrNull(snapshot) ?: throw TinyAsrException.NoSpeechDetected()
                        val resolved = resolveDetected(det)
                        val modelsHandle = ensurePackLoaded(resolved, paragraphing)
                        ensureLanguage = resolved
                        detectedConfidence = det.confidence
                        fileHandle = createFileHandle(modelsHandle, resolved.language.code)
                        push(snapshot)
                    }
                    worker.run { native.fileFinish(fileHandle) }
                    drainPieces()
                } else {
                    emitProgress(false)
                }
            }
            if (!anySourceSamples) throw TinyAsrException.InvalidInput("Audio contains no samples")
            val lang = ensureLanguage!!
            val duration = decoded.durationSeconds ?: (consumedSamples / 16_000f)
            emitProgress(true)
            onProgress(TranscriptionProgress(1f, duration, duration))
            val text = TextAssembler.textOf(allWords)
            return TranscriptionResult(
                text = text,
                words = allWords,
                segments = segments,
                language = lang.language,
                durationSeconds = duration,
                detectedLanguageConfidence = detectedConfidence,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: TinyAsrException) {
            throw e
        } catch (e: NativeFailure) {
            throw mapNative(e, ensureLanguage?.language?.code ?: requestedLanguage.code)
        } finally {
            val fh = fileHandle
            if (fh != 0L) { fileHandle = 0L; try { worker.call { native.fileFree(fh) } } catch (_: Throwable) { } }
            val rs = resampler
            if (rs != 0L) { resampler = 0L; try { worker.call { native.resamplerFree(rs) } } catch (_: Throwable) { } }
            try { decoded.close() } catch (_: Throwable) { }
        }
    }

    companion object {
        const val LID_FIRST_SECONDS = 30f
        const val LID_MAX_SECONDS = 60f
        const val MAX_LID_PREFIX_SAMPLES = 60 * 16_000 + 2048
    }
}
