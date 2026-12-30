package com.tinyasr.android

import com.tinyasr.android.internal.*
import org.junit.Assert.*
import org.junit.Test

class CatalogTest {
    private val catalog = CatalogParser.loadEmbedded()

    @Test fun catalogCountsAndIntegrity() {
        assertEquals(38, catalog.packs.size)
        assertEquals(100, catalog.allLanguageEntries.size)
        assertEquals(94, catalog.languages.size)
        assertEquals(73, catalog.languages.map { it.baseCode }.distinct().size)
        assertEquals(38, catalog.packs.map { it.id }.distinct().size)
        assertEquals("c2e03f26442ab2e4b9e14c3919a85eede2f86d84", catalog.upstream.revision)
        assertEquals("0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239", catalog.upstream.modelRevision)
        assertTrue(catalog.upstream.downloadBase.startsWith("https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/"))
        for (lang in catalog.allLanguageEntries) {
            assertTrue(lang.displayName.isNotBlank())
            assertTrue(lang.nativeName.isNotBlank())
            assertTrue(lang.script.isNotBlank())
            assertTrue(lang.code.isNotBlank())
            val pack = catalog.pack(lang.packId)!!
            assertTrue("${lang.code} in ${lang.packId}", pack.languages.contains(lang.code))
            assertTrue(pack.gzipBytes > 1_000_000)
            assertEquals(64, pack.sha256Gz.length)
            assertEquals(64, pack.sha256Raw.length)
            assertTrue(pack.chunkMs == 320 || pack.chunkMs == 640)
            assertTrue(pack.architecture == "zipformer" || pack.architecture == "zapformer")
        }
        val counts = catalog.languages.groupBy { it.baseCode }.mapValues { it.value.size }
        assertEquals(1, counts["en"]); assertEquals(1, counts["fa"]); assertEquals(1, counts["bn"])
        assertEquals(1, catalog.languages.count { it.code == "en" })
        assertEquals("en-ru-uk", catalog.findLanguage("en")!!.packId)
        assertEquals("fa", catalog.findLanguage("fa")!!.packId)
        assertEquals("bn", catalog.findLanguage("bn")!!.packId)
        assertEquals(12, catalog.pack("ar")!!.languages.size)
        assertEquals("zh-Hans", catalog.languages.first { it.code == "zh-Hans" }.bcp47)
        val srLatn = catalog.findLanguage("sr_latn")!!
        assertEquals("sr-Latn", srLatn.bcp47)
        assertEquals("Latn", srLatn.script)
        assertFalse(srLatn.defaultForBase)
        assertEquals(WordUnits.CHAR, catalog.findLanguage("zh-Hans")!!.units)
        assertEquals(WordUnits.KHMER, catalog.findLanguage("km")!!.units)
        assertEquals(WordUnits.CHAR, catalog.findLanguage("ko")!!.units)
        assertEquals("।", catalog.findLanguage("hi-Deva")!!.fullStop)
        assertTrue(catalog.findLanguage("no-Bokmål")!!.displayName.endsWith("(Bokmål)"))
        try { catalog.pack("nope"); fail() } catch (e: IllegalArgumentException) { assertTrue(e.message!!.contains("nope")) }
    }

    @Test fun componentsAndLid() {
        val c = catalog.components
        assertEquals(1_936_861L, c.vad.gzipBytes)
        assertEquals(2_204_103L, c.vad.rawBytes)
        assertEquals("silero_vad.onnx", c.vad.file)
        assertEquals("tinylid.bin", c.tinylid.file)
        assertEquals(3_877_996L, c.tinylid.gzipBytes)
        assertEquals(4_443_098L, c.tinylid.rawBytes)
        assertEquals("tinypar.tpar", c.tinypar.file)
        assertEquals(714_826L, c.tinypar.gzipBytes)
        assertEquals(809_036L, c.tinypar.rawBytes)
        val lid = c.lid
        assertEquals(79, lid.classes)
        assertEquals(79, lid.languages.size)
        assertEquals(78, lid.languages.count { it != "other" })
        assertEquals(74, lid.asrSupported.size)
        assertEquals(listOf("ca", "ne", "sw", "tl"), lid.asrUnsupported)
        assertEquals("ku-Sorani", lid.toAsr["ckb"])
        assertEquals("ku-Kurmanji", lid.toAsr["kmr"])
        assertEquals("no-Bokmål", lid.toAsr["no"])
        assertEquals("zh-Hans", lid.toAsr["zh"])
        assertEquals("uz-Latn", lid.toAsr["uz"])
        assertEquals("en", lid.toAsr["en"])
        assertNull(lid.toAsr["ca"])
        val asset = catalog.asset("fa")!!
        assertEquals("fa.tzf", asset.file)
        assertEquals("fa.tzf.gz", asset.downloadFile)
        assertEquals("vad", catalog.asset("vad")!!.id)
        assertEquals("tinylid", catalog.asset("tinylid")!!.id)
        assertNull(catalog.asset("unknown"))
        assertEquals(38 + 3, catalog.assets.size)
        assertEquals("Apache-2.0", catalog.upstream.license)
    }

