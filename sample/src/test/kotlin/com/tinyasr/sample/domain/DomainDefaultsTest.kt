package com.tinyasr.sample.domain

import com.tinyasr.android.Language
import com.tinyasr.android.LanguageInfo
import com.tinyasr.android.ListeningOptions
import com.tinyasr.android.ListeningSession
import com.tinyasr.android.ModelFiles
import com.tinyasr.android.PrepareProgress
import com.tinyasr.android.TinyAsrCatalog
import com.tinyasr.android.TranscribeOptions
import com.tinyasr.android.TranscriptionProgress
import com.tinyasr.android.TranscriptionResult
import com.tinyasr.sample.ime.ImeStrings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.InputStream

/** Exercises interface default methods used as optional app/library boundaries. */
class DomainDefaultsTest {
    private val catalog = com.tinyasr.android.loadTinyAsrCatalog()

    private class MinimalPrefs : AppPreferences {
        override fun themeMode(): ThemeMode = ThemeMode.System
        override fun setThemeMode(mode: ThemeMode) {}
        override fun appLanguage(): AppLanguage = AppLanguage.English
        override fun setAppLanguage(language: AppLanguage) {}
        override fun keyboardLanguage(): String? = null
        override fun setKeyboardLanguage(code: String) {}
    }

    private class MinimalRepository(private val cat: TinyAsrCatalog) : ModelRepository {
        override val catalog: TinyAsrCatalog = cat
        override val modelDirectory: File = File("/tmp/domain-defaults")
        override val progress: StateFlow<DownloadProgress?> = MutableStateFlow(null)
        override fun resolve(language: Language, packId: String?): ModelResolution = ModelResolution.Unsupported(language.code)
        override fun installed(assetId: String): InstalledModel? = null
        override fun installedPacks(): List<String> = listOf("fa", "vad")
        override fun cacheSizeBytes(): Long = 0L
        override suspend fun ensurePack(packId: String, onProgress: (DownloadProgress) -> Unit): InstalledModel = error("unused")
        override suspend fun ensureComponent(componentId: String, onProgress: (DownloadProgress) -> Unit): InstalledModel = error("unused")
        override suspend fun installFromFile(assetId: String, source: File, onProgress: (DownloadProgress) -> Unit): InstalledModel = error("unused")
        override suspend fun installFromUrl(assetId: String, url: String, onProgress: (DownloadProgress) -> Unit): InstalledModel = error("unused")
        override suspend fun installFromStream(assetId: String, input: InputStream, onProgress: (DownloadProgress) -> Unit): InstalledModel = error("unused")
        override suspend fun installFromAssets(assetPath: String, onProgress: (DownloadProgress) -> Unit): InstalledModel = error("unused")
        override fun delete(assetId: String): Boolean = false
        override fun deletePack(packId: String): Boolean = false
        override fun clearAll(): Boolean = false
    }

    private class MinimalImeStrings : ImeStrings {
        override fun statusIdle() = "idle"
        override fun statusListening() = "listening"
        override fun statusPreparing() = "preparing"
        override fun statusTranslating() = "translating"
        override fun statusDownloading(assetId: String, downloaded: Long, total: Long) = "$assetId:$downloaded/$total"
        override fun statusPermission() = "permission"
        override fun statusError(message: String) = "error:$message"
        override fun error(throwable: Throwable) = "err"
        override fun empty() = "empty"
        override fun copy() = "copy"
        override fun copied() = "copied"
        override fun clear() = "clear"
        override fun micStart() = "start"
        override fun micStop() = "stop"
        override fun space() = "space"
        override fun backspace() = "backspace"
        override fun enter() = "enter"
        override fun hide() = "hide"
        override fun languageLabel(language: Language) = language.code
        override fun openApp() = "open"
        override fun transcriptLabel() = "Transcript"
        override fun languageTitle() = "Language"
        override fun searchLanguages() = "Search"
        override fun automaticTitle() = "Automatic"
        override fun shift() = "Shift"
        override fun capsLock() = "Caps"
        override fun letters() = "Letters"
        override fun symbols() = "Symbols"
        override fun switchLayout() = "Switch"
        override fun languageButtonLabel() = "Language"
        override fun numbersKey() = "Numbers"
        override fun translate() = "Translate"
        override fun translateSpeechDesc() = "Translate speech"
        override fun translateOnDesc() = "On"
        override fun translateOffDesc() = "Off"
        override fun translateTargetTitle() = "Target"
        override fun translateAutoTarget() = "Auto target"
        override fun translateTargetButtonLabel() = "Target"
        override fun options() = "Options"
        override fun numberRow() = "Number row"
        override fun keyboardOptionsTitle() = "Keyboard options"
        override fun layoutEnglish() = "English"
        override fun layoutPersian() = "Persian"
    }

