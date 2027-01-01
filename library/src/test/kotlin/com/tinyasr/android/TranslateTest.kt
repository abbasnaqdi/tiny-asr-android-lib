package com.tinyasr.android

import com.tinyasr.android.internal.*
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class TranslateCatalogTest {
    private val catalog = TranslateCatalogParser.loadEmbedded()

    @Test fun embeddedCatalogCountsAndIntegrity() {
        assertEquals(82, catalog.languages.size)
        assertEquals(247, catalog.assets.size)
        assertEquals("7a5531ca12c0712394664dd7dc9f94d888c9a6c5", catalog.upstream.revision)
        assertEquals("Apache-2.0", catalog.upstream.license)
        assertEquals("core", catalog.core.id)
        assertEquals("core.ttpack", catalog.core.file)
        assertEquals("core.ttpack.gz", catalog.core.downloadFile)
        assertEquals(25_417_297L, catalog.core.gzipBytes)
        assertEquals(28_372_828L, catalog.core.rawBytes)
        assertEquals(64, catalog.core.sha256Gz.length)
        assertEquals(64, catalog.core.sha256Raw.length)
        assertTrue(catalog.core.downloadBase!!.startsWith("https://raw.githubusercontent.com/dkaraush/tinytranslate/7a5531ca12c0712394664dd7dc9f94d888c9a6c5/models/"))
        assertEquals(catalog.languages.size * 3 + 1, catalog.assets.size)
        for (l in catalog.languages) {
            assertTrue(l.code.isNotBlank())
            assertTrue(l.aliases.isNotEmpty())
            assertTrue(l.displayName.isNotBlank())
            assertTrue(l.nativeName.isNotBlank())
            assertNotNull(catalog.asset(l.code))
            assertNotNull(catalog.asset("${l.code}_in"))
            assertNotNull(catalog.asset("${l.code}_out"))
            val a = catalog.asset(l.code)!!
            assertEquals(64, a.sha256Gz.length)
            assertEquals(64, a.sha256Raw.length)
            assertTrue(a.gzipBytes > 1_000_000)
            assertTrue(a.rawBytes > a.gzipBytes)
        }
        assertEquals("fa", catalog.language("fa")!!.code)
        assertEquals("fa", catalog.language("fa-IR")!!.code)
        assertEquals("fa", catalog.language("FA_ir")!!.code)
        assertEquals("en", catalog.language("en-US")!!.code)
        assertEquals("zh", catalog.language("zh-Hant")!!.code)
        assertEquals("id", catalog.language("in")!!.code)
        assertEquals("he", catalog.language("iw")!!.code)
        assertEquals("tl", catalog.language("fil")!!.code)
        assertEquals("no", catalog.language("nb")!!.code)
        assertEquals("or", catalog.language("ory")!!.code)
        assertNull(catalog.language(""))
        assertNull(catalog.language("xx-unknown"))
        val fa = catalog.language("fa")!!
        assertEquals("Persian", fa.displayName)
        assertEquals("فارسی", fa.nativeName)
        assertEquals("fa-IR", fa.bcp47)
        assertTrue(fa.matches("fa-IR"))
        assertTrue(fa.matches("fa"))
        assertFalse(fa.matches("en"))
        assertFalse(fa.matches(""))
        assertEquals("en", catalog.language("en-US")!!.code)
        assertEquals("en-US", catalog.language("en-US")!!.bcp47)
    }

    @Test fun resolvesPairsAndAssets() {
        val fa = catalog.resolve(Language.PERSIAN)!!
        val en = catalog.resolve(Language.ENGLISH)!!
        val pair = catalog.resolvePair(Language.PERSIAN, Language.ENGLISH)!!
        assertEquals("fa", pair.source.code)
        assertEquals("en", pair.target.code)
        assertEquals(listOf("core", "tt_fa", "tt_fa_in", "tt_en", "tt_en_out"), catalog.assetsFor(fa, en).map { it.id })
        assertEquals(listOf("core", "tt_en", "tt_en_in", "tt_fa", "tt_fa_out"), catalog.assetsFor(en, fa).map { it.id })
        assertNull(catalog.resolvePair(Language.ENGLISH, Language.ENGLISH))
        assertNull(catalog.resolvePair(Language.of("xx"), Language.ENGLISH))
        assertNull(catalog.resolvePair(Language.ENGLISH, Language.of("xx")))
        assertEquals(fa.language, Language.PERSIAN)
        val missing = TinyTranslateCatalog(
            catalog.upstream, catalog.core, catalog.languages,
            catalog.assets - "tt_fa_in",
        )
        try { missing.assetsFor(fa, en); fail() } catch (e: IllegalArgumentException) { assertTrue(e.message!!.contains("fa_in")) }
    }

    @Test fun parsesCustomAndRejectsMalformedCatalog() {
        val json = """
        {"schema":1,"upstream":{"repository":"r","revision":"v","downloadBase":"https://x/","license":"MIT","modelsJsonSha256":"abc"},
         "core":{"id":"core","file":"core.ttpack","downloadFile":"core.ttpack.gz","gzSize":1,"rawSize":2,"sha256Gz":"a","sha256Raw":"b"},
         "assets":[{"id":"fa","file":"fa.ttpack","downloadFile":"fa.ttpack.gz","gzSize":3,"rawSize":4,"sha256Gz":"c","sha256Raw":"d","downloadBase":"https://x/"}],
         "languages":[{"code":"fa","aliases":["fa","fa-IR"],"bcp47":"fa-IR","displayName":"Persian","nativeName":"فارسی"}]}
        """.trimIndent()
        val c = TranslateCatalogParser.parse(json)
        assertEquals("r", c.upstream.repository)
        assertEquals("core", c.core.id)
        assertEquals("https://x/", c.asset("fa")!!.downloadBase)
        assertEquals("fa", c.language("fa-IR")!!.code)
        try { TranslateCatalogParser.parse("{}"); fail() } catch (e: JsonParseException) { assertTrue(e.message!!.isNotEmpty()) }
    }

    @Test fun validatesOptionsAndConfig() {
        validateTranslateOptions(TranslateOptions())
        validateTranslateOptions(TranslateOptions(beamWidth = 0, ctrlMask = 0, maxTokensPerChunk = 4096))
        validateTranslateOptions(TranslateOptions(beamWidth = 8, ctrlMask = 1023, lengthPenalty = 0.1f))
        for (opts in listOf(
            TranslateOptions(beamWidth = -1), TranslateOptions(beamWidth = 9),
            TranslateOptions(ctrlMask = -1), TranslateOptions(ctrlMask = 1024),
            TranslateOptions(lengthPenalty = 0f), TranslateOptions(lengthPenalty = -1f),
            TranslateOptions(lengthPenalty = Float.NaN), TranslateOptions(lengthPenalty = Float.POSITIVE_INFINITY),
            TranslateOptions(maxTokensPerChunk = -1), TranslateOptions(maxTokensPerChunk = 4097),
        )) {
            try { validateTranslateOptions(opts); fail("expected invalid: $opts") } catch (e: TinyAsrException.InvalidInput) { assertTrue(e.message!!.isNotEmpty()) }
        }
        val dummy = File("/tmp/x")
        val files = TranslateFiles(dummy, dummy, dummy, dummy, dummy)
        validateTranslateConfig(TranslateConfig(models = files), catalog)
        val src = object : TranslateModelSource { override suspend fun resolve(source: Language, target: Language): TranslateFiles? = files }
        validateTranslateConfig(TranslateConfig(sourceLanguage = Language.PERSIAN, targetLanguage = Language.ENGLISH, modelSource = src, threads = Threading.Fixed(2)), catalog)
        try { validateTranslateConfig(TranslateConfig(sourceLanguage = Language.PERSIAN, targetLanguage = Language.PERSIAN, models = files), catalog); fail() }
        catch (e: TinyAsrException.InvalidInput) { assertTrue(e.message!!.contains("differ")) }
        try { validateTranslateConfig(TranslateConfig(sourceLanguage = Language.of("xx"), models = files), catalog); fail() }
        catch (e: TinyAsrException.UnsupportedLanguage) { assertEquals("xx", e.languageCode) }
        try { validateTranslateConfig(TranslateConfig(targetLanguage = Language.of("xx"), models = files), catalog); fail() }
        catch (e: TinyAsrException.UnsupportedLanguage) { assertEquals("xx", e.languageCode) }
        try { validateTranslateConfig(TranslateConfig(models = files, threads = Threading.Fixed(0)), catalog); fail() }
        catch (e: TinyAsrException.InvalidInput) { assertTrue(e.message!!.contains("threads")) }
        try { validateTranslateConfig(TranslateConfig(), catalog); fail() }
        catch (e: TinyAsrException.InvalidInput) { assertTrue(e.message!!.contains("modelSource")) }
    }
}

