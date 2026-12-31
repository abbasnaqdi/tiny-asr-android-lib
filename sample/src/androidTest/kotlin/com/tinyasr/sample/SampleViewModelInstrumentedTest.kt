package com.tinyasr.sample

import android.app.Application
import android.content.ClipboardManager
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tinyasr.android.Language
import com.tinyasr.android.RecognitionMode
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class SampleViewModelInstrumentedTest {
    private val app: Application get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private val assetsRoot = File("/data/local/tmp/tinyasr")
    private val models = File(assetsRoot, "models")

    private fun SampleViewModel.awaitState(timeoutMs: Long = 90_000, predicate: (SampleUiState) -> Boolean): SampleUiState {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val s = state.value
            if (predicate(s)) return s
            Thread.sleep(50)
        }
        throw AssertionError("Timed out; state=${state.value}")
    }

    @Test fun explicitPersianFileThenAutoEnglishFileAndSettings() {
        assertTrue("missing device assets", File(models, "fa.tzf").isFile)
        AppPrefs.clear(app)
        val store = androidx.lifecycle.ViewModelStore()
        val vm = androidx.lifecycle.ViewModelProvider(store, SampleViewModelFactory(app, models))[SampleViewModel::class.java]
        try {
            assertEquals(Language.AUTO, vm.state.value.language)
            assertTrue(vm.state.value.packSizes.isNotEmpty())
            // choose Persian -> prepares from the preinstalled model directory
            vm.selectLanguage(Language.PERSIAN)
            val ready = vm.awaitState { it.preparation == PreparationUi.Ready }
            assertEquals("fa", ready.languageInfo?.code)
            assertEquals("فارسی", ready.languageInfo?.nativeName)
            assertEquals(AppLanguage.English, ready.appLanguage)
            assertTrue(ready.installedPacks.contains("fa"))
            assertTrue(ready.cache.installedPacks >= 1 && ready.cache.bytes > 0)
            vm.openLanguageSheet(); assertTrue(vm.state.value.languageSheetOpen); vm.closeLanguageSheet(); assertFalse(vm.state.value.languageSheetOpen)
            vm.openSettingsSheet(); assertTrue(vm.state.value.settingsSheetOpen); vm.closeSettingsSheet(); assertFalse(vm.state.value.settingsSheetOpen)
            // transcribe the Persian FLEURS clip
            vm.onFilePicked(Uri.fromFile(File(assetsRoot, "samples/fa/fa_0.wav")))
            val done = vm.awaitState { !it.transcribingFile && it.transcript.isFinal }
            assertNull(done.error)
            assertTrue(done.transcript.committed, done.transcript.committed.contains("سند"))
            assertNull(done.detectedLanguage)
            // copy transcript -> clipboard + transient copied state
            vm.copyTranscript()
            assertTrue(vm.state.value.copied)
            // Reading the clipboard back requires a focused activity on Android 10+; copied=true proves the
            // ClipboardManager write succeeded without throwing. Clearing resets the copied flag.
            vm.clearTranscript()
            assertFalse(vm.state.value.copied)
            // theme + language preferences and localized error
            vm.setThemeMode(ThemeMode.Dark)
            assertEquals(ThemeMode.Dark, vm.state.value.themeMode)
            vm.toggleTheme(currentlyDark = true)
            assertEquals(ThemeMode.Light, vm.state.value.themeMode)
            vm.setAppLanguage(AppLanguage.Persian)
            assertEquals(AppLanguage.Persian, vm.state.value.appLanguage)
            vm.reportPermissionDenied()
            assertTrue(vm.state.value.error?.message?.contains("میکروفون") == true)
            vm.dismissError()
            vm.setAppLanguage(AppLanguage.English)
            // clear transcript
            vm.clearTranscript()
            assertTrue(vm.state.value.transcript.isEmpty)
            // switch to AUTO: prepare LID and transcribe the English clip with detection
            vm.selectLanguage(Language.AUTO)
            vm.awaitState { it.preparation == PreparationUi.Ready }
            vm.onFilePicked(Uri.fromFile(File(assetsRoot, "samples/en/en_0.wav")))
            val autoDone = vm.awaitState { !it.transcribingFile && it.transcript.isFinal }
            val t = autoDone.transcript.committed.lowercase()
            assertTrue(t, t.contains("communication") || t.contains("channels") || t.contains("styles"))
            assertEquals("en", autoDone.detectedLanguage?.code)
            // settings changes recreate the engine and re-prepare
            vm.setBeam(2)
            assertEquals(2, vm.state.value.settings.beamWidth)
            vm.awaitState { it.preparation == PreparationUi.Ready && it.settings.beamWidth == 2 }
            vm.setThreads(1); vm.setLowCpu(true); vm.setParagraphing(false)
            vm.awaitState { it.preparation == PreparationUi.Ready && it.settings.threads == 1 && it.settings.lowCpu && !it.settings.paragraphing }
            vm.setRecognitionMode(RecognitionMode.Accurate)
            vm.awaitState { it.preparation == PreparationUi.Ready && it.settings.recognitionMode == RecognitionMode.Accurate }
            vm.retryPrepare()
            vm.awaitState { it.preparation == PreparationUi.Ready }
            // error path: missing file
            vm.onFilePicked(Uri.fromFile(File(assetsRoot, "samples/fa/missing.wav")))
            val err = vm.awaitState { it.error != null && !it.transcribingFile }
            assertNotNull(err.error)
            vm.dismissError(); assertNull(vm.state.value.error)
        } finally {
            AppPrefs.clear(app)
            store.clear()
        }
    }

    @Test fun clearModelsOnEmptyTempDirectory() {
        AppPrefs.clear(app)
        val dir = File(app.cacheDir, "clear-test-${System.nanoTime()}").apply { mkdirs() }
        val store = androidx.lifecycle.ViewModelStore()
        val vm = androidx.lifecycle.ViewModelProvider(store, SampleViewModelFactory(app, dir))[SampleViewModel::class.java]
        try {
            vm.clearModels()
            assertFalse(File(dir, "models").exists())
            assertEquals(PreparationUi.Idle, vm.state.value.preparation)
        } finally {
            store.clear()
            dir.deleteRecursively()
            AppPrefs.clear(app)
        }
    }
}
