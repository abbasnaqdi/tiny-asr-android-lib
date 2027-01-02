package com.tinyasr.sample.data.model

import org.junit.Assert.*
import org.junit.Test

class DownloadMirrorsTest {
    @Test fun speechAndTranslateMirrorsIncludeRepoAndPublicProxies() {
        val hf = "https://huggingface.co/TelegramMessenger/TinyASR/resolve/rev/models/"
        val speech = DownloadMirrors.candidates("en-ru-uk", hf)
        assertEquals(hf, speech.first())
        assertTrue(speech.contains(DownloadMirrors.REPO_RAW_ROOT + "speech/"))
        assertTrue(speech.any { it.startsWith("https://ghproxy.net/") && it.contains("/mirrors/speech/") })
        assertTrue(speech.any { it.startsWith("https://gh-proxy.com/") && it.contains("/mirrors/speech/") })
        assertTrue(speech.any { it.contains("cdn.jsdelivr.net/gh/abbasnaqdi/tiny-asr-android-lib@main/mirrors/speech/") })
        assertTrue(speech.any { it.contains("raw.githack.com/abbasnaqdi/tiny-asr-android-lib/main/mirrors/speech/") })
        assertTrue(speech.any { it.startsWith("https://hf.co/") })
        assertTrue(speech.any { it.startsWith("https://hf-mirror.com/") })
        // Non-mirrored speech assets still get official aliases but not our repo mirror.
        val other = DownloadMirrors.candidates("am", hf)
        assertFalse(other.any { it.contains("/mirrors/speech/") })
        assertTrue(other.any { it.startsWith("https://hf.co/") })
        assertEquals(other.size, other.toSet().size)

        val raw = "https://raw.githubusercontent.com/dkaraush/tinytranslate/rev/models/"
        val trans = DownloadMirrors.candidates("core", raw)
        assertEquals(raw, trans.first())
        assertTrue(trans.contains(DownloadMirrors.REPO_RAW_ROOT + "translate/"))
        assertTrue(trans.any { it.startsWith("https://ghproxy.net/") && it.contains("/mirrors/translate/") })
        assertTrue(trans.any { it.startsWith("https://ghproxy.net/$raw") })
        assertTrue(trans.any { it.startsWith("https://raw.githack.com/dkaraush/tinytranslate/rev/models/") })
        assertTrue(trans.any { it.startsWith("https://cdn.jsdelivr.net/gh/dkaraush/tinytranslate@rev/models/") })
        val transOther = DownloadMirrors.candidates("tt_de", raw)
        assertFalse(transOther.any { it.contains("/mirrors/translate/") })
        assertTrue(transOther.any { it.startsWith("https://ghproxy.net/$raw") })
        // Unknown local/primary URLs are used unchanged.
        assertEquals(listOf("http://127.0.0.1:9/"), DownloadMirrors.candidates("p1", "http://127.0.0.1:9/"))
    }
}
