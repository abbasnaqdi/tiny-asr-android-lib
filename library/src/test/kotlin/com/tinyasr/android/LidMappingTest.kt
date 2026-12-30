package com.tinyasr.android

import com.tinyasr.android.internal.*
import org.junit.Assert.*
import org.junit.Test

class LidMappingTest {
    private val catalog = CatalogParser.loadEmbedded()

    @Test fun mapsDetectionsToPacks() {
        assertEquals("en-ru-uk", catalog.resolveDetected(LidDetection("en", 0.9f)).pack.id)
        assertEquals("fa", catalog.resolveDetected(LidDetection("fa", 0.9f)).pack.id)
        assertEquals("zh-Hans", catalog.resolveDetected(LidDetection("zh", 0.9f)).language.code)
        assertEquals("uz-Latn", catalog.resolveDetected(LidDetection("uz", 0.9f)).language.code)
        assertEquals("ku-Sorani", catalog.resolveDetected(LidDetection("ckb", 0.9f)).language.code)
        assertEquals("ku-Kurmanji", catalog.resolveDetected(LidDetection("kmr", 0.9f)).language.code)
        assertEquals("no-Bokmål", catalog.resolveDetected(LidDetection("no", 0.9f)).language.code)
        assertEquals("ja", catalog.resolveDetected(LidDetection("ja", 0.9f)).language.code)
        for (code in catalog.lid.asrSupported) {
            assertNotNull(code, catalog.resolveDetected(LidDetection(code, 0.5f)))
        }
        for (code in catalog.lid.asrUnsupported) {
            try { catalog.resolveDetected(LidDetection(code, 0.8f)); fail("expected unsupported for $code") }
            catch (e: TinyAsrException.UnsupportedDetectedLanguage) {
                assertEquals(code, e.detectedCode); assertEquals(0.8f, e.confidence, 0f); assertEquals("UNSUPPORTED_DETECTED_LANGUAGE", e.code)
            }
        }
        try { catalog.resolveDetected(LidDetection("other", 0.4f)); fail() } catch (e: TinyAsrException.UnsupportedDetectedLanguage) { assertEquals("other", e.detectedCode) }
        try { catalog.resolveDetected(LidDetection("zz", 0.4f)); fail() } catch (e: TinyAsrException.UnsupportedDetectedLanguage) {}
        assertNull(parseLidDetect(null))
        assertEquals(LidDetection("fa", 0.9759f), parseLidDetect("fa\t0.9759"))
        try { parseLidDetect("broken"); fail() } catch (e: NativeFailure) { assertTrue(e.detail.contains("invalid LID")) }
        try { parseLidDetect("fa\tnan?"); fail() } catch (e: NativeFailure) { assertTrue(e.detail.contains("confidence")) }
    }
}
