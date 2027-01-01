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

    @Test fun floatBufferAppendCapacityAndDropOldest() {
        val b = FloatBuffer(4)
        assertTrue(b.isEmpty())
        assertEquals(4, b.capacity)
        assertEquals(0, b.append(FloatArray(2), 0, 0))
        assertEquals(4, b.append(floatArrayOf(1f, 2f, 3f, 4f), 0, 4))
        assertFalse(b.isEmpty())
        assertEquals(0, b.append(floatArrayOf(9f), 0, 1))
        assertArrayEquals(floatArrayOf(1f, 2f, 3f, 4f), b.toArray(), 0f)
        // Partial overflow drops exactly the oldest samples.
        b.appendDropOldest(floatArrayOf(5f, 6f), 0, 2)
        assertArrayEquals(floatArrayOf(3f, 4f, 5f, 6f), b.toArray(), 0f)
        // Dropping more than capacity keeps only the newest maxSamples window.
        b.appendDropOldest(floatArrayOf(7f, 8f, 9f, 10f, 11f, 12f), 0, 6)
        assertArrayEquals(floatArrayOf(9f, 10f, 11f, 12f), b.toArray(), 0f)
        // No-op counts <= 0 leave the buffer unchanged.
        b.appendDropOldest(floatArrayOf(1f), 0, 0)
        assertArrayEquals(floatArrayOf(9f, 10f, 11f, 12f), b.toArray(), 0f)
        // Growth path beyond initial backing allocation with a large cap.
        val big = FloatBuffer(6000)
        val chunk = FloatArray(5000) { it.toFloat() }
        assertEquals(5000, big.append(chunk, 0, 5000))
        big.clear()
        assertTrue(big.isEmpty())
        assertEquals(0, big.toArray().size)
    }
}
