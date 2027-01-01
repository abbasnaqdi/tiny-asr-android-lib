package com.tinyasr.android.internal.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.tinyasr.android.TinyAsrException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.PushbackInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.math.max

/** Android audio decoder: WAV via [WavDecoder], all other formats via MediaExtractor + MediaCodec. */
internal class AndroidAudioDecoder(private val context: Context) : AudioDecoder {
    override fun openFile(file: File): DecodedAudio {
        if (!file.isFile) throw TinyAsrException.AudioDecode("Audio file not found: ${file.name}")
        if (file.length() == 0L) throw TinyAsrException.InvalidInput("Audio file is empty")
        return if (isWavFile(file)) WavDecoder.openFile(file)
        else MediaCodecDecodedAudio.openPath(file.path, null)
    }

    override fun openStream(input: InputStream): DecodedAudio {
        val pb = PushbackInputStream(input, 12)
        val head = ByteArray(12)
        val n = try { readFully(pb, head, 12) } catch (e: IOException) {
            try { pb.close() } catch (_: IOException) { }
            throw TinyAsrException.AudioDecode("Cannot read input stream: ${e.message}", e)
        }
        if (n == 0) {
            try { pb.close() } catch (_: IOException) { }
            throw TinyAsrException.InvalidInput("Input stream is empty")
        }
        pb.unread(head, 0, n)
        if (n == 12 && isWavHeader(head)) return WavDecoder.openStream(pb)
        val free = context.cacheDir.usableSpace
        if (free < 8L * 1024 * 1024) throw TinyAsrException.AudioDecode("Not enough temporary storage to decode audio ($free bytes free)")
        // Sweep stale temp files left by a previous process death before creating a new one.
        runCatching {
            val now = System.currentTimeMillis()
            context.cacheDir.listFiles { f -> f.name.startsWith("tinyasr-in-") && f.name.endsWith(".tmp") }
                ?.filter { now - it.lastModified() > 3_600_000L }
                ?.forEach { it.delete() }
        }
        // copy to a cache temp file so MediaExtractor can seek
        val tmp = File(context.cacheDir, "tinyasr-in-${UUID.randomUUID()}.tmp")
        try {
            tmp.parentFile?.mkdirs()
            FileOutputStream(tmp).use { out -> copyBounded(pb, out) }
        } catch (t: Throwable) {
            tmp.delete()
            if (t is TinyAsrException) throw t
            throw TinyAsrException.AudioDecode("Cannot read input stream: ${t.message}", t)
        } finally {
            try { pb.close() } catch (_: IOException) { }
        }
        return try {
            MediaCodecDecodedAudio.openPath(tmp.path) { tmp.delete() }
        } catch (t: Throwable) {
            tmp.delete()
            throw t
        }
    }

    override fun openUri(uri: Uri): DecodedAudio {
        val scheme = uri.scheme
        if (scheme == null || scheme == "file") {
            val path = uri.path ?: throw TinyAsrException.AudioDecode("Invalid file URI")
            return openFile(File(path))
        }
        val resolver = context.contentResolver
        val isWav = try {
            resolver.openInputStream(uri)?.use { stream -> val h = ByteArray(12); isWavHeader(h.copyOf(readFully(stream, h, 12))) }
        } catch (e: IOException) { throw TinyAsrException.AudioDecode("Cannot open URI: ${e.message}", e) } catch (e: SecurityException) { throw TinyAsrException.AudioDecode("Cannot open URI: ${e.message}", e) } ?: throw TinyAsrException.AudioDecode("Cannot open URI")
        if (isWav) {
            val stream = try { resolver.openInputStream(uri) } catch (e: IOException) { throw TinyAsrException.AudioDecode("Cannot open URI: ${e.message}", e) } ?: throw TinyAsrException.AudioDecode("Cannot open URI")
            return WavDecoder.openStream(stream)
        }
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
        } catch (e: Exception) {
            extractor.release()
            throw TinyAsrException.AudioDecode("Cannot open URI: ${e.message}", e)
        }
        return try { MediaCodecDecodedAudio(extractor, null) } catch (t: Throwable) { extractor.release(); throw t }
    }

    private fun copyBounded(input: InputStream, out: java.io.OutputStream) {
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = try { input.read(buf) } catch (e: IOException) { throw TinyAsrException.AudioDecode("Cannot read input stream: ${e.message}", e) }
            if (n < 0) break
            total += n
            if (total > MAX_INPUT_BYTES) throw TinyAsrException.InvalidInput("Input stream exceeds ${MAX_INPUT_BYTES} bytes")
            out.write(buf, 0, n)
        }
        out.flush()
    }

    companion object {
        const val MAX_INPUT_BYTES = 4L * 1024 * 1024 * 1024

        fun isWavHeader(h: ByteArray): Boolean =
            h.size >= 12 && String(h, 0, 4, Charsets.US_ASCII) == "RIFF" && String(h, 8, 4, Charsets.US_ASCII) == "WAVE"

        private fun isWavFile(file: File): Boolean = try {
            FileInputStream(file).use { s -> val h = ByteArray(12); isWavHeader(h.copyOf(readFully(s, h, 12))) }
        } catch (_: IOException) { false }

        private fun readFully(input: InputStream, dst: ByteArray, len: Int): Int {
            var off = 0
            while (off < len) {
                val n = try { input.read(dst, off, len - off) } catch (_: IOException) { return off }
                if (n < 0) break
                off += n
            }
            return off
        }
    }
}

