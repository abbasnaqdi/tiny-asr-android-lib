package com.tinyasr.android.internal

internal data class LidDetection(val code: String, val confidence: Float)

internal fun parseLidDetect(raw: String?): LidDetection? {
    if (raw == null) return null
    val parts = raw.split('\t')
    if (parts.size != 2) throw NativeFailure("invalid LID result: $raw")
    val p = parts[1].toFloatOrNull() ?: throw NativeFailure("invalid LID confidence: $raw")
    return LidDetection(parts[0], p)
}

/** Growable bounded float buffer used for LID pre-roll audio. */
internal class FloatBuffer(private val maxSamples: Int) {
    private var data = FloatArray(minOf(4096, maxSamples.coerceAtLeast(1)))
    var size: Int = 0
        private set

    fun isEmpty(): Boolean = size == 0

    /** Appends as many samples as fit; returns how many were actually appended. */
    fun append(samples: FloatArray, offset: Int, count: Int): Int {
        val room = maxSamples - size
        val n = minOf(room, count)
        if (n <= 0) return 0
        if (size + n > data.size) {
            var cap = data.size
            while (cap < size + n) cap *= 2
            data = data.copyOf(minOf(cap, maxSamples))
        }
        System.arraycopy(samples, offset, data, size, n)
        size += n
        return n
    }

    val capacity: Int get() = maxSamples

    fun toArray(): FloatArray = data.copyOf(size)

    fun clear() { size = 0 }

    /** Appends newest samples, dropping the oldest ones when the buffer would overflow. */
    fun appendDropOldest(samples: FloatArray, offset: Int, count: Int) {
        val n = count
        if (n <= 0) return
        if (n >= maxSamples) {
            val start = offset + (n - maxSamples)
            data = samples.copyOfRange(start, start + maxSamples)
            size = maxSamples
            return
        }
        val overflow = size + n - maxSamples
        if (overflow > 0) {
            System.arraycopy(data, overflow, data, 0, size - overflow)
            size -= overflow
        }
        append(samples, offset, n)
    }
}
