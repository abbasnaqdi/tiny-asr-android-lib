package com.tinyasr.consumer

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tinyasr.android.Language
import com.tinyasr.android.TranscriptionResult
import com.tinyasr.android.TinyAsr
import com.tinyasr.android.Threading
import com.tinyasr.android.TinyAsrConfig
import com.tinyasr.android.TinyAsrException
import com.tinyasr.android.create
import com.tinyasr.android.createModelManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Independent consumer: resolves the AAR from Maven, loads its packaged .so, runs real inference. */
@RunWith(AndroidJUnit4::class)
class ConsumerIntegrationTest {
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().context
    private val assetsRoot = File("/data/local/tmp/tinyasr")
    private val models get() = File(assetsRoot, "models")

    @Before fun setUp() {
        assertTrue("missing device assets; run tools/run-instrumented-tests.sh", assetsRoot.isDirectory)
    }

    @Test fun publicApiTranscribesPersianWithPackagedNativeLibrary(): Unit = runBlocking {
        val asr = TinyAsr.create(context, TinyAsrConfig(
            language = Language.PERSIAN,
            modelDirectory = models,
            networkAllowed = false,
            threads = Threading.Fixed(2),
        ))
        try {
            asr.prepare()
            assertTrue(asr.isPrepared)
            assertEquals("fa", asr.preparedLanguage!!.code)
            val result: TranscriptionResult = asr.transcribe(File(assetsRoot, "samples/fa/fa_0.wav"))
            assertTrue(result.text, result.text.contains("سند"))
            assertEquals("fa", result.language.code)
            assertTrue(result.words.isNotEmpty())
        } finally { asr.close() }
    }

    @Test fun catalogAndErrorsViaPublicApi(): Unit = runBlocking {
        val mm = TinyAsr.createModelManager(context, TinyAsrConfig(modelDirectory = models))
        assertEquals(38, mm.catalog.packs.size)
        assertEquals(94, mm.catalog.languages.size)
        val bad = TinyAsr.create(context, TinyAsrConfig(language = Language.of("xx"), modelDirectory = models, networkAllowed = false))
        try { bad.prepare(); fail() } catch (e: TinyAsrException.UnsupportedLanguage) { assertEquals("xx", e.languageCode) }
        bad.close()
    }
}