private class FakeTranslateBridge : TranslateNativeBridge {
    val loads = ArrayList<List<String>>()
    val translateCalls = ArrayList<String>()
    val freed = ArrayList<Long>()
    var nextHandle = 1L
    var pinResult = 4
    var pinThrows = false
    var loadFailure: NativeFailure? = null
    var failOnLoadIndex: Int = -1
    var loadCount: Int = 0
    var loadStarted: java.util.concurrent.CountDownLatch? = null
    var loadGate: java.util.concurrent.CountDownLatch? = null
    var translateFailure: NativeFailure? = null
    var lastThreads = 0
    var lastBeam = -1
    var lastHtml = false
    var lastMask = -1
    var lastPenalty = -1f
    var lastMax = -1
    var pinCalls = 0
    override fun version(): Int = 3
    override fun pinCurrentThreadToBigCores(): Int { pinCalls++; if (pinThrows) throw RuntimeException("pin"); return pinResult }
    override fun load(corePath: String, sourcePath: String, sourceInputPath: String, targetPath: String, targetOutputPath: String, threads: Int): Long {
        loads.add(listOf(corePath, sourcePath, sourceInputPath, targetPath, targetOutputPath))
        loadCount++
        lastThreads = threads
        loadStarted?.countDown()
        loadGate?.await()
        if (failOnLoadIndex == loadCount) throw NativeFailure("load failure #$loadCount")
        loadFailure?.let { throw it }
        return nextHandle++
    }
    override fun translate(handle: Long, text: String, beam: Int, isHtml: Boolean, ctrlMask: Int, lengthPenalty: Float, maxTokens: Int): String {
        lastBeam = beam; lastHtml = isHtml; lastMask = ctrlMask; lastPenalty = lengthPenalty; lastMax = maxTokens
        translateCalls.add("$handle:$text")
        translateFailure?.let { throw it }
        return "translated[$handle]:$text"
    }
    override fun free(handle: Long) { freed.add(handle) }
}