    @Test fun resolver() {
        val r = LanguageResolver
        assertEquals("fa", r.resolve(catalog, "fa")!!.language.code)
        assertEquals("fa", r.resolve(catalog, " FA ")!!.language.code)
        assertEquals("en", r.resolve(catalog, "en")!!.language.code)
        assertEquals("en-ru-uk", r.resolve(catalog, "en")!!.pack.id)
        assertEquals("fa", r.resolve(catalog, "fa")!!.pack.id)
        assertEquals("uz-Latn", r.resolve(catalog, "uz")!!.language.code)
        assertEquals("uz-Cyrl", r.resolve(catalog, "uz-cyrl")!!.language.code)
        assertEquals("uz-Cyrl", r.resolve(catalog, "uz_cyrl")!!.language.code)
        assertEquals("sr_latn", r.resolve(catalog, "sr-latn")!!.language.code)
        assertEquals("sr_latn", r.resolve(catalog, "SR_LATN")!!.language.code)
        assertEquals("sr", r.resolve(catalog, "sr")!!.language.code)
        assertEquals("ku-Kurmanji", r.resolve(catalog, "ku")!!.language.code)
        assertEquals("ku-Sorani", r.resolve(catalog, "ku-Sorani")!!.language.code)
        assertEquals("no-Bokmål", r.resolve(catalog, "no")!!.language.code)
        assertEquals("no-Nynorsk", r.resolve(catalog, "no-nynorsk")!!.language.code)
        assertEquals("zh-Hans", r.resolve(catalog, "zh")!!.language.code)
        assertEquals("hi", r.resolve(catalog, "hi")!!.language.code)
        assertEquals("hi-Deva", r.resolve(catalog, "hi-Deva")!!.language.code)
        assertEquals("en-fa", r.resolve(catalog, "en", "en-fa")!!.pack.id)
        assertEquals("en-fa", r.resolve(catalog, "fa", "en-fa")!!.pack.id)
        assertEquals("uz-Latn", r.resolve(catalog, "uz", "uz")!!.language.code)
        assertNull(r.resolve(catalog, "auto"))
        assertNull(r.resolve(catalog, "AUTO"))
        assertNull(r.resolve(catalog, ""))
        assertNull(r.resolve(catalog, "xx"))
        assertNull(r.resolve(catalog, "en", "fa"))
        assertNull(r.resolve(catalog, "fa", "missing-pack"))
        assertNull(r.resolve(catalog, "f"))
        // every catalog language resolves to itself
        for (l in catalog.languages) {
            assertEquals(l.code, r.resolve(catalog, l.code)!!.language.code)
        }
        for (p in catalog.packs) for (code in p.languages) {
            assertEquals(code, r.resolve(catalog, code, p.id)!!.language.code)
        }
    }

    @Test fun languageValueClass() {
        assertEquals("auto", Language.AUTO.code)
        assertEquals("fa", Language.PERSIAN.code)
        assertEquals("en", Language.ENGLISH.code)
        assertEquals("zh-Hans", Language.CHINESE.code)
        assertEquals(Language.PERSIAN, Language.of("fa"))
        assertEquals("uz-Cyrl", Language.of(" uz-Cyrl ").code)
        assertTrue(Language.catalog().isNotEmpty())
        assertTrue(Language.catalog().any { it.code == "ar-EG" })
        assertEquals(94, Language.catalog().size)
    }
}
