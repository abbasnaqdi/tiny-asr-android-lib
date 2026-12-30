package com.tinyasr.android

import com.tinyasr.android.internal.EngineCoordinator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.text.Normalizer

/**
 * Real-inference validation across language families and script variants using FLEURS clips.
 * Languages whose model/sample files are absent from the test asset cache are reported as skipped;
 * the default smoke assets cover fa + en; `tools/fetch_test_assets.py` adds more.
 */
class MultilingualHostTest {
    private data class Case(
        val language: String, val pack: String, val sampleLang: String,
        val script: IntRange, val expectedAny: List<String>, val minWords: Int = 1,
    )

    private val cases = listOf(
        Case("fa", "fa", "fa", 0x0600..0x06FF, listOf("سند", "فلسطین", "مرزبندی")),
        Case("en", "en-ru-uk", "en", 0x0041..0x007A, listOf("communication", "channels", "styles", "west")),
        Case("zh-Hans", "zh", "zh", 0x4E00..0x9FFF, listOf("告别", "篇章", "开始", "结束")),
        Case("ja", "ja", "ja", 0x3040..0x30FF, listOf("インターネット", "検索", "企業", "住所")),
        Case("de", "fr-de", "de", 0x0041..0x007A, listOf("aussichten", "hongkong", "koWloon", "insel", "ufer")),
        Case("ar", "ar", "ar", 0x0600..0x06FF, listOf("المحيط", "عاصفة", "الأطلسي", "الأعاصير")),
        Case("hi", "hi-mr-ur", "hi", 0x0900..0x097F, listOf("अणुओं", "केंद्रक", "अस्थिर", "टूटने", "झटके")),
    )

    private fun stripMarks(s: String): String {
        val n = Normalizer.normalize(s, Normalizer.Form.NFKD)
        val sb = StringBuilder()
        for (c in n) if (Character.getType(c) != Character.NON_SPACING_MARK.toInt()) sb.append(c)
        return sb.toString().lowercase()
    }

    private fun available(lang: String, pack: String): Boolean {
        val sample = TestAssets.dir.resolve("samples/$lang/${lang}_0.wav")
        val model = TestAssets.modelsDir.resolve("$pack.tzf")
        return sample.isFile && model.isFile
    }

    @Test fun representativeLanguagesScriptsAndWords() = runBlocking {
        val report = StringBuilder()
        var ran = 0
        for (c in cases) {
            if (!available(c.sampleLang, c.pack)) {
                report.append("SKIP ${c.language}: missing model ${c.pack}.tzf or sample ${c.sampleLang}\n")
                continue
            }
            val harness = TestHarness(newTempDir("tinyasr-multi"))
            try {
                harness.install(listOf(c.pack, "vad"))
                val engine: EngineCoordinator = harness.engine(TinyAsrConfig(language = Language.of(c.language), paragraphing = false, threads = Threading.Fixed(4)))
                engine.prepare()
                val res = engine.transcribe(TestAssets.sample(c.sampleLang).wav)
                report.append("LANG ${c.language} (${c.pack}): ${res.text}\n")
                assertTrue("${c.language}: empty text", res.text.isNotBlank())
                assertTrue("${c.language}: expected script for ${res.text}", res.text.any { ch -> ch.code in c.script })
                assertTrue("${c.language}: expected ${c.minWords} words, got ${res.words.size}", res.words.size >= c.minWords)
                val norm = stripMarks(res.text)
                assertTrue("${c.language}: none of ${c.expectedAny} in ${res.text}", c.expectedAny.any { norm.contains(stripMarks(it)) })
                assertEquals(c.language.split('-').first(), res.language.code.split('-').first().replace("_", "-").lowercase().let { if (it == "sr") "sr" else it })
                ran++
                engine.close()
            } finally { harness.close() }
        }
        println("MULTILINGUAL REPORT\n$report")
        assertTrue("expected at least fa/en to run", ran >= 2)
    }

    @Test fun scriptVariantsAndLid() = runBlocking {
        if (available("zh", "zh")) {
            val h = TestHarness(newTempDir("tinyasr-variant"))
            try {
                h.install(listOf("zh", "vad"))
                val engine = h.engine(TinyAsrConfig(language = Language.of("zh-Hans"), paragraphing = false, threads = Threading.Fixed(4)))
                val hans = engine.transcribe(TestAssets.sample("zh").wav)
                val hant = engine.transcribe(TestAssets.sample("zh").wav, TranscribeOptions(language = Language.of("zh-Hant")))
                println("VARIANT zh-Hans: ${hans.text}\nVARIANT zh-Hant: ${hant.text}")
                assertTrue(hans.text.isNotBlank() && hant.text.isNotBlank())
                assertTrue("Hans should use simplified chars: ${hans.text}", hans.text.any { it in "这结束开个" })
                assertTrue("Hant should use traditional chars: ${hant.text}", hant.text.any { it in "這結束開個" })
                assertTrue("zh-Hant units are per character", hant.words.size > 10 && hant.words.any { it.join })
                engine.close()
            } finally { h.close() }
        }
    }

    @Test fun lidAcrossFetchedLanguages() = runBlocking {
        val expected = mapOf("en" to "en", "fa" to "fa", "ja" to "ja", "de" to "de", "ar" to "ar", "hi" to "hi", "zh" to "zh")
        val report = StringBuilder()
        val h = TestHarness(newTempDir("tinyasr-lid"))
        try {
            h.install(listOf("vad", "tinylid"))
            val engine = h.engine(TinyAsrConfig(language = Language.AUTO, networkAllowed = false))
            // Detect via low-level LID through engine by transcribing requires packs; call bridge directly instead.
            val lidPath = TestAssets.requireModel("tinylid.bin").path
            val vadPath = TestAssets.requireModel("silero_vad.onnx").path
            val lid = h.native.lidLoad(lidPath, vadPath, 2)
            try {
                for ((lang, want) in expected) {
                    val sample = TestAssets.dir.resolve("samples/$lang/${lang}_0.wav")
                    if (!sample.isFile) continue
                    val pcm = readWavFloat(sample)
                    val raw = h.native.lidDetect(lid, pcm, 0, pcm.size)
                    report.append("LID $lang -> $raw\n")
                    val detected = raw?.split('\t')?.first()
                    assertEquals("LID for $lang", want, detected)
                }
            } finally { h.native.lidFree(lid) }
            engine.close()
        } finally { h.close() }
        println("LID REPORT\n$report")
    }
}