class TranslateCoordinatorTest {
    private val catalog = TranslateCatalogParser.loadEmbedded()
    private var dir: File = newTempDir("tinytranslate-test")
    private fun files(prefix: String = ""): TranslateFiles {
        fun f(n: String) = File(dir, prefix + n).apply { writeText("x") }
        return TranslateFiles(f("core.ttpack"), f("fa.ttpack"), f("fa_in.ttpack"), f("en.ttpack"), f("en_out.ttpack"))
    }
    private fun config(
        models: TranslateFiles? = null,
        source: TranslateModelSource? = null,
        sourceLang: Language = Language.PERSIAN,
        targetLang: Language = Language.ENGLISH,
        threads: Threading = Threading.Auto,
    ) = TranslateConfig(sourceLanguage = sourceLang, targetLanguage = targetLang, modelSource = source, models = models, threads = threads)

    @Test fun prepareTranslateAndDefaultsWithDirectModels() = runTest {
        val bridge = FakeTranslateBridge()
        val files = files()
        val c = TranslateCoordinator(config(files), catalog, bridge)
        assertFalse(c.isPrepared)
        assertNull(c.preparedPair)
        assertEquals(Language.PERSIAN, c.currentSource)
        assertEquals(Language.ENGLISH, c.currentTarget)
        assertTrue(c.toString().contains("fa->en"))
        assertEquals("", c.translate(""))
        assertTrue(bridge.loads.isEmpty())
        c.prepare()
        assertTrue(c.isPrepared)
        assertEquals("fa", c.preparedPair!!.source.code)
        assertEquals("en", c.preparedPair!!.target.code)
        assertEquals(1, bridge.loads.size)
        assertEquals(listOf(files.core.path, files.source.path, files.sourceInput.path, files.target.path, files.targetOutput.path), bridge.loads[0])
        assertEquals(4, bridge.lastThreads)
        assertEquals(1, bridge.pinCalls)
        c.prepare()
        assertEquals(1, bridge.loads.size)
        val out = c.translate("Hello", TranslateOptions(beamWidth = 2, isHtml = true, ctrlMask = 5, lengthPenalty = 0.7f, maxTokensPerChunk = 128))
        assertEquals("translated[1]:Hello", out)
        assertEquals(2, bridge.lastBeam); assertTrue(bridge.lastHtml); assertEquals(5, bridge.lastMask); assertEquals(0.7f, bridge.lastPenalty, 0f); assertEquals(128, bridge.lastMax)
        c.translate("Hi", TranslateOptions(beamWidth = 0))
        assertEquals(4, bridge.lastBeam)
        c.unload()
        assertFalse(c.isPrepared)
        assertNull(c.preparedPair)
        assertEquals(listOf(1L), bridge.freed)
        c.unload()
        c.prepare()
        assertEquals(2, bridge.loads.size)
        c.close()
        assertFalse(c.isPrepared)
        c.close()
    }

