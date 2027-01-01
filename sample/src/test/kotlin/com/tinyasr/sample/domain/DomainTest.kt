package com.tinyasr.sample.domain

import com.tinyasr.android.ListeningOptions
import com.tinyasr.android.RecognitionMode
import com.tinyasr.android.Threading
import com.tinyasr.android.TranscribeOptions
import org.junit.Assert.*
import org.junit.Test

class DomainTest {
    @Test fun joinTranscriptRules() {
        assertEquals("", Transcript.join("", ""))
        assertEquals("hello", Transcript.join("", "hello"))
        assertEquals("hello", Transcript.join("hello", ""))
        assertEquals("hello world", Transcript.join("hello", "world"))
        assertEquals("hello world", Transcript.join("hello ", "world"))
        assertEquals("hello world", Transcript.join("hello", " world"))
    }

    @Test fun rtlHeuristics() {
        assertTrue(Transcript.isRtl("سلام دنیا"))
        assertTrue(Transcript.isRtl("مرحبا بالعالم"))
        assertTrue(Transcript.isRtl("שלום"))
        assertFalse(Transcript.isRtl("Hello world"))
        assertFalse(Transcript.isRtl("日本語"))
        assertFalse(Transcript.isRtl("12345 ..."))
        assertFalse(Transcript.isRtl(""))
        assertFalse(Transcript.isRtl("Hello سلام"))
        assertTrue(Transcript.isRtl("۱۲۳ سلام"))
        assertTrue(Transcript.isRtl("اردو"))
        assertTrue(Transcript.isRtl("کوردی"))
        assertFalse(Transcript.isRtl("Привет"))
        assertFalse(Transcript.isRtl("你好"))
        assertFalse(Transcript.isRtl("안녕"))
        assertFalse(Transcript.isRtl("हिन्दी"))
    }

    @Test fun byteFormatting() {
        assertEquals("512 B", Transcript.formatBytes(512))
        assertEquals("1.0 KB", Transcript.formatBytes(1024))
        assertEquals("1.5 KB", Transcript.formatBytes(1536))
        assertEquals("1.0 MB", Transcript.formatBytes(1024 * 1024))
        assertEquals("1.50 GB", Transcript.formatBytes(3L * 512 * 1024 * 1024))
    }

    @Test fun recognitionSettingsDefaultsAreRecommended() {
        val s = RecognitionSettings()
        assertTrue(s.paragraphing)
        assertFalse(s.lowCpu)
        assertEquals(0, s.beamWidth)
        assertEquals(0, s.threads)
        assertEquals(RecognitionMode.Balanced, s.recognitionMode)
        assertNull(s.beamOverride())
        assertFalse(s.effectiveLowCpu())
        assertEquals(Threading.Auto, s.threading())
        assertEquals(TranscribeOptions(beamWidth = null, paragraphing = true), s.transcribeOptions())
        assertEquals(ListeningOptions(beamWidth = null, lowCpuMode = false, paragraphing = true), s.listeningOptions())
    }

    @Test fun recognitionModesMapToRealLibraryOptions() {
        assertEquals(1, RecognitionSettings(recognitionMode = RecognitionMode.Fast).beamOverride())
        assertTrue(RecognitionSettings(recognitionMode = RecognitionMode.Fast).effectiveLowCpu())
        assertNull(RecognitionSettings(recognitionMode = RecognitionMode.Balanced).beamOverride())
        assertEquals(8, RecognitionSettings(recognitionMode = RecognitionMode.Accurate).beamOverride())
        assertFalse(RecognitionSettings(recognitionMode = RecognitionMode.Accurate).effectiveLowCpu())
        // Explicit beam overrides the preset; low CPU toggle is respected.
        assertEquals(3, RecognitionSettings(beamWidth = 3, recognitionMode = RecognitionMode.Accurate).beamOverride())
        assertTrue(RecognitionSettings(lowCpu = true).effectiveLowCpu())
        assertEquals(Threading.Fixed(2), RecognitionSettings(threads = 2).threading())
        assertEquals(TranscribeOptions(beamWidth = 8, paragraphing = false),
            RecognitionSettings(recognitionMode = RecognitionMode.Accurate, paragraphing = false).transcribeOptions())
        assertEquals(ListeningOptions(beamWidth = 1, lowCpuMode = true, paragraphing = true),
            RecognitionSettings(recognitionMode = RecognitionMode.Fast).listeningOptions())
        assertEquals(ListeningOptions(beamWidth = 8, lowCpuMode = false, paragraphing = false),
            RecognitionSettings(recognitionMode = RecognitionMode.Accurate, paragraphing = false).listeningOptions())
    }

    @Test fun settingsWithersCoerceBounds() {
        val base = RecognitionSettings()
        assertTrue(base.withParagraphing(false).paragraphing == false)
        assertTrue(base.withLowCpu(true).lowCpu)
        assertEquals(8, base.withBeamWidth(99).beamWidth)
        assertEquals(0, base.withBeamWidth(-5).beamWidth)
        assertEquals(8, base.withThreads(99).threads)
        assertEquals(0, base.withThreads(-1).threads)
        assertEquals(RecognitionMode.Fast, base.withRecognitionMode(RecognitionMode.Fast).recognitionMode)
        assertEquals(Threading.Fixed(1), RecognitionSettings(threads = 1).threading())
    }

    @Test fun languageAndThemeEnums() {
        assertEquals(AppLanguage.English, AppLanguage.fromCode(null))
        assertEquals(AppLanguage.English, AppLanguage.fromCode("xx"))
        assertEquals(AppLanguage.Persian, AppLanguage.fromCode("fa"))
        assertEquals("en", AppLanguage.English.code)
        assertEquals("fa", AppLanguage.Persian.code)
        assertEquals(3, ThemeMode.entries.size)
    }
}
