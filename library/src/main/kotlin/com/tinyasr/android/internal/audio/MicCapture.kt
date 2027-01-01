package com.tinyasr.android.internal.audio

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.tinyasr.android.AudioConfig
import com.tinyasr.android.AudioSource
import com.tinyasr.android.TinyAsrException
import kotlin.math.max

/** Microphone capture via AudioRecord: 16-bit mono PCM, blocking reads on the IO dispatcher. */
internal class MicCapture(private val context: Context, private val config: AudioConfig) : AudioCapture {
    @Volatile private var record: AudioRecord? = null
    override val sampleRate: Int = config.sampleRate

    override fun start() {
        if (record != null) return
        val sources = when (config.audioSource) {
            AudioSource.AUTO -> listOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)
            AudioSource.VOICE_RECOGNITION -> listOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)
            AudioSource.MIC -> listOf(MediaRecorder.AudioSource.MIC)
        }
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) throw TinyAsrException.AudioDecode("Unsupported capture sample rate: $sampleRate Hz")
        val chunkSamples = max(1, (sampleRate.toLong() * config.chunkMillis / 1000).toInt())
        val bufBytes = maxOf(minBuf * 2, chunkSamples * 2 * 4)
        var lastError: Throwable? = null
        for (source in sources) {
            try {
                val rec = AudioRecord.Builder()
                    .setAudioSource(source)
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(bufBytes)
                    .build()
                if (rec.state != AudioRecord.STATE_INITIALIZED) {
                    rec.release()
                    continue
                }
                try {
                    rec.startRecording()
                } catch (e: Exception) {
                    rec.release()
                    lastError = e
                    continue
                }
                if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    rec.release()
                    continue
                }
                record = rec
                return
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw TinyAsrException.AudioDecode("Cannot start microphone capture: ${lastError?.message ?: "no usable audio source"}", lastError)
    }

    override fun read(buffer: ShortArray): Int {
        val rec = record ?: return -1
        val n = try { rec.read(buffer, 0, buffer.size) } catch (e: Exception) {
            throw TinyAsrException.AudioDecode("Microphone read failed: ${e.message}", e)
        }
        if (n < 0) throw TinyAsrException.AudioDecode("Microphone read failed ($n)")
        return n
    }

    override fun close() {
        val rec = record
        record = null
        if (rec != null) {
            try { rec.stop() } catch (_: Exception) { }
            try { rec.release() } catch (_: Exception) { }
        }
    }
}