    @Test fun validatesDuringTranslateAndClosedBehavior() = runTest {
        val bridge = FakeTranslateBridge(); val files = files()
        val c = TranslateCoordinator(config(files), catalog, bridge)
        try { c.translate("x", TranslateOptions(beamWidth = 9)); fail() } catch (e: TinyAsrException.InvalidInput) { assertTrue(e.message!!.contains("beamWidth")) }
        c.close()
        try { c.translate("x"); fail() } catch (e: TinyAsrException.EngineClosed) {}
        try { c.prepare(); fail() } catch (e: TinyAsrException.EngineClosed) {}
        try { c.switchPair(Language.ENGLISH, Language.PERSIAN); fail() } catch (e: TinyAsrException.EngineClosed) {}
        try { c.unload(); fail() } catch (e: TinyAsrException.EngineClosed) {}
        assertTrue(c.toString().contains("fa->en"))
    }

    @Test fun modelSourceResolutionUnsupportedAndMissing() = runTest {
        val bridge = FakeTranslateBridge(); val files = files()
        val requested = ArrayList<String>()
        val source = object : TranslateModelSource {
            override suspend fun resolve(source: Language, target: Language): TranslateFiles? {
                requested.add("${source.code}->${target.code}")
                return if (source.code == "fa" && target.code == "en") files else null
            }
        }
        val c = TranslateCoordinator(config(source = source), catalog, bridge)
        c.prepare()
        assertEquals(listOf("fa->en"), requested)
        assertEquals(1, bridge.loads.size)
        try { c.switchPair(Language.of("xx"), Language.ENGLISH); fail() } catch (e: TinyAsrException.UnsupportedLanguage) { assertEquals("xx", e.languageCode) }
        try { c.switchPair(Language.ENGLISH, Language.of("xx")); fail() } catch (e: TinyAsrException.UnsupportedLanguage) { assertEquals("xx", e.languageCode) }
        try { c.switchPair(Language.ENGLISH, Language.ENGLISH); fail() } catch (e: TinyAsrException.InvalidInput) { assertTrue(e.message!!.contains("differ")) }
        try { c.switchPair(Language.ENGLISH, Language.PERSIAN); fail() } catch (e: TinyAsrException.ModelMissing) { assertTrue(e.message!!.contains("en->fa")) }
        assertEquals("fa", c.preparedPair!!.source.code)
        c.switchPair(Language.PERSIAN, Language.ENGLISH)
        assertEquals(1, bridge.loads.size)
        assertEquals("fa->en", "${c.currentSource.code}->${c.currentTarget.code}")

        val none = object : TranslateModelSource { override suspend fun resolve(source: Language, target: Language): TranslateFiles? = null }
        val c2 = TranslateCoordinator(config(source = none), catalog, bridge)
        try { c2.prepare(); fail() } catch (e: TinyAsrException.ModelMissing) { assertTrue(e.message!!.contains("fa->en")) }
        val c3 = TranslateCoordinator(config(models = files), catalog, bridge)
        val missing = files.copy(sourceInput = File(dir, "missing.ttpack"))
        // direct models can't be changed; use source returning missing files
        val partial = object : TranslateModelSource { override suspend fun resolve(source: Language, target: Language): TranslateFiles? = missing }
        val c4 = TranslateCoordinator(config(source = partial), catalog, bridge)
        try { c4.prepare(); fail() } catch (e: TinyAsrException.ModelMissing) { assertTrue(e.message!!.contains("fa_in")) }
        assertNotNull(c3)
    }

