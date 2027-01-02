package com.tinyasr.sample.ime

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import android.content.Intent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.EditText
import com.tinyasr.android.AsrEvent
import com.tinyasr.android.Language
import com.tinyasr.android.LanguageInfo
import com.tinyasr.android.ListeningOptions
import com.tinyasr.android.ListeningSession
import com.tinyasr.android.ModelFiles
import com.tinyasr.android.PrepareProgress
import com.tinyasr.android.TinyAsr
import com.tinyasr.android.TinyAsrCatalog
import com.tinyasr.android.TinyAsrConfig
import com.tinyasr.android.TinyTranslate
import com.tinyasr.android.TinyTranslateCatalog
import com.tinyasr.android.TranscribeOptions
import com.tinyasr.android.TranscriptionProgress
import com.tinyasr.android.TranscriptionResult
import com.tinyasr.android.TranslateConfig
import com.tinyasr.android.TranslateFiles
import com.tinyasr.android.TranslateModelSource
import com.tinyasr.android.Threading
import com.tinyasr.android.create
import com.tinyasr.android.loadTinyAsrCatalog
import com.tinyasr.android.loadTinyTranslateCatalog
import com.tinyasr.sample.domain.AppLanguage
import com.tinyasr.sample.domain.AppPreferences
import com.tinyasr.sample.domain.AsrEngine
import com.tinyasr.sample.domain.AudioSource
import com.tinyasr.sample.domain.ClipboardWriter
import com.tinyasr.sample.domain.DownloadProgress
import com.tinyasr.sample.domain.InstalledModel
import com.tinyasr.sample.domain.ModelRepository
import com.tinyasr.sample.domain.ModelResolution
import com.tinyasr.sample.domain.RecognitionSettings
import com.tinyasr.sample.domain.ThemeMode
import com.tinyasr.sample.domain.TinyTranslateEngineAdapter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.InputStream

