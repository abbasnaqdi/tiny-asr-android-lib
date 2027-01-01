package com.tinyasr.sample.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tinyasr.android.Language
import com.tinyasr.android.RecognitionMode
import com.tinyasr.android.loadTinyAsrCatalog
import com.tinyasr.android.loadTinyTranslateCatalog
import com.tinyasr.sample.data.model.ManifestFetcher
import com.tinyasr.sample.presentation.ModelUpdateUi
import java.util.concurrent.atomic.AtomicInteger
import com.tinyasr.sample.data.prefs.AppPrefs
import com.tinyasr.sample.domain.AppLanguage
import com.tinyasr.sample.domain.ThemeMode
import com.tinyasr.sample.presentation.MainUiState
import com.tinyasr.sample.presentation.PreparationUi
import org.junit.Assert.*
import androidx.work.NetworkType
import androidx.work.WorkManager
import com.tinyasr.sample.data.model.ModelUpdateScheduler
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
        val vm = ViewModelProvider(store, MainViewModelFactory(app, modelDir, updateManifestUrl = null))[MainViewModel::class.java]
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
        val vm1 = ViewModelProvider(store1, MainViewModelFactory(app, dir, updateManifestUrl = null))[MainViewModel::class.java]
        try {
            vm1.selectLanguage(Language.PERSIAN)
            vm1.awaitState { it.preparation == PreparationUi.Ready }
            vm1.setLowCpu(true)
            vm1.setParagraphing(false)
            vm1.setKeyboardNumberRow(false)
            assertEquals(Language.AUTO, vm1.state.value.translationTarget)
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
        val vm2 = ViewModelProvider(store2, MainViewModelFactory(app, dir, updateManifestUrl = null))[MainViewModel::class.java]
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
    private fun manifestJsonFromCatalogs(version: Int = 7): String {
        val asr = loadTinyAsrCatalog()
        val tr = loadTinyTranslateCatalog()
        fun q(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        fun asset(id2: String, file: String, dl: String, kind: String, gz: Long, raw: Long, sg: String, sr: String) =
            "{\"id\":${q(id2)},\"file\":${q(file)},\"downloadFile\":${q(dl)},\"kind\":${q(kind)},\"gzSize\":$gz,\"rawSize\":$raw,\"sha256Gz\":${q(sg)},\"sha256Raw\":${q(sr)}}"
        val speech = buildList {
            listOf(asr.components.vad, asr.components.tinylid, asr.components.tinypar).forEach { c ->
                add(asset(c.id, c.file, c.downloadFile, c.kind, c.gzipBytes, c.rawBytes, c.sha256Gz, c.sha256Raw))
            }
            asr.packs.forEach { p ->
                add(asset(p.id, p.file, p.downloadFile, "pack", p.gzipBytes, p.rawBytes, p.sha256Gz, p.sha256Raw))
            }
        }
        val translation = tr.assets.values.map { a ->
            asset(a.id, a.file, a.downloadFile, "asset", a.gzipBytes, a.rawBytes, a.sha256Gz, a.sha256Raw)
        }
        return "{\"schema\":1,\"manifestVersion\":$version,\"catalogEpoch\":1," +
            "\"speech\":{\"repository\":${q(asr.upstream.repository)},\"revision\":${q(asr.upstream.revision)},\"modelRevision\":${q(asr.upstream.modelRevision)},\"downloadBase\":${q(asr.upstream.downloadBase)},\"assets\":[${speech.joinToString(",")}]}," +
            "\"translation\":{\"repository\":${q(tr.upstream.repository)},\"revision\":${q(tr.upstream.revision)},\"downloadBase\":${q(tr.upstream.downloadBase)},\"assets\":[${translation.joinToString(",")}]}}"
    }

    @Test fun modelUpdatesCheckAutoToggleSavedManifestAndPersistence() {
        val dir = File(app.cacheDir, "vm-updates-${System.nanoTime()}").apply { mkdirs() }
        val srcModels = File(assetsRoot, "models")
        srcModels.listFiles()?.forEach { f -> f.copyTo(File(dir, f.name), overwrite = true) }
        AppPrefs.clear(app)
        val prefs = AppPrefs(app)
        prefs.setAutoModelUpdates(false)
        val manifestJson = manifestJsonFromCatalogs()
        val fetches = AtomicInteger()
        val fetcher = ManifestFetcher { fetches.incrementAndGet(); manifestJson }
        val store1 = ViewModelStore()
        val vm1 = ViewModelProvider(store1, MainViewModelFactory(app, dir, "https://updates.example/manifest.json", fetcher))[MainViewModel::class.java]
        try {
            assertEquals(ModelUpdateUi.Idle, vm1.state.value.modelUpdate)
            assertEquals(0, fetches.get()) // auto off: no launch fetch
            vm1.checkForModelUpdates()
            val upToDate = vm1.awaitState { it.modelUpdate == ModelUpdateUi.UpToDate }
            assertEquals(1, fetches.get())
            assertTrue(File(dir, "model-update-manifest.json").isFile)
            assertTrue(upToDate.modelUpdate == ModelUpdateUi.UpToDate)
            // enabling auto-check persists and triggers an immediate check
            vm1.setAutoModelUpdates(true)
            vm1.awaitState { prefs.autoModelUpdates() && it.modelUpdate == ModelUpdateUi.UpToDate && fetches.get() >= 2 }
            assertEquals(2, fetches.get())
            // no duplicate check while already on
            vm1.setAutoModelUpdates(true)
            Thread.sleep(150)
            assertEquals(2, fetches.get())
        } finally {
            AppPrefs.clear(app)
            store1.clear()
        }
        // fresh ViewModel with persisted autoModelUpdates=true checks automatically on launch (no manual call)
        val prefs2 = AppPrefs(app)
        prefs2.setAutoModelUpdates(true)
        val fetches2 = AtomicInteger()
        val fetcher2 = ManifestFetcher { fetches2.incrementAndGet(); manifestJson }
        val store2 = ViewModelStore()
        val vm2 = ViewModelProvider(store2, MainViewModelFactory(app, dir, "https://updates.example/manifest.json", fetcher2))[MainViewModel::class.java]
        try {
            vm2.awaitState { it.modelUpdate == ModelUpdateUi.UpToDate }
            assertEquals(1, fetches2.get())
        } finally {
            store2.clear()
            AppPrefs.clear(app)
            dir.deleteRecursively()
        }
    }


    @Test fun workManagerSchedulesUnmeteredChargingPeriodicModelUpdates() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        runCatching { WorkManager.getInstance(ctx).cancelUniqueWork(ModelUpdateScheduler.UNIQUE_WORK).result.get() }
        try {
            ModelUpdateScheduler.schedule(ctx)
            val deadline = System.currentTimeMillis() + 5_000
            var infos = emptyList<androidx.work.WorkInfo>()
            while (System.currentTimeMillis() < deadline) {
                infos = WorkManager.getInstance(ctx).getWorkInfosForUniqueWork(ModelUpdateScheduler.UNIQUE_WORK).get(2, java.util.concurrent.TimeUnit.SECONDS)
                if (infos.isNotEmpty()) break
                Thread.sleep(100)
            }
            assertEquals(1, infos.size)
            val wi = infos[0]
            assertEquals(NetworkType.UNMETERED, wi.constraints.requiredNetworkType)
            assertTrue(wi.constraints.requiresCharging())
            assertTrue(wi.constraints.requiresBatteryNotLow())
            assertFalse(wi.state.isFinished)
            // Re-scheduling with UPDATE policy keeps a single unique periodic work item.
            ModelUpdateScheduler.schedule(ctx)
            val again = WorkManager.getInstance(ctx).getWorkInfosForUniqueWork(ModelUpdateScheduler.UNIQUE_WORK).get(2, java.util.concurrent.TimeUnit.SECONDS)
            assertEquals(1, again.size)
        } finally {
            ModelUpdateScheduler.cancel(ctx)
            runCatching { WorkManager.getInstance(ctx).cancelUniqueWork(ModelUpdateScheduler.UNIQUE_WORK).result.get(2, java.util.concurrent.TimeUnit.SECONDS) }
        }
    }
}
