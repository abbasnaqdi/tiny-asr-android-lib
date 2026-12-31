package com.tinyasr.sample.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tinyasr.android.Language
import com.tinyasr.android.RecognitionMode
import com.tinyasr.sample.data.prefs.AppPrefs
import com.tinyasr.sample.domain.AppLanguage
import com.tinyasr.sample.domain.ThemeMode
import com.tinyasr.sample.presentation.MainUiState
import com.tinyasr.sample.presentation.PreparationUi
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class MainViewModelInstrumentedTest {
    private val app: Application get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private val assetsRoot = File("/data/local/tmp/tinyasr")
    private val models = File(assetsRoot, "models")

    private fun MainViewModel.awaitState(prefix: String = "", timeoutMs: Long = 90_000, predicate: (MainUiState) -> Boolean): MainUiState {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val s = state.value
            if (predicate(s)) return s
            Thread.sleep(50)
        }
        throw AssertionError("${if (prefix.isBlank()) "" else "$prefix: "}Timed out; state=${state.value}")
    }

    private fun newVm(modelDir: File = models): Pair<ViewModelStore, MainViewModel> {
        val store = ViewModelStore()
        val vm = ViewModelProvider(store, MainViewModelFactory(app, modelDir))[MainViewModel::class.java]
        return store to vm
    }

    @Test fun endToEndFileSettingsAndPreferences() {
        assertTrue("missing device assets", File(models, "fa.tzf").isFile)
        AppPrefs.clear(app)
        val (store, vm) = newVm()
        try {
            assertEquals(Language.AUTO, vm.state.value.language)
            assertTrue(vm.state.value.packSizes.isNotEmpty())
            vm.selectLanguage(Language.PERSIAN)
            val ready = vm.awaitState { it.preparation == PreparationUi.Ready }
            assertEquals("fa", ready.languageInfo?.code)
            assertEquals("فارسی", ready.languageInfo?.nativeName)
            assertEquals(AppLanguage.English, ready.appLanguage)
            assertTrue(ready.installedPacks.contains("fa"))
            assertTrue(ready.cache.installedPacks >= 1 && ready.cache.bytes > 0)
            vm.openLanguageSheet(); assertTrue(vm.state.value.languageSheetOpen); vm.closeLanguageSheet(); assertFalse(vm.state.value.languageSheetOpen)
            vm.openSettingsSheet(); assertTrue(vm.state.value.settingsSheetOpen); vm.closeSettingsSheet(); assertFalse(vm.state.value.settingsSheetOpen)
            vm.onFilePicked(Uri.fromFile(File(assetsRoot, "samples/fa/fa_0.wav")))
            val done = vm.awaitState { !it.transcribingFile && it.transcript.isFinal }
            assertNull(done.error)
            assertTrue(done.transcript.committed, done.transcript.committed.contains("سند"))
            assertNull(done.detectedLanguage)
            vm.copyTranscript()
            assertTrue(vm.state.value.copied)
            vm.clearTranscript()
            assertTrue(vm.state.value.transcript.isEmpty)
            assertFalse(vm.state.value.copied)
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
            vm.selectLanguage(Language.AUTO)
            vm.awaitState { it.preparation == PreparationUi.Ready }
            vm.onFilePicked(File(assetsRoot, "samples/en/en_0.wav"))
            val autoDone = vm.awaitState { !it.transcribingFile && it.transcript.isFinal }
            val t = autoDone.transcript.committed.lowercase()
            assertTrue(t, t.contains("communication") || t.contains("channels") || t.contains("styles"))
            assertEquals("en", autoDone.detectedLanguage?.code)
            // settings apply without re-preparing; engine options are per call
            vm.setBeam(2); assertEquals(2, vm.state.value.settings.beamWidth)
            vm.setRecognitionMode(RecognitionMode.Accurate); assertEquals(RecognitionMode.Accurate, vm.state.value.settings.recognitionMode)
            vm.setLowCpu(true); vm.setParagraphing(false)
            assertEquals(true, vm.state.value.settings.lowCpu)
            vm.setThreads(1)
            vm.awaitState { it.preparation is PreparationUi.Failed || it.preparation == PreparationUi.Ready || it.preparation == PreparationUi.Idle }
            vm.retryPrepare()
            vm.awaitState { it.preparation == PreparationUi.Ready }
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
        val (store, vm) = newVm(dir)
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

    @Test fun translationEndToEndAndSettingsPersistAcrossVmRecreation() {
        val dir = File(app.cacheDir, "vm-translate-${System.nanoTime()}").apply { mkdirs() }
        // copy device assets into a single model directory (installed .meta receipts included)
        val srcModels = File(assetsRoot, "models")
        srcModels.listFiles()?.forEach { f -> f.copyTo(File(dir, f.name), overwrite = true) }
        AppPrefs.clear(app)
        val store1 = ViewModelStore()
        val vm1 = ViewModelProvider(store1, MainViewModelFactory(app, dir))[MainViewModel::class.java]
        try {
            vm1.selectLanguage(Language.PERSIAN)
            vm1.awaitState { it.preparation == PreparationUi.Ready }
            vm1.setLowCpu(true)
            vm1.setParagraphing(false)
            vm1.setKeyboardNumberRow(false)
            vm1.selectTranslationTarget(Language.ENGLISH)
            vm1.setTranslationEnabled(true)
            assertTrue(vm1.state.value.translationEnabled)
            assertTrue(vm1.state.value.translationLanguages.isNotEmpty())
            vm1.onFilePicked(File(assetsRoot, "samples/fa/fa_0.wav"))
            val done = vm1.awaitState(prefix = "translate") { !it.transcribingFile && it.transcript.isFinal && it.translatedText.isNotBlank() && !it.translating }
            assertNull(done.error)
            assertTrue(done.translatedText, done.translatedText.isNotBlank())
            assertNotEquals(done.transcript.committed, done.translatedText)
            vm1.copyTranslation()
            assertTrue(vm1.state.value.copiedTranslation)
            vm1.openTranslateLanguageSheet(); assertTrue(vm1.state.value.translateLanguageSheetOpen)
            vm1.closeTranslateLanguageSheet(); assertFalse(vm1.state.value.translateLanguageSheetOpen)
            vm1.setTranslationEnabled(false)
            assertEquals("", vm1.state.value.translatedText)
            vm1.clearTranscript()
            vm1.setTranslationEnabled(true)
            vm1.selectTranslationTarget(Language.GERMAN)
            assertEquals("de", AppPrefs(app).translationTarget())
        } finally {
            store1.clear()
        }
        // recreated ViewModel restores persisted recognition/translation/keyboard preferences
        val store2 = ViewModelStore()
        val vm2 = ViewModelProvider(store2, MainViewModelFactory(app, dir))[MainViewModel::class.java]
        try {
            val s = vm2.state.value
            assertTrue(s.settings.lowCpu)
            assertFalse(s.settings.paragraphing)
            assertFalse(s.keyboardNumberRow)
            assertEquals(Language.GERMAN, s.translationTarget)
            assertTrue(s.translationEnabled)
            // translation target change retranslates existing? no transcript after new VM; ensure selection works
            vm2.selectTranslationTarget(Language.ENGLISH)
            assertEquals("en", AppPrefs(app).translationTarget())
            vm2.clearModels()
            assertTrue(vm2.state.value.translationEnabled)
        } finally {
            AppPrefs.clear(app)
            store2.clear()
            dir.deleteRecursively()
        }
    }
}