    @Test fun switchPairLoadsNewModelsAndReusesLoadedPair() = runTest {
        val bridge = FakeTranslateBridge()
        val faEn = files("a_"); val enFa = files("b_")
        val source = object : TranslateModelSource {
            override suspend fun resolve(source: Language, target: Language): TranslateFiles? =
                if (source.code == "fa" && target.code == "en") faEn else enFa
        }
        val c = TranslateCoordinator(config(source = source, sourceLang = Language.PERSIAN, targetLang = Language.ENGLISH), catalog, bridge)
        c.prepare()
        c.switchPair(Language.PERSIAN, Language.ENGLISH)
        assertEquals(1, bridge.loads.size)
        c.switchPair(Language.ENGLISH, Language.PERSIAN)
        assertEquals(2, bridge.loads.size)
        assertEquals(listOf(enFa.core.path, enFa.source.path, enFa.sourceInput.path, enFa.target.path, enFa.targetOutput.path), bridge.loads[1])
        assertEquals("en", c.currentSource.code); assertEquals("fa", c.currentTarget.code)
        assertEquals("en", c.preparedPair!!.source.code); assertEquals("fa", c.preparedPair!!.target.code)
        assertEquals(listOf(1L), bridge.freed)
        assertEquals("translated[2]:x", c.translate("x"))
        c.unload(); c.prepare()
        assertEquals(3, bridge.loads.size)
        assertEquals(1, bridge.pinCalls)
        c.close()
    }

    @Test fun directModelsOnlyWorkForConfiguredPair() = runTest {
        val bridge = FakeTranslateBridge(); val direct = files("d_"); val alt = files("e_")
        val source = object : TranslateModelSource { override suspend fun resolve(source: Language, target: Language): TranslateFiles? = alt }
        val c = TranslateCoordinator(config(models = direct, source = source), catalog, bridge)
        c.prepare()
        assertEquals(direct.core.path, bridge.loads[0][0])
        c.switchPair(Language.ENGLISH, Language.PERSIAN)
        assertEquals(alt.core.path, bridge.loads[1][0])
        c.switchPair(Language.PERSIAN, Language.ENGLISH)
        assertEquals(3, bridge.loads.size)
    }

    @Test fun fixedAndAutoThreadsFailureFallbacks() = runTest {
        val bridge = FakeTranslateBridge(); val files = files()
        val fixed = TranslateCoordinator(config(models = files, threads = Threading.Fixed(2)), catalog, bridge)
        fixed.prepare()
        assertEquals(2, bridge.lastThreads)
        assertEquals(0, bridge.pinCalls)
        fixed.close()

        bridge.pinResult = 0
        val autoZero = TranslateCoordinator(config(models = files), catalog, bridge)
        autoZero.prepare()
        assertEquals(1, bridge.lastThreads)
        autoZero.close()

        bridge.pinThrows = true
        val autoThrow = TranslateCoordinator(config(models = files), catalog, bridge)
        autoThrow.prepare()
        assertEquals(1, bridge.lastThreads)
        autoThrow.close()
    }

    @Test fun mapsNativeFailures() = runTest {
        val bridge = FakeTranslateBridge(); val files = files()
        val c = TranslateCoordinator(config(models = files), catalog, bridge)
        bridge.loadFailure = NativeFailure("translate core: bad")
        try { c.prepare(); fail() } catch (e: TinyAsrException.ModelIncompatible) { assertTrue(e.reason.contains("bad")) }
        assertFalse(c.isPrepared)
        bridge.loadFailure = NativeFailure("translate model: mismatch")
        try { c.prepare(); fail() } catch (e: TinyAsrException.ModelIncompatible) {}
        bridge.loadFailure = NativeFailure("translate core file missing: /x")
        try { c.prepare(); fail() } catch (e: TinyAsrException.ModelMissing) {}
        bridge.loadFailure = NativeFailure("cannot read file: /x")
        try { c.prepare(); fail() } catch (e: TinyAsrException.ModelMissing) {}
        bridge.loadFailure = NativeFailure("TTPACK03 magic")
        try { c.prepare(); fail() } catch (e: TinyAsrException.ModelIncompatible) {}
        bridge.loadFailure = NativeFailure("some native error")
        try { c.prepare(); fail() } catch (e: TinyAsrException.Inference) { assertEquals("some native error", e.message) }
        bridge.loadFailure = null
        c.prepare()
        bridge.translateFailure = NativeFailure("decode failed")
        try { c.translate("hello"); fail() } catch (e: TinyAsrException.Inference) { assertEquals("decode failed", e.message) }
        c.close()
    }

