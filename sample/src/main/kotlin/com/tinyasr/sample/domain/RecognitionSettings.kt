package com.tinyasr.sample.domain

import com.tinyasr.android.ListeningOptions
import com.tinyasr.android.RecognitionMode
import com.tinyasr.android.Threading
import com.tinyasr.android.TranscribeOptions

/**
 * Recognition options chosen in the sample UI. Defaults are the recommended best settings:
 * paragraphing on, low-CPU off, Balanced accuracy, automatic beam width and threads.
 */
data class RecognitionSettings(
    val paragraphing: Boolean = true,
    val lowCpu: Boolean = false,
    val beamWidth: Int = 0,
    val threads: Int = 0,
    val recognitionMode: RecognitionMode = RecognitionMode.Balanced,
) {
    /** Per-call beam override: explicit value, else the accuracy preset (null = engine default 4). */
    fun beamOverride(): Int? {
        if (beamWidth != 0) return beamWidth.coerceIn(1, 8)
        return when (recognitionMode) {
            RecognitionMode.Fast -> 1
            RecognitionMode.Balanced -> null
            RecognitionMode.Accurate -> 8
        }
    }

    fun effectiveLowCpu(): Boolean = lowCpu || recognitionMode == RecognitionMode.Fast

    fun threading(): Threading = if (threads > 0) Threading.Fixed(threads.coerceIn(1, 8)) else Threading.Auto

    fun transcribeOptions(): TranscribeOptions = TranscribeOptions(
        beamWidth = beamOverride(),
        paragraphing = paragraphing,
    )

    fun listeningOptions(): ListeningOptions = ListeningOptions(
        beamWidth = beamOverride(),
        lowCpuMode = effectiveLowCpu(),
        paragraphing = paragraphing,
    )

    fun withParagraphing(value: Boolean) = copy(paragraphing = value)
    fun withLowCpu(value: Boolean) = copy(lowCpu = value)
    fun withBeamWidth(value: Int) = copy(beamWidth = value.coerceIn(0, 8))
    fun withThreads(value: Int) = copy(threads = value.coerceIn(0, 8))
    fun withRecognitionMode(value: RecognitionMode) = copy(recognitionMode = value)
}
