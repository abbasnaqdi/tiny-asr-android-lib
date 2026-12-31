package com.tinyasr.sample.ime

import android.content.Context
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

    @Test fun voiceImeViewRendersAndDispatchesAllActions() {
        AppPrefs.clear(context)
        val view = VoiceImeView(context)
        val clicks = mutableListOf<String>()
        view.bind(
            onMic = { clicks.add("mic") }, onCopy = { clicks.add("copy") }, onClear = { clicks.add("clear") },
            onLanguage = { clicks.add("lang") }, onBackspace = { clicks.add("back") }, onSpace = { clicks.add("space") },
            onEnter = { clicks.add("enter") }, onHide = { clicks.add("hide") }, onOpenApp = { clicks.add("open") },
        )
        view.applyTheme(false)
        view.applyTheme(true)
        val strings = AndroidImeStrings(context)
        view.render(VoiceImeState(status = "idle", transcript = "", language = Language.AUTO), strings)
        assertEquals("idle", view.status.text.toString())
        assertEquals(strings.empty(), view.transcript.text.toString())
        assertEquals(strings.micStart(), view.micButton.text.toString())
        assertEquals(strings.languageLabel(Language.AUTO), view.languageButton.text.toString())
        assertEquals(android.view.View.GONE, view.openAppButton.visibility)
        assertFalse(view.copyButton.isEnabled)
        view.render(
            VoiceImeState(
                listening = true, preparing = true, status = "listening", transcript = "سلام دنیا",
                copied = true, language = Language.PERSIAN, permissionNeeded = true,
            ),
            strings,
        )
        assertEquals("سلام دنیا", view.transcript.text.toString())
        assertEquals(strings.copied(), view.copyButton.text.toString())
        assertEquals(strings.micStop(), view.micButton.text.toString())
        assertEquals(strings.languageLabel(Language.PERSIAN), view.languageButton.text.toString())
        assertEquals(android.view.View.VISIBLE, view.openAppButton.visibility)
        assertEquals(android.view.View.LAYOUT_DIRECTION_RTL, view.transcript.layoutDirection)
        assertTrue(view.copyButton.isEnabled)
        view.render(VoiceImeState(transcript = "hello", language = Language.ENGLISH), strings)
        assertEquals(android.view.View.LAYOUT_DIRECTION_LTR, view.transcript.layoutDirection)
        for (b in listOf(view.micButton, view.copyButton, view.clearButton, view.languageButton, view.backspaceButton, view.spaceButton, view.enterButton, view.hideButton, view.openAppButton)) b.performClick()
        assertEquals(listOf("mic", "copy", "clear", "lang", "back", "space", "enter", "hide", "open"), clicks)
    }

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
            )
            for (e in errors) assertTrue(ui.error(e).isNotBlank())
            val ime = AndroidImeStrings(localized)
            for (f in listOf(
                ime.statusIdle(), ime.statusListening(), ime.statusPreparing(),
                ime.statusDownloading("vad", 1, 2), ime.statusDownloading("tinylid", 1, 2), ime.statusDownloading("tinypar", 1, 2), ime.statusDownloading("fa", 1, 2),
                ime.statusPermission(), ime.statusError("bad"), ime.empty(), ime.copy(), ime.copied(), ime.clear(),
                ime.micStart(), ime.micStop(), ime.space(), ime.backspace(), ime.enter(), ime.hide(), ime.openApp(), ime.transcriptLabel(),
                ime.languageLabel(Language.AUTO), ime.languageLabel(Language.ENGLISH), ime.languageLabel(Language.PERSIAN), ime.languageLabel(Language.GERMAN),
            )) assertTrue(f.isNotBlank())
            for (e in errors) assertTrue(ime.error(e).isNotBlank())
        }
    }

    @Test fun serviceRepositoryAndThemeHelpersAndImeRegistration() {
        AppPrefs.clear(context)
        assertFalse(VoiceImeService.isDark(context))
        AppPrefs(context).setThemeMode(ThemeMode.Dark)
        assertTrue(VoiceImeService.isDark(context))
        AppPrefs(context).setThemeMode(ThemeMode.Light)
        assertFalse(VoiceImeService.isDark(context))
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
                android.content.Intent().setClassName(instr.context.packageName, "com.tinyasr.sample.ime.ImeTestActivity"),
                0,
            )
            assertNotNull("test activity should resolve", unit)
            sh("am start -n ${instr.context.packageName}/com.tinyasr.sample.ime.ImeTestActivity")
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

}
