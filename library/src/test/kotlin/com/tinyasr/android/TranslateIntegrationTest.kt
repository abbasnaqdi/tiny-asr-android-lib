package com.tinyasr.android

import com.tinyasr.android.internal.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File

class TranslateIntegrationTest {
    private val catalog = TranslateCatalogParser.loadEmbedded()
    private val bridge = JniTranslateBridge

    private fun files(src: String, tgt: String): TranslateFiles {
        fun f(name: String) = TestAssets.requireTranslate("$name.ttpack")
        return TranslateFiles(TestAssets.requireTranslate("core.ttpack"), f(src), f("${src}_in"), f(tgt), f("${tgt}_out"))
    }

    @Before fun setUp() { NativeLibraries.ensureLoaded() }

    @Test fun nativeBridgeVersionErrorsAndHandles() {
        assertEquals(3, bridge.version())
        assertTrue(bridge.pinCurrentThreadToBigCores() >= 0)
        bridge.free(0)
        try { bridge.translate(0, "hello", 4, false, 0, 0.6f, 0); fail() } catch (e: NativeFailure) { assertTrue(e.detail.contains("closed")) }
        val dir = newTempDir("tt-bridge")
        val bad = File(dir, "bad.ttpack").apply { writeText("bad") }
        try { bridge.load(bad.path, bad.path, bad.path, bad.path, bad.path, 1); fail() } catch (e: NativeFailure) { assertTrue(e.detail, e.detail.isNotEmpty()) }
        try { bridge.load("/no/core", "/no/a", "/no/b", "/no/c", "/no/d", 1); fail() } catch (e: NativeFailure) { assertTrue(e.detail.contains("missing") || e.detail.contains("cannot") || e.detail.contains("translate")) }
        dir.deleteRecursively()
    }

    @Test fun faToEnAndEnToFaHighAccuracy() = runBlocking {
        val faEn = TranslateCoordinator(
            TranslateConfig(sourceLanguage = Language.PERSIAN, targetLanguage = Language.ENGLISH, models = files("fa", "en"), threads = Threading.Fixed(2)),
            catalog, bridge,
        )
        try {
            faEn.prepare()
            assertTrue(faEn.isPrepared)
            assertEquals("fa", faEn.preparedPair!!.source.code)
            assertEquals("en", faEn.preparedPair!!.target.code)
            val en = faEn.translate("سلام، حال شما چطور است؟ امیدوارم خوب باشی.")
            assertTrue(en, en.contains("Hello", ignoreCase = true) && en.contains("well", ignoreCase = true))
            val enGreedy = faEn.translate("سلام، حال شما چطور است؟ امیدوارم خوب باشی.", TranslateOptions(beamWidth = 1))
            assertTrue(enGreedy.contains("Hello", ignoreCase = true))
            val html = faEn.translate("Hello <b>world</b>", TranslateOptions(isHtml = true))
            assertTrue(html, html.contains("<b>") && html.contains("</b>"))
            faEn.unload()
            assertFalse(faEn.isPrepared)
            assertNull(faEn.preparedPair)
            val again = faEn.translate("لطفاً این پیام را برای من ترجمه کن.")
            assertTrue(again, again.contains("translate", ignoreCase = true) && again.contains("message", ignoreCase = true))
            faEn.switchPair(Language.PERSIAN, Language.ENGLISH)
            assertEquals("fa", faEn.currentSource.code)
            assertEquals("en", faEn.currentTarget.code)
            try { faEn.switchPair(Language.ENGLISH, Language.PERSIAN); fail() } catch (e: TinyAsrException.ModelMissing) {
                assertTrue(e.message!!.contains("en->fa"))
            }
        } finally { faEn.close() }
    }

    @Test fun switchPairRealPacksBothDirections() = runBlocking {
        val source = object : TranslateModelSource {
            override suspend fun resolve(source: Language, target: Language): TranslateFiles? {
                val s = catalog.resolve(source)?.code ?: return null
                val t = catalog.resolve(target)?.code ?: return null
                return files(s, t)
            }
        }
        val tr = TranslateCoordinator(
            TranslateConfig(sourceLanguage = Language.ENGLISH, targetLanguage = Language.PERSIAN, modelSource = source, threads = Threading.Fixed(2)),
            catalog, bridge,
        )
        try {
            tr.prepare()
            val fa = tr.translate("Hello, how are you today? I hope you are doing well.")
            assertTrue(fa, fa.contains("سلام") && fa.contains("خوب"))
            tr.switchPair(Language.PERSIAN, Language.ENGLISH)
            tr.switchPair(Language.PERSIAN, Language.ENGLISH) // no-op reload avoided
            val en = tr.translate("لطفاً این پیام را برای من ترجمه کن.")
            assertTrue(en, en.contains("translate", ignoreCase = true) && en.contains("message", ignoreCase = true))
            tr.switchPair(Language.ENGLISH, Language.PERSIAN)
            val fa2 = tr.translate("The weather is really nice today.", TranslateOptions(beamWidth = 2))
            assertTrue(fa2, fa2.contains("هوا"))
            assertEquals("", tr.translate(""))
        } finally { tr.close() }
    }
}