/** MediaCodec-backed decoded audio stream. One output buffer per [read]; bounded by codec buffers. */
internal class MediaCodecDecodedAudio(
    private val extractor: MediaExtractor,
    private val extraClose: (() -> Unit)?,
) : DecodedAudio {
    private var codec: MediaCodec? = null
    private var channelCount = 0
    private var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
    override var sourceRate: Int = 0
        private set
    override var durationSeconds: Float? = null
        private set
    private var inputDone = false
    private var outputDone = false
    private var closed = false
    private var stalled = 0

    init {
        val track = try {
            (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
        } catch (e: Exception) { throw TinyAsrException.AudioDecode("Cannot read audio track: ${e.message}", e) }
            ?: throw TinyAsrException.AudioDecode("No audio track found")
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        val mime = format.getString(MediaFormat.KEY_MIME) ?: throw TinyAsrException.AudioDecode("Audio track has no MIME type")
        sourceRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 0
        channelCount = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 0
        if (sourceRate <= 0 || channelCount <= 0) throw TinyAsrException.AudioDecode("Audio track has no sample rate / channel count")
        if (format.containsKey(MediaFormat.KEY_DURATION)) {
            val us = format.getLong(MediaFormat.KEY_DURATION)
            durationSeconds = if (us > 0) us / 1_000_000f else null
        }
        var created: MediaCodec? = null
        val c = try {
            created = MediaCodec.createDecoderByType(mime)
            created.configure(format, null, null, 0)
            created.start()
            created
        } catch (e: Exception) {
            try { created?.release() } catch (_: Exception) { }
            throw TinyAsrException.AudioDecode("Cannot create decoder for $mime: ${e.message}", e)
        }
        codec = c
    }

    override fun read(): PcmChunk? {
        if (closed) return null
        val c = codec ?: return null
        val info = MediaCodec.BufferInfo()
        while (!outputDone) {
            if (!inputDone) {
                val inIdx = try { c.dequeueInputBuffer(TIMEOUT_US) } catch (e: Exception) { throw TinyAsrException.AudioDecode("Decoder input failed: ${e.message}", e) }
                if (inIdx >= 0) {
                    val buf = c.getInputBuffer(inIdx)
                    if (buf == null) {
                        try { c.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM) } catch (_: Exception) { }
                        inputDone = true
                    } else {
                        buf.clear()
                        val size = try { extractor.readSampleData(buf, 0) } catch (e: Exception) { -1 }
                        if (size < 0) {
                            c.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            c.queueInputBuffer(inIdx, 0, size, extractor.sampleTime.coerceAtLeast(0), 0)
                            try { extractor.advance() } catch (_: Exception) { /* next readSampleData returns -1 and queues EOS */ }
                        }
                    }
                }
            }
            val outIdx = try { c.dequeueOutputBuffer(info, TIMEOUT_US) } catch (e: Exception) { throw TinyAsrException.AudioDecode("Decoder output failed: ${e.message}", e) }
            when {
                outIdx >= 0 -> {
                    stalled = 0
                    val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    var samples = FloatArray(0)
                    try {
                        if (info.size > 0) {
                            val buf = c.getOutputBuffer(outIdx) ?: throw TinyAsrException.AudioDecode("Decoder output buffer missing")
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            samples = convert(buf)
                        }
                    } finally {
                        try { c.releaseOutputBuffer(outIdx, false) } catch (_: Exception) { }
                    }
                    if (eos) outputDone = true
                    if (samples.isNotEmpty()) return PcmChunk(samples, sourceRate)
                }
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val f = c.outputFormat
                    if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sourceRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    if (f.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channelCount = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    if (f.containsKey(MediaFormat.KEY_PCM_ENCODING)) pcmEncoding = f.getInteger(MediaFormat.KEY_PCM_ENCODING)
                }
                outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (++stalled > 2000) throw TinyAsrException.AudioDecode("Audio decoder stalled")
                }
                else -> Unit
            }
        }
        return null
    }

    private fun convert(buf: ByteBuffer): FloatArray {
        buf.order(ByteOrder.LITTLE_ENDIAN)
        val ch = max(1, channelCount)
        if (pcmEncoding != AudioFormat.ENCODING_PCM_FLOAT && pcmEncoding != AudioFormat.ENCODING_PCM_16BIT) {
            throw TinyAsrException.AudioDecode("Unsupported decoder PCM encoding: $pcmEncoding")
        }
        return if (pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
            val bytesPerFrame = 4 * ch
            val frames = buf.remaining() / bytesPerFrame
            if (frames <= 0) return FloatArray(0)
            val out = FloatArray(frames)
            val fb = buf.asFloatBuffer()
            for (i in 0 until frames) {
                var s = 0f
                for (k in 0 until ch) s += fb.get()
                out[i] = s / ch
            }
            out
        } else {
            val bytesPerFrame = 2 * ch
            val frames = buf.remaining() / bytesPerFrame
            if (frames <= 0) return FloatArray(0)
            val out = FloatArray(frames)
            val sb = buf.asShortBuffer()
            for (i in 0 until frames) {
                var s = 0f
                for (k in 0 until ch) s += sb.get() / 32768f
                out[i] = s / ch
            }
            out
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        try { codec?.stop() } catch (_: Exception) { }
        try { codec?.release() } catch (_: Exception) { }
        codec = null
        try { extractor.release() } catch (_: Exception) { }
        try { extraClose?.invoke() } catch (_: Exception) { }
    }

    companion object {
        private const val TIMEOUT_US = 10_000L

        fun openPath(path: String, extraClose: (() -> Unit)?): MediaCodecDecodedAudio {
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(path)
            } catch (e: Exception) {
                extractor.release()
                throw TinyAsrException.AudioDecode("Cannot open audio: ${e.message}", e)
            }
            return try { MediaCodecDecodedAudio(extractor, extraClose) } catch (t: Throwable) { extractor.release(); throw t }
        }
    }
}
