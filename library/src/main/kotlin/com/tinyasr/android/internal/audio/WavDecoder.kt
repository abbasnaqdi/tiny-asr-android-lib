package com.tinyasr.android.internal.audio

import com.tinyasr.android.TinyAsrException
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import kotlin.math.min

/**
 * Dependency-free RIFF/WAVE decoder: PCM (8/16/24/32-bit), IEEE float (32/64-bit),
 * WAVE_FORMAT_EXTENSIBLE, 1–16 channels downmixed to mono. Streams chunk by chunk.
 */
internal class WavDecoder private constructor(
    private val input: InputStream,
    private val formatTag: Int,
    private val channels: Int,
    private val bitsPerSample: Int,
    override val sourceRate: Int,
    private val dataBytes: Long,
    override val durationSeconds: Float?,
) : DecodedAudio {

    private val bytesPerSample = bitsPerSample / 8
    private val blockAlign = channels * bytesPerSample
    private var remaining: Long = dataBytes
    private var finished = false
    private var closed = false
    private val buffer = ByteArray(CHUNK_FRAMES * blockAlign)

    override fun read(): PcmChunk? {
        if (closed || finished) return null
        val framesWanted: Int
        val wantBytes: Int
        if (remaining >= 0) {
            if (remaining < blockAlign) { finished = true; return null }
            val frames = min(CHUNK_FRAMES.toLong(), remaining / blockAlign).toInt()
            framesWanted = frames
            wantBytes = frames * blockAlign
        } else {
            framesWanted = CHUNK_FRAMES
            wantBytes = CHUNK_FRAMES * blockAlign
        }
        val got = readUpTo(buffer, wantBytes)
        if (got <= 0) { finished = true; return null }
        val frames = got / blockAlign
        if (frames == 0) { finished = true; return null }
        if (remaining >= 0) remaining -= frames.toLong() * blockAlign
        if (got < wantBytes) finished = true
        val samples = FloatArray(frames)
        var p = 0
        for (i in 0 until frames) {
            var sum = 0f
            for (c in 0 until channels) {
                val v = when {
                    formatTag == 3 && bitsPerSample == 32 -> Float.fromBits(le32(buffer, p))
                    formatTag == 3 && bitsPerSample == 64 -> Double.fromBits(le64(buffer, p)).toFloat()
                    formatTag == 1 && bitsPerSample == 8 -> ((buffer[p].toInt() and 0xff) - 128) / 128f
                    formatTag == 1 && bitsPerSample == 16 -> le16(buffer, p).toShort().toInt() / 32768f
                    formatTag == 1 && bitsPerSample == 24 -> {
                        var v = (buffer[p].toInt() and 0xff) or ((buffer[p + 1].toInt() and 0xff) shl 8) or ((buffer[p + 2].toInt() and 0xff) shl 16)
                        if (v and 0x800000 != 0) v = v or -0x1000000
                        v / 8388608f
                    }
                    formatTag == 1 && bitsPerSample == 32 -> le32(buffer, p) / 2147483648f
                    else -> throw TinyAsrException.AudioDecode("Unsupported WAV format (tag=$formatTag bits=$bitsPerSample)")
                }
                sum += v
                p += bytesPerSample
            }
            samples[i] = if (channels == 1) sum else sum / channels
        }
        return PcmChunk(samples, sourceRate)
    }

    private fun readUpTo(dst: ByteArray, len: Int): Int {
        var off = 0
        while (off < len) {
            val n = try { input.read(dst, off, len - off) } catch (e: IOException) {
                throw TinyAsrException.AudioDecode("Failed reading audio data: ${e.message}", e)
            }
            if (n < 0) break
            off += n
        }
        return off
    }

    override fun close() {
        if (!closed) {
            closed = true
            try { input.close() } catch (_: IOException) { }
        }
    }

    companion object {
        private const val CHUNK_FRAMES = 1600

        fun openFile(file: File): DecodedAudio {
            val stream = try { FileInputStream(file) } catch (e: IOException) {
                throw TinyAsrException.AudioDecode("Cannot read audio file ${file.name}: ${e.message}", e)
            }
            return try { openStream(stream) } catch (t: Throwable) { try { stream.close() } catch (_: IOException) { }; throw t }
        }

        fun open(input: InputStream): DecodedAudio = openStream(input)

        fun openStream(input: InputStream): DecodedAudio {
            val buffered = if (input is BufferedInputStream) input else BufferedInputStream(input, 8192)
            try {
                return parse(buffered)
            } catch (t: Throwable) {
                try { buffered.close() } catch (_: IOException) { }
                if (t is TinyAsrException) throw t
                throw TinyAsrException.AudioDecode("Invalid WAV file: ${t.message}", t)
            }
        }

        private fun parse(input: InputStream): WavDecoder {
            val head = ByteArray(12)
            if (readFully(input, head, 0, 12) < 12) throw TinyAsrException.AudioDecode("Truncated WAV header")
            if (String(head, 0, 4, Charsets.US_ASCII) != "RIFF" || String(head, 8, 4, Charsets.US_ASCII) != "WAVE") {
                throw TinyAsrException.AudioDecode("Not a RIFF/WAVE file")
            }
            var fmt: IntArray? = null
            var extensibleSub: Int? = null
            var dataBytes = -1L
            val hdr = ByteArray(8)
            while (true) {
                if (readFully(input, hdr, 0, 8) < 8) throw TinyAsrException.AudioDecode("Missing data chunk")
                val id = String(hdr, 0, 4, Charsets.US_ASCII)
                val size = le32(hdr, 4).toLong() and 0xFFFF_FFFFL
                if (id == "fmt ") {
                    if (size > 4096 || size < 16) throw TinyAsrException.AudioDecode("Unsupported fmt chunk size $size")
                    val body = ByteArray(size.toInt())
                    if (readFully(input, body, 0, body.size) < body.size) throw TinyAsrException.AudioDecode("Truncated fmt chunk")
                    if (size % 2 == 1L) skipFully(input, 1)
                    val tag = le16(body, 0)
                    val ch = le16(body, 2)
                    val rate = le32(body, 4)
                    val bits = le16(body, 14)
                    if (tag == 0xFFFE) {
                        if (body.size < 26) throw TinyAsrException.AudioDecode("Truncated extensible fmt chunk")
                        extensibleSub = le16(body, 24)
                    }
                    fmt = intArrayOf(tag, ch, rate, bits)
                } else if (id == "data") {
                    if (fmt == null) throw TinyAsrException.AudioDecode("data chunk before fmt")
                    dataBytes = if (size == 0xFFFF_FFFFL) -1L else size
                    break
                } else {
                    if (!skipFully(input, size + (size and 1))) throw TinyAsrException.AudioDecode("Truncated chunk $id")
                }
            }
            val (tag0, ch, rate, bits) = fmt!!
            val tag = if (tag0 == 0xFFFE) extensibleSub ?: 0 else tag0
            if (ch <= 0 || ch > 16) throw TinyAsrException.AudioDecode("Unsupported channel count $ch")
            if (rate <= 0 || rate > 384000) throw TinyAsrException.AudioDecode("Unsupported sample rate $rate")
            val supported = (tag == 1 && bits in intArrayOf(8, 16, 24, 32)) || (tag == 3 && (bits == 32 || bits == 64))
            if (!supported) throw TinyAsrException.AudioDecode("Unsupported WAV format (tag=$tag bits=$bits)")
            val block = ch * (bits / 8)
            if (dataBytes >= 0) {
                dataBytes = dataBytes / block * block
            }
            val duration = if (dataBytes >= 0) dataBytes.toFloat() / (rate.toFloat() * block) else null
            return WavDecoder(input, tag, ch, bits, rate, dataBytes, duration)
        }

        private fun readFully(input: InputStream, dst: ByteArray, off: Int, len: Int): Int {
            var p = off
            val end = off + len
            while (p < end) {
                val n = try { input.read(dst, p, end - p) } catch (e: IOException) {
                    throw TinyAsrException.AudioDecode("Failed reading WAV: ${e.message}", e)
                }
                if (n < 0) break
                p += n
            }
            return p - off
        }

        private fun skipFully(input: InputStream, count: Long): Boolean {
            var left = count
            val scratch = ByteArray(256)
            while (left > 0) {
                val n = try { input.read(scratch, 0, min(scratch.size.toLong(), left).toInt()) } catch (e: IOException) { return false }
                if (n < 0) return false
                left -= n
            }
            return true
        }

        private fun le16(b: ByteArray, p: Int): Int = (b[p].toInt() and 0xff) or ((b[p + 1].toInt() and 0xff) shl 8)
        private fun le32(b: ByteArray, p: Int): Int =
            (b[p].toInt() and 0xff) or ((b[p + 1].toInt() and 0xff) shl 8) or
                ((b[p + 2].toInt() and 0xff) shl 16) or ((b[p + 3].toInt() and 0xff) shl 24)
        private fun le64(b: ByteArray, p: Int): Long =
            le32(b, p).toLong() and 0xFFFF_FFFFL or (le32(b, p + 4).toLong() shl 32)
    }
}