    @Test fun whitespaceBlankReturnsEmptyWithoutNativeCalls() = runTest {
        val bridge = FakeTranslateBridge(); val files = files()
        val c = TranslateCoordinator(config(models = files), catalog, bridge)
        assertTrue(c.translate("   \n\t  ").isEmpty())
        assertTrue(bridge.loads.isEmpty())
        assertTrue(bridge.translateCalls.isEmpty())
        assertFalse(c.isPrepared)
        c.close()
    }

    @Test fun failedSwitchLoadKeepsPreviousPreparedPair() = runTest {
        val bridge = FakeTranslateBridge()
        val faEn = files("a_"); val enFa = files("b_")
        val source = object : TranslateModelSource {
            override suspend fun resolve(source: Language, target: Language): TranslateFiles? =
                if (source.code == "fa" && target.code == "en") faEn else enFa
        }
        val c = TranslateCoordinator(config(source = source), catalog, bridge)
        c.prepare()
        assertEquals("fa", c.preparedPair!!.source.code)
        bridge.failOnLoadIndex = 2
        try { c.switchPair(Language.ENGLISH, Language.PERSIAN); fail("expected load failure") }
        catch (e: TinyAsrException.Inference) { assertTrue(e.message!!.contains("load failure #2")) }
        assertEquals("fa", c.preparedPair!!.source.code)
        assertEquals("en", c.preparedPair!!.target.code)
        assertTrue(c.isPrepared)
        assertTrue(bridge.freed.isEmpty())
        assertEquals("translated[1]:ok", c.translate("ok"))
        c.close()
    }

    @Test fun cancellationAndCloseDuringNativeLoadFreeHandleExactlyOnce() = runTest {
        val bridge = FakeTranslateBridge(); val files = files()
        val started = java.util.concurrent.CountDownLatch(1)
        val gate = java.util.concurrent.CountDownLatch(1)
        bridge.loadStarted = started; bridge.loadGate = gate
        val c = TranslateCoordinator(config(models = files), catalog, bridge)
        val job = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default).async { runCatching { c.prepare() } }
        assertTrue(started.await(5, java.util.concurrent.TimeUnit.SECONDS))
        job.cancel()
        gate.countDown()
        runCatching { job.await() }
        val deadline = System.currentTimeMillis() + 5_000
        while (bridge.freed.isEmpty() && System.currentTimeMillis() < deadline) Thread.sleep(10)
        assertEquals(listOf(1L), bridge.freed)
        assertFalse(c.isPrepared)
        c.close()

        val bridge2 = FakeTranslateBridge(); val started2 = java.util.concurrent.CountDownLatch(1); val gate2 = java.util.concurrent.CountDownLatch(1)
        bridge2.loadStarted = started2; bridge2.loadGate = gate2
        val c2 = TranslateCoordinator(config(models = files), catalog, bridge2)
        val job2 = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default).async { runCatching { c2.prepare() } }
        assertTrue(started2.await(5, java.util.concurrent.TimeUnit.SECONDS))
        c2.close()
        assertFalse(c2.isPrepared)
        gate2.countDown()
        val result2 = job2.await()
        assertTrue(result2.exceptionOrNull() is TinyAsrException.EngineClosed)
        val deadline2 = System.currentTimeMillis() + 5_000
        while (bridge2.freed.isEmpty() && System.currentTimeMillis() < deadline2) Thread.sleep(10)
        assertEquals(listOf(1L), bridge2.freed)
        Thread.sleep(100)
        assertEquals("handle must be freed exactly once", listOf(1L), bridge2.freed)
        c2.close(); c2.close()
        Thread.sleep(100)
        assertEquals(listOf(1L), bridge2.freed)
    }

    @Test fun nativeWorkerRunsTasksAndRejectsWorkAfterClose() = runBlocking {
        val w = NativeWorker("native-worker-test")
        assertEquals(42, w.run { 42 })
        val ran = java.util.concurrent.CountDownLatch(1)
        w.submit { ran.countDown() }
        assertTrue(ran.await(3, java.util.concurrent.TimeUnit.SECONDS))
        w.close()
        w.close()
        val failed = runCatching { w.run { 1 } }.isFailure
        assertTrue("run after close must fail", failed)
        // submit after close is a safe no-op
        w.submit { }
    }
}