    private class MinimalAsrEngine : AsrEngine {
        override val isPrepared: Boolean = false
        override val preparedLanguage: LanguageInfo? = null
        override val currentLanguage: Language = Language.AUTO
        override suspend fun prepare(onProgress: (PrepareProgress) -> Unit) {}
        override suspend fun switchLanguage(language: Language, onProgress: (PrepareProgress) -> Unit): LanguageInfo? = null
        override suspend fun transcribe(source: AudioSource, options: TranscribeOptions, onProgress: (TranscriptionProgress) -> Unit): TranscriptionResult = error("unused")
        override fun startListening(options: ListeningOptions): ListeningSession = error("unused")
        override suspend fun unload() {}
        override fun close() {}
    }

    @Test fun appPreferencesDefaultsReturnSafeValuesAndAcceptWrites() {
        val p: AppPreferences = MinimalPrefs()
        assertEquals(RecognitionSettings(), p.recognitionSettings())
        p.setRecognitionSettings(RecognitionSettings(paragraphing = false))
        assertFalse(p.translationEnabled()); p.setTranslationEnabled(true)
        assertEquals("auto", p.translationTarget()); p.setTranslationTarget("fa")
        assertFalse(p.keyboardTranslateEnabled()); p.setKeyboardTranslateEnabled(true)
        assertNull(p.keyboardTranslateTarget()); p.setKeyboardTranslateTarget("en")
        assertTrue(p.keyboardNumberRow()); p.setKeyboardNumberRow(false)
        assertNull(p.keyboardLayout()); p.setKeyboardLayout("persian")
        assertTrue(p.autoModelUpdates()); p.setAutoModelUpdates(false)
        assertEquals("auto", p.recognitionLanguage()); p.setRecognitionLanguage("fa")
        assertEquals("stable", p.updateChannel()); p.setUpdateChannel("beta")
        assertTrue(p.userDictionary().isEmpty()); p.setUserDictionary(setOf("hello"))
    }

    @Test fun imeStringDefaultsAreNonBlankFallbacks() {
        val s: ImeStrings = MinimalImeStrings()
        s.refresh()
        val values = listOf(
            s.translationSameLanguage(), s.close(), s.noLanguagesFound(), s.done(), s.zwnj(),
            s.actionSearch(), s.actionSend(), s.actionNext(), s.actionDone(), s.actionGo(),
            s.actionPrevious(), s.switchKeyboard(), s.paste(), s.emoji(), s.localizedName("fa-IR") ?: "none",
        )
        assertTrue(values.all { it.isNotBlank() })
        assertNull(s.localizedName("fa-IR"))
    }

    @Test fun repositoryDefaultsAndUnconfiguredUpdates() = runBlocking {
        val r: ModelRepository = MinimalRepository(catalog)
        assertEquals(2, r.installedAssetCount())
        assertNull(r.translateCatalog)
        assertFalse(r.translatePairInstalled(Language.PERSIAN, Language.ENGLISH))
        assertEquals(0L, r.translatePairBytes(Language.PERSIAN, Language.ENGLISH))
        assertNull(r.translateFiles(Language.PERSIAN, Language.ENGLISH))
        assertFalse(r.updatesConfigured)
        assertEquals(0L, r.modelGeneration())
        r.refreshModelMetadata()
        assertEquals(0, r.applyModelUpdates(emptyList()))
        assertEquals(ModelResolution.Unsupported("fa"), r.resolve(Language.PERSIAN))
        try { r.checkModelUpdates(); fail("expected unconfigured update error") }
        catch (e: ModelRepositoryException.InvalidInput) { assertTrue(e.message!!.contains("not configured")) }
    }

    @Test fun asrEngineDefaultsAndAdaptersAreSafe() = runBlocking {
        val e: AsrEngine = MinimalAsrEngine()
        e.awaitSessionClosed()
        assertNull(e.preparedLanguage)
        assertEquals(Language.AUTO, e.currentLanguage)
        // Default-argument bridges on the interface.
        e.prepare()
        e.switchLanguage(Language.ENGLISH)
        try { e.startListening(); fail() } catch (_: IllegalStateException) { }
        try { e.transcribe(AudioSource.LocalFile(File("/tmp/none.wav"))); fail() } catch (_: IllegalStateException) { }
        assertNotNull(ModelFiles(packId = "x", asr = File("a"), vad = File("v")))
    }
}