/** End-to-end keyboard lint: real TinyTranslate packs + fake ASR stream + deterministic input. */
@RunWith(AndroidJUnit4::class)
class ImeRealTranslationTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val asrCatalog = loadTinyAsrCatalog()
    private val trCatalog = loadTinyTranslateCatalog()
    private val faInfo = asrCatalog.findLanguage("fa")!!

    private class FakeSession : ListeningSession {
        private val ch = Channel<AsrEvent>(Channel.UNLIMITED)
        override val events: Flow<AsrEvent> = ch.receiveAsFlow()
        private val lang = MutableStateFlow<LanguageInfo?>(null)
        override val language: StateFlow<LanguageInfo?> = lang.asStateFlow()
        fun emit(e: AsrEvent) { ch.trySend(e) }
        override suspend fun stop() { ch.close() }
        override suspend fun switchLanguage(language: Language, onProgress: (PrepareProgress) -> Unit): LanguageInfo? = null
        override fun cancel() { ch.close() }
    }

    private class FakeEngine(private val fa: LanguageInfo) : AsrEngine {
        var session = FakeSession()
        override val isPrepared: Boolean = true
        override val preparedLanguage: LanguageInfo? = fa
        override val currentLanguage: Language = Language.AUTO
        override suspend fun prepare(onProgress: (PrepareProgress) -> Unit) = onProgress(PrepareProgress.Ready(fa))
        override suspend fun switchLanguage(language: Language, onProgress: (PrepareProgress) -> Unit): LanguageInfo? = fa
        override suspend fun transcribe(source: AudioSource, options: TranscribeOptions, onProgress: (TranscriptionProgress) -> Unit): TranscriptionResult = error("unused")
        override fun startListening(options: ListeningOptions): ListeningSession { session = FakeSession(); return session }
        override suspend fun unload() {}
        override fun close() {}
        val sessionRef: FakeSession get() = session
    }


    /** Minimal in-memory view of the focused field: composing span replaced at the cursor. */
    private class FieldInput : ImeInput {
        var field = ""
        private var composingStart = -1
        private var composingText = ""
        override fun setComposing(text: String) {
            if (composingStart < 0) composingStart = field.length
            composingText = text
        }
        override fun finishComposing() {
            if (composingStart >= 0) {
                field = field.substring(0, composingStart) + composingText
                composingStart = -1
                composingText = ""
            }
        }
        override fun commitText(text: String) {
            finishComposing()
            field += text
        }
        override fun deleteBackward() { finishComposing(); if (field.isNotEmpty()) field = field.dropLast(1) }
        override fun replaceBeforeCursor(expected: String, replacement: String): Boolean {
            finishComposing()
            if (!field.endsWith(expected)) return false
            field = field.dropLast(expected.length) + replacement
            return true
        }
        override fun deleteWord(): Boolean {
            finishComposing()
            if (field.isEmpty()) return false
            field = field.substringBeforeLast(' ').substringBeforeLast('\n')
            return true
        }
        override fun moveCursor(steps: Int) {}
        override fun deleteInsertedText(expected: String): Boolean {
            finishComposing()
            if (expected.isEmpty() || !field.endsWith(expected)) return false
            field = field.dropLast(expected.length)
            return true
        }
        override fun sendSpace() { finishComposing(); field += " " }
        override fun sendEnter(): Boolean { finishComposing(); field += "\n"; return false }
        override fun hideKeyboard() {}
        override fun openApp() {}
    }

    private class FakeRepo(override val catalog: TinyAsrCatalog, override val translateCatalog: TinyTranslateCatalog) : ModelRepository {
        override val modelDirectory: File = File("/tmp/ime-real-translation")
        override val progress: StateFlow<DownloadProgress?> = MutableStateFlow(null)
        override fun resolve(language: Language, packId: String?): ModelResolution = ModelResolution.Unsupported(language.code)
        override fun installed(assetId: String): InstalledModel? = null
        override fun installedPacks(): List<String> = emptyList()
        override fun cacheSizeBytes(): Long = 0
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

    private class FakePrefs : AppPreferences {
        var translate = true
        var target: String? = null
        override fun themeMode(): ThemeMode = ThemeMode.System
        override fun setThemeMode(mode: ThemeMode) {}
        override fun appLanguage(): AppLanguage = AppLanguage.English
        override fun setAppLanguage(language: AppLanguage) {}
        override fun keyboardLanguage(): String? = null
        override fun setKeyboardLanguage(code: String) {}
        override fun keyboardTranslateEnabled(): Boolean = translate
        override fun setKeyboardTranslateEnabled(enabled: Boolean) { translate = enabled }
        override fun keyboardTranslateTarget(): String? = target
        override fun setKeyboardTranslateTarget(code: String?) { target = code }
    }

    private class FakeClipboard : ClipboardWriter {
        override fun copy(label: String, text: String): Boolean = true
    }

    private fun waitUntil(timeoutMs: Long = 15_000, cond: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (cond()) return
            Thread.sleep(20)
        }
        fail("timed out waiting for condition")
    }

    @Test fun realisticKeyboardTranslationTypesEnglishNotPersianAndNeverDuplicatesPreviousDictation() = runBlocking {
        val dir = File("/data/local/tmp/tinyasr/translate")
        assertTrue("missing translate fixtures", File(dir, "core.ttpack").isFile)
        val source = object : TranslateModelSource {
            override suspend fun resolve(source: Language, target: Language): TranslateFiles? {
                val s = trCatalog.resolve(source)?.code ?: return null
                val t = trCatalog.resolve(target)?.code ?: return null
                fun f(n: String): File? = File(dir, n).takeIf { it.isFile }
                val core = f("core.ttpack") ?: return null
                val src = f("$s.ttpack") ?: return null
                val srcIn = f("${s}_in.ttpack") ?: return null
                val tgt = f("$t.ttpack") ?: return null
                val tgtOut = f("${t}_out.ttpack") ?: return null
                return TranslateFiles(core, src, srcIn, tgt, tgtOut)
            }
        }
        val engines = mutableListOf<FakeEngine>()
        val input = FieldInput()
        val recognition = FakeEngine(faInfo)
        val scope = CoroutineScope(SupervisorJob())
        val controller = VoiceImeController(
            repository = FakeRepo(asrCatalog, trCatalog),
            modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
            translateModelSource = source,
            engineFactory = { cfg -> recognition.also { engines.add(it) } },
            translatorFactory = { cfg ->
                TinyTranslateEngineAdapter(TinyTranslate.create(context, cfg.copy(threads = Threading.Fixed(2))))
            },
            preferences = FakePrefs().apply { translate = true; target = null },
            clipboard = FakeClipboard(),
            strings = AndroidImeStrings(context),
            input = input,
            scope = scope,
            hasMicPermission = { true },
        )
        try {
            // First utterance: Persian speech with automatic target -> must commit English translation.
            controller.onMicClick()
            waitUntil { controller.state.value.listening }
            recognition.session.emit(AsrEvent.LanguageDetected(faInfo, 0.95f))
            recognition.session.emit(AsrEvent.Completed(TranscriptionResult("سلام، حال شما چطور است؟", emptyList(), emptyList(), faInfo, 1.0f, 0.95f)))
            waitUntil { controller.state.value.transcript.isNotBlank() && !controller.state.value.translating && !controller.state.value.listening }
            val first = input.field
            assertTrue("field should contain English translation, was: $first", first.contains("Hello", ignoreCase = true))
            assertFalse("field must not stay Persian: $first", first.contains("سلام"))
            assertFalse("translation must not error: ${controller.state.value.status}", controller.state.value.statusIsError)

            // Second utterance: previous text must remain once and new translation appended once (no duplicates).
            controller.onMicClick()
            waitUntil { controller.state.value.listening }
            recognition.session.emit(AsrEvent.LanguageDetected(faInfo, 0.95f))
            recognition.session.emit(AsrEvent.Completed(TranscriptionResult("امروز هوا خیلی خوب است.", emptyList(), emptyList(), faInfo, 1.0f, 0.95f)))
            waitUntil { controller.state.value.transcript.isNotBlank() && !controller.state.value.translating && !controller.state.value.listening && input.field != first }
            val second = input.field
            val firstCount = Regex(Regex.escape(first), RegexOption.IGNORE_CASE).findAll(second).count()
            assertEquals("previous dictation must appear exactly once; field=$second", 1, firstCount)
            assertTrue("second utterance translated: $second", second.length > first.length + 10)
            assertFalse("previous Persian source must not be duplicated: $second", Regex("سلام.*سلام").containsMatchIn(second))
        } finally {
            controller.dispose()
            scope.cancel()
        }
    }
    private class RealInput(private val instr: android.app.Instrumentation, private val ic: InputConnection, private val readField: () -> String = { "" }, val calls: MutableList<String> = mutableListOf()) : ImeInput {
        override fun setComposing(text: String) {
            calls.add("preCompose($text)=>${readField()}")
            instr.runOnMainSync { ic.setComposingText(text, 1) }
            calls.add("composing:$text=>${readField()}")
        }
        override fun finishComposing() { instr.runOnMainSync { ic.finishComposingText() }; calls.add("finish=>${readField()}") }
        override fun commitText(text: String) { instr.runOnMainSync { ic.commitText(text, 1) } }
        override fun deleteBackward() { instr.runOnMainSync { ic.deleteSurroundingTextInCodePoints(1, 0) } }
        override fun replaceBeforeCursor(expected: String, replacement: String): Boolean {
            var ok = false
            instr.runOnMainSync {
                val ex = ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)
                val text = ex?.text
                if (ex != null && text != null && ex.selectionStart == ex.selectionEnd) {
                    val end = ex.selectionEnd
                    val start = end - expected.length
                    if (expected.isNotEmpty() && start >= 0 && end <= text.length && text.subSequence(start, end).toString() == expected) {
                        ok = ic.deleteSurroundingTextInCodePoints(Character.codePointCount(text, start, end), 0)
                        if (ok && replacement.isNotEmpty()) { ic.commitText(replacement, 1) }
                    }
                }
            }
            return ok
        }
        override fun deleteInsertedText(expected: String): Boolean {
            var ok = false
            instr.runOnMainSync {
                ok = VoiceImeService.deleteInsertedTextAtCursor(ic, expected)
            }
            return ok
        }
        override fun sendSpace() { instr.runOnMainSync { ic.commitText(" ", 1) } }
        override fun sendEnter(): Boolean { instr.runOnMainSync { ic.commitText("\n", 1) }; return false }
        override fun hideKeyboard() {}
        override fun openApp() {}
    }

    @Test fun realEditTextConnectionDoesNotDuplicateAcrossTwoDictationSessions() = runBlocking {
        val instr = InstrumentationRegistry.getInstrumentation()
        val activity = instr.startActivitySync(Intent(instr.targetContext, ImeTestActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            val edit = activity.findViewById<EditText>(android.R.id.edit)
            val ic = { instr.runOnMainSync { } ; lateinit var c: InputConnection; instr.runOnMainSync { c = edit.onCreateInputConnection(EditorInfo())!! }; c }
            val connection = ic()
            val recognition = FakeEngine(faInfo)
            val scope = CoroutineScope(SupervisorJob())
            val realInput = RealInput(instr, connection, { var t = ""; instr.runOnMainSync { t = edit.text.toString() + "|" + edit.selectionStart + "," + edit.selectionEnd }; t })
            val controller = VoiceImeController(
                repository = FakeRepo(asrCatalog, trCatalog),
                modelSource = object : com.tinyasr.android.ModelSource { override suspend fun resolve(language: Language): ModelFiles? = null },
                translateModelSource = object : TranslateModelSource { override suspend fun resolve(source: Language, target: Language): TranslateFiles? = null },
                engineFactory = { recognition },
                translatorFactory = { error("translation disabled") },
                preferences = FakePrefs().apply { translate = false },
                clipboard = FakeClipboard(),
                strings = AndroidImeStrings(context),
                input = realInput,
                scope = scope,
                hasMicPermission = { true },
            )
            fun fieldText(): String = runBlocking { var t = ""; instr.runOnMainSync { t = edit.text.toString() }; t }
            try {
                controller.onMicClick()
                waitUntil { controller.state.value.listening }
                recognition.session.emit(AsrEvent.Completed(TranscriptionResult("متن اول", emptyList(), emptyList(), faInfo, 1f, null)))
                waitUntil { !controller.state.value.listening && controller.state.value.transcript == "متن اول" }
                val afterFirst = fieldText()
                assertEquals("first dictation field", "متن اول", afterFirst)
                controller.onMicClick()
                waitUntil { controller.state.value.listening }
                recognition.session.emit(AsrEvent.Completed(TranscriptionResult("متن دوم", emptyList(), emptyList(), faInfo, 1f, null)))
                waitUntil { !controller.state.value.listening && controller.state.value.transcript == "متن دوم" && fieldText().contains("متن دوم") }
                val text = fieldText()
                assertEquals("calls=${realInput.calls} field=$text", "متن اولمتن دوم", text)
            } finally {
                controller.dispose(); scope.cancel()
            }
        } finally {
            instr.runOnMainSync { activity.finish() }
        }
    }

}
