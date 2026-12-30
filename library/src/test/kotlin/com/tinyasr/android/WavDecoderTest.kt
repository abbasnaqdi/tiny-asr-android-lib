package com.tinyasr.android

import com.tinyasr.android.internal.audio.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class WavDecoderTest {
    private fun wav(
        formatTag: Int = 1, channels: Int = 1, rate: Int = 16000, bits: Int = 16,
        data: ByteArray, extraChunkBeforeData: Boolean = false, extensibleSubTag: Int? = null,
        dataSizeOverride: Int? = null, trailingChunk: Boolean = false,
    ): ByteArray {
        val fmt = ByteArrayOutputStream()
        val blockAlign = channels * bits / 8
        fun le16(v: Int) { fmt.write(v and 0xff); fmt.write((v shr 8) and 0xff) }
        fun le32(v: Int) { for (i in 0 until 4) fmt.write((v shr (8 * i)) and 0xff) }
        if (extensibleSubTag != null) {
            le16(0xFFFE); le16(channels); le32(rate); le32(rate * blockAlign); le16(blockAlign); le16(bits)
            le16(22); le16(bits); le32(0); le16(extensibleSubTag); repeat(14) { fmt.write(0) }
        } else {
            le16(formatTag); le16(channels); le32(rate); le32(rate * blockAlign); le16(blockAlign); le16(bits)
        }
        val out = ByteArrayOutputStream()
        fun u32(v: Int) { for (i in 0 until 4) out.write((v shr (8 * i)) and 0xff) }
        out.write("RIFF".toByteArray()); u32(0); out.write("WAVE".toByteArray())
        if (extraChunkBeforeData) {
            out.write("LIST".toByteArray()); u32(3); out.write(byteArrayOf(1, 2, 3)); out.write(0) // odd + pad
        }
        out.write("fmt ".toByteArray()); u32(fmt.size()); out.write(fmt.toByteArray())
        out.write("data".toByteArray()); u32(dataSizeOverride ?: data.size); out.write(data)
        if (trailingChunk) { out.write("LIST".toByteArray()); u32(2); out.write(byteArrayOf(4, 5)) }
        val b = out.toByteArray()
        val riff = b.size - 8
        b[4] = (riff and 0xff).toByte(); b[5] = ((riff shr 8) and 0xff).toByte(); b[6] = ((riff shr 16) and 0xff).toByte(); b[7] = ((riff shr 24) and 0xff).toByte()
        return b
    }

    private fun pcm16(vararg samples: Int): ByteArray = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN).also { it.asShortBuffer().put(samples.map { it.toShort() }.toShortArray()) }.array()

    @Test fun decodesPcm16MonoAndChunks() {
        val n = 5000
        val data = ByteBuffer.allocate(n * 2).order(ByteOrder.LITTLE_ENDIAN).also { b -> for (i in 0 until n) b.putShort((i % 1000 - 500).toShort()) }.array()
        val bytes = wav(data = data, extraChunkBeforeData = true, trailingChunk = true)
        val audio = WavDecoder.open(ByteArrayInputStream(bytes))
        assertEquals(16000, audio.sourceRate)
        assertEquals(5000 / 16000f, audio.durationSeconds!!, 1e-5f)
        val out = ArrayList<Float>()
        var chunks = 0
        while (true) { val c = audio.read() ?: break; assertEquals(16000, c.sampleRate); out.addAll(c.samples.toList()); chunks++ }
        assertEquals(4, chunks) // 1600 + 1600 + 1600 + 200
        assertEquals(n, out.size)
        for (i in 0 until n) assertEquals((i % 1000 - 500) / 32768f, out[i], 1e-6f)
        assertNull(audio.read())
        audio.close()
    }

    @Test fun decodesStereoAverageAnd8Bit() {
        val stereo = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN).also { it.asShortBuffer().put(shortArrayOf(16384, -16384, 32767, 32767, -32768, 0, 1000, 3000)) }.array()
        val a = WavDecoder.open(ByteArrayInputStream(wav(channels = 2, data = stereo)))
        val c = a.read()!!
        assertEquals(4, c.samples.size)
        assertEquals(0f, c.samples[0], 1e-4f); assertEquals(1f, c.samples[1], 1e-4f)
        assertEquals(-0.5f, c.samples[2], 1e-4f); assertEquals(2000 / 32768f, c.samples[3], 1e-4f)
        a.close()
        val u8 = byteArrayOf(0, 128.toByte(), 255.toByte())
        val b = WavDecoder.open(ByteArrayInputStream(wav(bits = 8, data = u8)))
        val d = b.read()!!
        assertEquals(-1f, d.samples[0], 1e-4f); assertEquals(0f, d.samples[1], 1e-4f); assertEquals(127 / 128f, d.samples[2], 1e-4f)
        b.close()
    }

    @Test fun decodes24And32AndFloatAndExtensible() {
        val d24 = byteArrayOf(0x00, 0x00, 0x40, 0xFF.toByte(), 0xFF.toByte(), 0x7F, 0x00, 0x00, 0xC0.toByte()) // +0.5, max, -0.5
        val a = WavDecoder.open(ByteArrayInputStream(wav(bits = 24, data = d24)))
        val c = a.read()!!
        assertEquals(3, c.samples.size)
        assertEquals(0.5f, c.samples[0], 1e-4f); assertEquals(8388607 / 8388608f, c.samples[1], 1e-4f); assertEquals(-0.5f, c.samples[2], 1e-4f)
        a.close()
        val d32 = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(Int.MIN_VALUE).putInt(Int.MAX_VALUE).array()
        val b = WavDecoder.open(ByteArrayInputStream(wav(bits = 32, data = d32)))
        assertEquals(-1f, b.read()!!.samples[0], 1e-5f)
        b.close()
        val f32 = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putFloat(0.25f).putFloat(-0.75f).array()
        val f = WavDecoder.open(ByteArrayInputStream(wav(formatTag = 3, bits = 32, data = f32)))
        val fc = f.read()!!
        assertEquals(0.25f, fc.samples[0], 0f); assertEquals(-0.75f, fc.samples[1], 0f)
        f.close()
        val ext = WavDecoder.open(ByteArrayInputStream(wav(extensibleSubTag = 3, bits = 32, data = f32, channels = 1)))
        assertEquals(0.25f, ext.read()!!.samples[0], 0f)
        ext.close()
        val f64 = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putDouble(0.5).array()
        val g = WavDecoder.open(ByteArrayInputStream(wav(formatTag = 3, bits = 64, data = f64)))
        assertEquals(0.5f, g.read()!!.samples[0], 0f)
        g.close()
    }

    @Test fun streamUnknownSizeAndTruncation() {
        val data = pcm16(1000, -1000, 2000, -2000)
        // 0xFFFFFFFF size: read until EOF
        val a = WavDecoder.open(ByteArrayInputStream(wav(data = data, dataSizeOverride = -1)))
        assertNull(a.durationSeconds)
        assertEquals(4, a.read()!!.samples.size)
        a.close()
        // header claims 1000 bytes but only 4 bytes follow -> returns what is there, then null
        val b = WavDecoder.open(ByteArrayInputStream(wav(data = data, dataSizeOverride = 1000)))
        assertEquals(1000 / 32768f, b.read()!!.samples[0], 1e-5f)
        assertNull(b.read())
        b.close()
        // empty data chunk
        val e = WavDecoder.open(ByteArrayInputStream(wav(data = ByteArray(0))))
        assertEquals(0f, e.durationSeconds!!, 0f)
        assertNull(e.read())
        e.close()
    }

    @Test fun errorsAndClosing() {
        fun expectError(name: String, bytes: ByteArray) {
            try { WavDecoder.open(ByteArrayInputStream(bytes)); fail("expected error: $name") }
            catch (e: TinyAsrException.AudioDecode) { assertEquals("AUDIO_DECODE", e.code); assertTrue(e.message!!.isNotEmpty()) }
        }
        expectError("empty", ByteArray(0))
        expectError("not riff", "hello world".toByteArray())
        expectError("not wave", "RIFF\u0000\u0000\u0000\u0000AVI ".toByteArray())
        // truncated header
        val valid = wav(data = pcm16(1, 2))
        expectError("truncated fmt", valid.copyOfRange(0, 20))
        expectError("unsupported tag", wav(formatTag = 2, data = pcm16(1)))
        expectError("unsupported bits", wav(bits = 4, data = byteArrayOf(1, 2)))
        expectError("bad channels", wav(channels = 0, data = pcm16(1)))
        expectError("missing data", valid.copyOfRange(0, 36) + "fmt ".toByteArray())
        // custom: no data chunk
        val noData = ByteArrayOutputStream().apply {
            write("RIFF".toByteArray()); write(ByteArray(4)); write("WAVE".toByteArray()); write("fmt ".toByteArray()); write(ByteArray(4)); write(ByteArray(16))
        }.toByteArray()
        expectError("no data chunk", noData)
        // closing propagates
        var closed = false
        val tracked = object : InputStream() {
            val inner = ByteArrayInputStream(valid)
            override fun read(): Int = inner.read()
            override fun read(b: ByteArray, off: Int, len: Int): Int = inner.read(b, off, len)
            override fun close() { closed = true }
        }
        val dec = WavDecoder.open(tracked)
        dec.close()
        assertTrue(closed)
        dec.close()
        assertTrue(closed)
    }

    @Test fun openFile() {
        val f = File.createTempFile("tinyasr-wav", ".wav")
        try {
            f.writeBytes(wav(data = pcm16(100, 200, 300)))
            val a = WavDecoder.openFile(f)
            assertEquals(3, a.read()!!.samples.size)
            a.close()
            val bad = File.createTempFile("tinyasr-bad", ".wav")
            bad.writeBytes("nope".toByteArray())
            try { WavDecoder.openFile(bad); fail() } catch (e: TinyAsrException.AudioDecode) {}
            val missing = File("/nonexistent/x.wav")
            try { WavDecoder.openFile(missing); fail() } catch (e: TinyAsrException.AudioDecode) { assertTrue(e.message!!.contains("read")) }
            bad.delete()
        } finally { f.delete() }
    }
}
