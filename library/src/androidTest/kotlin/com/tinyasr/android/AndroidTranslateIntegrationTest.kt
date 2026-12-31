package com.tinyasr.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class AndroidTranslateIntegrationTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File("/data/local/tmp/tinyasr/translate")
    private val catalog = loadTinyTranslateCatalog()

    private fun f(name: String): File = File(dir, name).also { assertTrue("missing device translate asset ${it.path}", it.isFile) }
    private fun files(src: String, tgt: String) = TranslateFiles(
        core = f("core.ttpack"), source = f("$src.ttpack"), sourceInput = f("${src}_in.ttpack"),
        target = f("$tgt.ttpack"), targetOutput = f("${tgt}_out.ttpack"),
    )

    @Test fun catalogEmbeddedOnAndroid() {
        assertEquals(82, catalog.languages.size)
        assertEquals(247, catalog.assets.size)
        assertEquals("7a5531ca12c0712394664dd7dc9f94d888c9a6c5", catalog.upstream.revision)
        assertEquals("fa", catalog.language("fa-IR")!!.code)
        assertEquals(listOf("core", "tt_fa", "tt_fa_in", "tt_en", "tt_en_out"), catalog.assetsFor(catalog.resolve(Language.PERSIAN)!!, catalog.resolve(Language.ENGLISH)!!).map { it.id })
    }

    @Test fun realPersianEnglishTranslationBothDirectionsOnAndroid() = runBlocking {
        val engine = TinyTranslate.create(
            context,
            TranslateConfig(sourceLanguage = Language.PERSIAN, targetLanguage = Language.ENGLISH, models = files("fa", "en"), threads = Threading.Fixed(2)),
        )
        try {
            engine.prepare()
            assertTrue(engine.isPrepared)
            assertEquals("fa", engine.preparedPair!!.source.code)
            assertEquals("en", engine.preparedPair!!.target.code)
            val en = engine.translate("سلام، حال شما چطور است؟ امیدوارم خوب باشی.")
            assertTrue(en, en.contains("Hello", ignoreCase = true) && en.contains("well", ignoreCase = true))
            val greedy = engine.translate("لطفاً این پیام را برای من ترجمه کن.", TranslateOptions(beamWidth = 1))
            assertTrue(greedy, greedy.contains("translate", ignoreCase = true) && greedy.contains("message", ignoreCase = true))
            assertEquals("", engine.translate(""))
            engine.unload()
            assertFalse(engine.isPrepared)
            val again = engine.translate("امروز هوا خیلی خوب است.")
            assertTrue(again, again.contains("weather", ignoreCase = true) || again.contains("nice", ignoreCase = true))
        } finally { engine.close() }
    }

    @Test fun switchPairAndErrorsOnAndroid() = runBlocking {
        val source = object : TranslateModelSource {
            override suspend fun resolve(source: Language, target: Language): TranslateFiles? {
                val s = catalog.resolve(source)?.code ?: return null
                val t = catalog.resolve(target)?.code ?: return null
                return files(s, t)
            }
        }
        val engine = TinyTranslate.create(
            context,
            TranslateConfig(sourceLanguage = Language.ENGLISH, targetLanguage = Language.PERSIAN, modelSource = source, threads = Threading.Fixed(2)),
        )
        try {
            engine.prepare()
            val fa = engine.translate("Hello, how are you today? I hope you are doing well.")
            assertTrue(fa, fa.contains("سلام") && fa.contains("خوب"))
            engine.switchPair(Language.PERSIAN, Language.ENGLISH)
            assertEquals("fa", engine.currentSource.code)
            assertEquals("en", engine.currentTarget.code)
            val en = engine.translate("لطفاً این پیام را برای من ترجمه کن.")
            assertTrue(en, en.contains("translate", ignoreCase = true) && en.contains("message", ignoreCase = true))
            try { engine.switchPair(Language.PERSIAN, Language.PERSIAN); fail() } catch (e: TinyAsrException.InvalidInput) { assertTrue(e.message!!.contains("differ")) }
            try { engine.switchPair(Language.of("xx"), Language.ENGLISH); fail() } catch (e: TinyAsrException.UnsupportedLanguage) { assertEquals("xx", e.languageCode) }
            try { engine.translate("x", TranslateOptions(beamWidth = 9)); fail() } catch (e: TinyAsrException.InvalidInput) {}
            engine.unload()
            engine.unload()
        } finally { engine.close() }
    }

    @Test fun validationAndMissingFilesAreTypedOnAndroid() = runBlocking {
        try {
            TinyTranslate.create(context, TranslateConfig(sourceLanguage = Language.PERSIAN, targetLanguage = Language.PERSIAN, models = files("fa", "en")))
            fail()
        } catch (e: TinyAsrException.InvalidInput) { assertTrue(e.message!!.contains("differ")) }
        try {
            TinyTranslate.create(context, TranslateConfig(sourceLanguage = Language.of("xx"), targetLanguage = Language.ENGLISH, models = files("fa", "en")))
            fail()
        } catch (e: TinyAsrException.UnsupportedLanguage) { assertEquals("xx", e.languageCode) }
        try {
            TinyTranslate.create(context, TranslateConfig(sourceLanguage = Language.PERSIAN, targetLanguage = Language.ENGLISH))
            fail()
        } catch (e: TinyAsrException.InvalidInput) { assertTrue(e.message!!.contains("modelSource")) }
        val missing = TinyTranslate.create(
            context,
            TranslateConfig(sourceLanguage = Language.PERSIAN, targetLanguage = Language.ENGLISH, models = TranslateFiles(File("/no/core"), File("/no/a"), File("/no/b"), File("/no/c"), File("/no/d"))),
        )
        try {
            try { missing.prepare(); fail() } catch (e: TinyAsrException.ModelMissing) { assertTrue(e.assetId.contains("core")) }
        } finally { missing.close() }
        val none = TinyTranslate.create(
            context,
            TranslateConfig(sourceLanguage = Language.ENGLISH, targetLanguage = Language.PERSIAN, modelSource = object : TranslateModelSource {
                override suspend fun resolve(source: Language, target: Language): TranslateFiles? = null
            }),
        )
        try {
            try { none.prepare(); fail() } catch (e: TinyAsrException.ModelMissing) { assertTrue(e.assetId.contains("en->fa")) }
            none.unload()
        } finally { none.close() }
        // invalid native file format via direct public path: corrupt local files
        val badDir = File(context.cacheDir, "bad-tt")
        badDir.mkdirs()
        val bad = File(badDir, "bad.ttpack").apply { writeText("not a pack") }
        val corrupt = TinyTranslate.create(
            context,
            TranslateConfig(sourceLanguage = Language.PERSIAN, targetLanguage = Language.ENGLISH, models = TranslateFiles(bad, bad, bad, bad, bad)),
        )
        try {
            try { corrupt.prepare(); fail() } catch (e: TinyAsrException.ModelIncompatible) { assertTrue(e.reason.isNotBlank()) }
        } finally { corrupt.close(); badDir.deleteRecursively() }
    }
}
