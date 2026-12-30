package com.tinyasr.android.internal.audio

import java.io.Closeable

/** Blocking mono PCM16 capture source (microphone on Android, deterministic source in tests). */
internal interface AudioCapture : Closeable {
    val sampleRate: Int
    fun start()
    /** Reads up to buffer.size samples; returns sample count (0 or negative on end/error). */
    fun read(buffer: ShortArray): Int
}
