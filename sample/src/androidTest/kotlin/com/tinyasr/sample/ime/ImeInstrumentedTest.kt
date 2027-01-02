package com.tinyasr.sample.ime

import android.content.Context
import android.content.Intent
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tinyasr.android.Language
import com.tinyasr.android.TinyAsrException
import com.tinyasr.sample.data.prefs.AppPrefs
import com.tinyasr.sample.data.prefs.withAppLocale
import com.tinyasr.sample.domain.AppLanguage
import com.tinyasr.sample.domain.ModelRepositoryException
import com.tinyasr.sample.domain.ThemeMode
import com.tinyasr.sample.ui.AndroidUiStrings
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class ImeInstrumentedTest {
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun androidStringsCoverAllErrorsAndLanguages() {
        AppPrefs.clear(context)
        for (lang in AppLanguage.entries) {
            val localized = context.withAppLocale(lang, setDefault = false)
            val ui = AndroidUiStrings(localized, lang)
            ui.setLanguage(lang)
            assertTrue(ui.preparing().isNotBlank())
            assertTrue(ui.loading(null).isNotBlank())
            assertTrue(ui.loading("فارسی").isNotBlank())
            assertTrue(ui.ready().isNotBlank())
            for (id in listOf("vad", "tinylid", "tinypar", "fa")) assertTrue(ui.downloading(id, 100, 1000).isNotBlank())
            assertTrue(ui.permissionDenied().isNotBlank())
            assertTrue(ui.preparationFailed().isNotBlank())
            assertTrue(ui.liveFailed().isNotBlank())
            assertTrue(ui.transcriptionFailed().isNotBlank())
            assertTrue(ui.transcriptLabel().isNotBlank())
            assertTrue(ui.modelUpdatesNotConfigured().isNotBlank())
            assertTrue(ui.modelUpdatesBusy().isNotBlank())
            assertTrue(ui.translationSameLanguage().isNotBlank())
            val errors = listOf<Throwable>(
                TinyAsrException.NativeLoad("x"), TinyAsrException.UnsupportedAbi(listOf("x")),
                TinyAsrException.UnsupportedLanguage("xx"), TinyAsrException.UnsupportedDetectedLanguage("ca", 0.5f),
                TinyAsrException.NoSpeechDetected(), TinyAsrException.ModelMissing("fa"),
                TinyAsrException.ModelIncompatible("r"), TinyAsrException.AudioDecode("x"),
                TinyAsrException.InvalidInput("bad"), TinyAsrException.PermissionRequired(),
                TinyAsrException.Inference("inf"), TinyAsrException.EngineClosed(), TinyAsrException.Busy("x"),
                RuntimeException("plain"), RuntimeException(),
                ModelRepositoryException.InvalidInput("ri"), ModelRepositoryException.InsufficientStorage(1, 0),
                ModelRepositoryException.ModelMissing("fa"), ModelRepositoryException.Download("fa", "net"),
                ModelRepositoryException.CorruptAsset("fa", "sha"),
                ModelRepositoryException.UpdateManifest("bad"), ModelRepositoryException.UpdateRequired("new app"),
            )
            for (e in errors) assertTrue(ui.error(e).isNotBlank())
            val ime = AndroidImeStrings(localized)
            for (f in listOf(
                ime.statusIdle(), ime.statusListening(), ime.statusPreparing(),
                ime.statusDownloading("vad", 1, 2), ime.statusDownloading("tinylid", 1, 2), ime.statusDownloading("tinypar", 1, 2), ime.statusDownloading("fa", 1, 2),
                ime.statusPermission(), ime.statusError("bad"), ime.empty(), ime.copy(), ime.copied(), ime.clear(),
                ime.micStart(), ime.micStop(), ime.space(), ime.backspace(), ime.enter(), ime.hide(), ime.openApp(), ime.transcriptLabel(),
                ime.languageLabel(Language.AUTO), ime.languageLabel(Language.ENGLISH), ime.languageLabel(Language.PERSIAN), ime.languageLabel(Language.GERMAN),
                ime.languageTitle(), ime.searchLanguages(), ime.automaticTitle(), ime.shift(), ime.letters(), ime.symbols(),
                ime.switchLayout(), ime.languageButtonLabel(), ime.numbersKey(),
                ime.statusTranslating(), ime.translate(), ime.translateSpeechDesc(), ime.translateOnDesc(), ime.translateOffDesc(),
                ime.translateTargetTitle(), ime.translateAutoTarget(), ime.translateTargetButtonLabel(), ime.options(), ime.numberRow(),
                ime.keyboardOptionsTitle(), ime.layoutEnglish(), ime.layoutPersian(), ime.capsLock(), ime.translationSameLanguage(),
                ime.statusDownloading("core", 1, 2), ime.statusDownloading("tt_fa", 1, 2), ime.statusDownloading("tt_en_in", 1, 2),
                ime.close(), ime.noLanguagesFound(), ime.done(), ime.zwnj(), ime.actionSearch(), ime.actionSend(),
                ime.actionNext(), ime.actionDone(), ime.actionGo(), ime.actionPrevious(), ime.switchKeyboard(),
                ime.paste(), ime.emoji(),
            )) assertTrue(f.isNotBlank())
            for (e in errors) assertTrue(ime.error(e).isNotBlank())
        }
    }

    @Test fun serviceRepositoryAndThemeHelpersAndImeRegistration() {
        AppPrefs.clear(context)
        val systemNight = (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        // Keyboard theme follows the system dark/light setting, not the app's manual theme override.
        assertEquals(systemNight, VoiceImeService.isDark(context))
        AppPrefs(context).setThemeMode(ThemeMode.Dark)
        assertEquals(systemNight, VoiceImeService.isDark(context))
        AppPrefs(context).setThemeMode(ThemeMode.Light)
        assertEquals(systemNight, VoiceImeService.isDark(context))
        AppPrefs(context).setThemeMode(ThemeMode.System)
        val repo = com.tinyasr.sample.data.model.ModelRepositoryFactory.create(context)
        assertTrue(repo.catalog.packs.isNotEmpty())
        // The IME service is declared with the InputMethod intent filter and method.xml.
        val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("ime list -a -s")
        val output = android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { it.readText() }
        assertTrue("IME list output: $output", output.contains("com.tinyasr.sample/.ime.VoiceImeService") || output.contains("com.tinyasr.sample/com.tinyasr.sample.ime.VoiceImeService"))
    }
    @Test fun voiceImeServiceBindsAndHandlesInputConnectionCallbacks() {
        val instr = InstrumentationRegistry.getInstrumentation()
        val ui = instr.uiAutomation
        fun sh(cmd: String): String {
            val pfd = ui.executeShellCommand(cmd)
            return android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { it.readText() }
        }
        val previous = sh("settings get secure default_input_method").trim()
        try {
            sh("ime enable com.tinyasr.sample/.ime.VoiceImeService")
            sh("ime set com.tinyasr.sample/.ime.VoiceImeService")
            val unit = instr.targetContext.packageManager.resolveActivity(
                android.content.Intent().setClassName(instr.targetContext.packageName, "com.tinyasr.sample.ime.ImeTestActivity"),
                0,
            )
            assertNotNull("test activity should resolve", unit)
            sh("am start -n ${instr.targetContext.packageName}/com.tinyasr.sample.ime.ImeTestActivity")
            val deadline = System.currentTimeMillis() + 8_000
            var bound = false
            while (System.currentTimeMillis() < deadline) {
                val dump = sh("dumpsys input_method")
                if (dump.contains("mCurMethodId=com.tinyasr.sample/.ime.VoiceImeService") && dump.contains("mInputShown=true")) {
                    bound = true; break
                }
                Thread.sleep(200)
            }
            assertTrue("IME service did not bind/show", bound)
            // Let onStartInputView / view rendering settle; then press the hardware back key.
            Thread.sleep(500)
            sh("input keyevent 4")
        } finally {
            if (previous.isNotEmpty() && !previous.contains("tinyasr")) {
                sh("ime set $previous")
            }
            sh("am force-stop com.tinyasr.sample.test")
            AppPrefs.clear(context)
        }
    }

    @Test fun androidImeStringsRefreshUpdatesLocaleAndNewErrorCodes() {
        AppPrefs.clear(context)
        val prefs = AppPrefs(context)
        prefs.setAppLanguage(AppLanguage.English)
        val strings = AndroidImeStrings(context)
        val english = strings.micStart()
        prefs.setAppLanguage(AppLanguage.Persian)
        strings.refresh()
        val persian = strings.micStart()
        assertNotEquals(english, persian)
        assertTrue(strings.translationSameLanguage().isNotBlank())
        assertTrue(strings.error(TinyAsrException.InvalidInput("raw english must not leak")).isNotBlank())
        assertFalse(strings.error(TinyAsrException.InvalidInput("raw english must not leak")).contains("raw english"))
        AppPrefs.clear(context)
    }


    @Test fun realInputConnectionHelpersBackspaceSelectionClearAndEditorAction() {
        val instr = InstrumentationRegistry.getInstrumentation()
        val activity = instr.startActivitySync(
            Intent(instr.targetContext, ImeTestActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        try {
            instr.runOnMainSync {
                val edit = activity.findViewById<EditText>(android.R.id.edit)
                edit.setText("abc😀")
                edit.setSelection(edit.length())
                val ic1 = edit.onCreateInputConnection(EditorInfo())!!
                // Code-point-safe backspace removes the surrogate-pair emoji as one unit.
                assertTrue(VoiceImeService.performBackspace(ic1))
                assertEquals("abc", edit.text.toString())
                // Existing selection is deleted first instead of a single char before selection end.
                edit.setText("hello world")
                edit.setSelection(0, 5)
                val ic2 = edit.onCreateInputConnection(EditorInfo())!!
                assertTrue(VoiceImeService.performBackspace(ic2))
                assertEquals(" world", edit.text.toString())
                // Clear suffix only when cursor is collapsed and suffix matches exactly.
                edit.setText("keep")
                edit.setSelection(4)
                val ic3 = edit.onCreateInputConnection(EditorInfo())!!
                assertTrue(VoiceImeService.deleteInsertedTextAtCursor(ic3, "keep"))
                assertEquals("", edit.text.toString())
                edit.setText("hi😀")
                edit.setSelection(edit.length())
                val ic4 = edit.onCreateInputConnection(EditorInfo())!!
                assertTrue(VoiceImeService.deleteInsertedTextAtCursor(ic4, "hi😀"))
                assertEquals("", edit.text.toString())
                edit.setText("keep")
                edit.setSelection(4)
                val ic5 = edit.onCreateInputConnection(EditorInfo())!!
                assertFalse(VoiceImeService.deleteInsertedTextAtCursor(ic5, "x"))
                assertFalse(VoiceImeService.deleteInsertedTextAtCursor(ic5, "keepkeep"))
                assertFalse(VoiceImeService.deleteInsertedTextAtCursor(ic5, ""))
                assertEquals("keep", edit.text.toString())
                edit.setSelection(0, 2)
                val ic6 = edit.onCreateInputConnection(EditorInfo())!!
                assertFalse(VoiceImeService.deleteInsertedTextAtCursor(ic6, "keep"))
                // Editor action path.
                var actionSeen = -1
                edit.setText("search me")
                edit.imeOptions = EditorInfo.IME_ACTION_SEARCH
                edit.setOnEditorActionListener { _, actionId, _ -> actionSeen = actionId; true }
                val actionInfo = EditorInfo().apply { imeOptions = EditorInfo.IME_ACTION_SEARCH }
                val ic7 = edit.onCreateInputConnection(actionInfo)!!
                assertTrue(VoiceImeService.performEditorEnter(ic7, actionInfo))
                assertEquals(EditorInfo.IME_ACTION_SEARCH, actionSeen)
                val noActionInfo = EditorInfo().apply { imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_ENTER_ACTION }
                assertFalse(VoiceImeService.performEditorEnter(ic7, noActionInfo))
                assertFalse(VoiceImeService.performEditorEnter(ic7, EditorInfo().apply { imeOptions = EditorInfo.IME_ACTION_NONE }))
            }
        } finally {
            instr.runOnMainSync { activity.finish() }
        }
    }

    @Test fun editorInfoAndInputKindMappingsCoverActionsAndTypes() {
        assertEquals(ImeEditorAction.Default, VoiceImeService.editorActionOf(null))
        assertEquals(ImeEditorAction.Default, VoiceImeService.editorActionOf(EditorInfo().apply { imeOptions = EditorInfo.IME_ACTION_UNSPECIFIED }))
        assertEquals(ImeEditorAction.None, VoiceImeService.editorActionOf(EditorInfo().apply { imeOptions = EditorInfo.IME_ACTION_NONE }))
        assertEquals(ImeEditorAction.Go, VoiceImeService.editorActionOf(EditorInfo().apply { imeOptions = EditorInfo.IME_ACTION_GO }))
        assertEquals(ImeEditorAction.Search, VoiceImeService.editorActionOf(EditorInfo().apply { imeOptions = EditorInfo.IME_ACTION_SEARCH }))
        assertEquals(ImeEditorAction.Send, VoiceImeService.editorActionOf(EditorInfo().apply { imeOptions = EditorInfo.IME_ACTION_SEND }))
        assertEquals(ImeEditorAction.Next, VoiceImeService.editorActionOf(EditorInfo().apply { imeOptions = EditorInfo.IME_ACTION_NEXT }))
        assertEquals(ImeEditorAction.Done, VoiceImeService.editorActionOf(EditorInfo().apply { imeOptions = EditorInfo.IME_ACTION_DONE }))
        assertEquals(ImeEditorAction.Previous, VoiceImeService.editorActionOf(EditorInfo().apply { imeOptions = EditorInfo.IME_ACTION_PREVIOUS }))
        assertEquals(
            ImeEditorAction.Default,
            VoiceImeService.editorActionOf(EditorInfo().apply { imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_ENTER_ACTION })
        )
        assertEquals(ImeInputKind.Text, VoiceImeService.inputKindOf(null))
        assertEquals(ImeInputKind.Number, VoiceImeService.inputKindOf(EditorInfo().apply { inputType = InputType.TYPE_CLASS_NUMBER }))
        assertEquals(ImeInputKind.Password, VoiceImeService.inputKindOf(EditorInfo().apply { inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD }))
        assertEquals(ImeInputKind.Phone, VoiceImeService.inputKindOf(EditorInfo().apply { inputType = InputType.TYPE_CLASS_PHONE }))
        assertEquals(ImeInputKind.Email, VoiceImeService.inputKindOf(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS }))
        assertEquals(ImeInputKind.Email, VoiceImeService.inputKindOf(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT }))
        assertEquals(ImeInputKind.Uri, VoiceImeService.inputKindOf(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI }))
        assertEquals(ImeInputKind.Password, VoiceImeService.inputKindOf(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }))
        assertEquals(ImeInputKind.Password, VoiceImeService.inputKindOf(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD }))
        assertEquals(ImeInputKind.Text, VoiceImeService.inputKindOf(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }))
    }

    @Test fun appPrefsRoundTripsRecognitionKeyboardAndLayoutSettings() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        AppPrefs.clear(context)
        val prefs = AppPrefs(context)
        assertEquals("auto", prefs.recognitionLanguage())
        assertEquals("english", prefs.keyboardLayout() ?: "english")
        prefs.setRecognitionLanguage("fa")
        prefs.setKeyboardLanguage("fa")
        prefs.setKeyboardTranslateEnabled(true)
        prefs.setKeyboardTranslateTarget("en")
        prefs.setKeyboardNumberRow(false)
        prefs.setKeyboardLayout("persian")
        prefs.setAutoModelUpdates(false)
        prefs.setUpdateChannel("beta")
        prefs.setUserDictionary(setOf("hello", "سلام"))
        prefs.setTranslationEnabled(true)
        prefs.setTranslationTarget("fa")
        val reread = AppPrefs(context)
        assertEquals("fa", reread.recognitionLanguage())
        assertEquals("fa", reread.keyboardLanguage())
        assertTrue(reread.keyboardTranslateEnabled())
        assertEquals("en", reread.keyboardTranslateTarget())
        assertFalse(reread.keyboardNumberRow())
        assertEquals("persian", reread.keyboardLayout())
        assertFalse(reread.autoModelUpdates())
        assertEquals("beta", reread.updateChannel())
        assertEquals(setOf("hello", "سلام"), reread.userDictionary())
        assertTrue(reread.translationEnabled())
        assertEquals("fa", reread.translationTarget())
        reread.setKeyboardTranslateTarget(null)
        assertNull(AppPrefs(context).keyboardTranslateTarget())
        AppPrefs.clear(context)
    }
}
