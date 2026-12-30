package com.tinyasr.sample

import androidx.compose.ui.text.style.TextDirection
import com.tinyasr.android.TinyAsrException
import org.junit.Assert.*
import org.junit.Test

class HelpersTest {
    @Test fun directionDetection() {
        assertTrue(isRtlText("سلام دنیا"))
        assertTrue(isRtlText("مرحبا بالعالم"))
        assertTrue(isRtlText("שלום"))
        assertFalse(isRtlText("Hello world"))
        assertFalse(isRtlText("日本語"))
        assertFalse(isRtlText("12345 ..."))
        assertFalse(isRtlText(""))
        assertFalse(isRtlText("Hello سلام"))
        assertTrue(isRtlText("۱۲۳ سلام"))
        assertEquals(TextDirection.Rtl, textDirectionFor("این سند"))
        assertEquals(TextDirection.Ltr, textDirectionFor("Hello"))
        assertTrue(isRtlText("اردو"))
        assertTrue(isRtlText("کوردی"))
    }

    @Test fun errorMessages() {
        assertTrue(friendlyErrorMessage(TinyAsrException.NativeLoad("x", null)).contains("loaded"))
        assertTrue(friendlyErrorMessage(TinyAsrException.UnsupportedAbi(listOf("mips"))).contains("architecture"))
        assertTrue(friendlyErrorMessage(TinyAsrException.UnsupportedLanguage("xx")).contains("xx"))
        assertTrue(friendlyErrorMessage(TinyAsrException.AmbiguousModel("fa", listOf(TinyAsrException.ModelCandidate("fa", "fa", "Persian")))).contains("Multiple installed models"))
        assertTrue(friendlyErrorMessage(TinyAsrException.UnsupportedDetectedLanguage("ca", 0.9f)).contains("ca"))
        assertTrue(friendlyErrorMessage(TinyAsrException.NoSpeechDetected()).contains("No speech"))
        assertTrue(friendlyErrorMessage(TinyAsrException.ModelMissing("fa")).contains("not installed"))
        assertTrue(friendlyErrorMessage(TinyAsrException.ModelDownload("fa", "net")).contains("Download failed"))
        assertTrue(friendlyErrorMessage(TinyAsrException.CorruptAsset("fa", "sha")).contains("damaged"))
        assertTrue(friendlyErrorMessage(TinyAsrException.ModelIncompatible("v")).contains("not compatible"))
        assertTrue(friendlyErrorMessage(TinyAsrException.AudioDecode("x")).contains("could not be decoded"))
        assertEquals("bad input", friendlyErrorMessage(TinyAsrException.InvalidInput("bad input")))
        assertTrue(friendlyErrorMessage(TinyAsrException.PermissionRequired()).contains("permission"))
        assertTrue(friendlyErrorMessage(TinyAsrException.InsufficientStorage(10, 2)).contains("storage"))
        assertTrue(friendlyErrorMessage(TinyAsrException.Inference("boom")).contains("boom"))
        assertTrue(friendlyErrorMessage(TinyAsrException.EngineClosed()).contains("closed"))
        assertTrue(friendlyErrorMessage(TinyAsrException.Busy("live")).contains("running"))
        for (e in listOf(
            TinyAsrException.NativeLoad("x", null), TinyAsrException.UnsupportedAbi(emptyList()),
            TinyAsrException.UnsupportedLanguage("x"), TinyAsrException.AmbiguousModel("x", emptyList()),
            TinyAsrException.UnsupportedDetectedLanguage("x", 0f),
            TinyAsrException.NoSpeechDetected(), TinyAsrException.ModelMissing("x"), TinyAsrException.ModelDownload("x", "m"),
            TinyAsrException.CorruptAsset("x", "r"), TinyAsrException.ModelIncompatible("r"), TinyAsrException.AudioDecode("m"),
            TinyAsrException.InvalidInput("m"), TinyAsrException.PermissionRequired(), TinyAsrException.InsufficientStorage(1, 0),
            TinyAsrException.Inference("m"), TinyAsrException.EngineClosed(), TinyAsrException.Busy("x"),
        )) assertTrue(e.code.isNotEmpty())
    }

    @Test fun byteFormatting() {
        assertEquals("512 B", formatBytes(512))
        assertEquals("1.0 KB", formatBytes(1024))
        assertEquals("1.5 KB", formatBytes(1536))
        assertEquals("1.0 MB", formatBytes(1024 * 1024))
        assertEquals("1.50 GB", formatBytes(3L * 512 * 1024 * 1024))
    }
}
