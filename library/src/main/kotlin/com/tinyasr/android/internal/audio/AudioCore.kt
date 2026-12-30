package com.tinyasr.android.internal.audio

import android.net.Uri
import com.tinyasr.android.TinyAsrException
import java.io.Closeable
import java.io.File
import java.io.InputStream

/** Mono float PCM chunk at [sampleRate] Hz (values in [-1, 1]). */
internal class PcmChunk(val samples: FloatArray, val sampleRate: Int)

/** Sequential decoded audio source; [read] returns null at end of stream. */
internal interface DecodedAudio : Closeable {
    val sourceRate: Int
    val durationSeconds: Float?
    fun read(): PcmChunk?
}

/** Opens audio inputs as decoded mono float PCM at their source sample rate. */
internal interface AudioDecoder {
    fun openFile(file: File): DecodedAudio
    fun openStream(input: InputStream): DecodedAudio
    fun openUri(uri: Uri): DecodedAudio = throw TinyAsrException.AudioDecode("URI input is not supported by this decoder")
}
