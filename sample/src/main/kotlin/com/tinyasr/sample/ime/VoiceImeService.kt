package com.tinyasr.sample.ime

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.text.InputType
import android.os.Build
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.inputmethodservice.InputMethodService
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.AbstractComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.tinyasr.android.TinyAsr
import com.tinyasr.android.TinyTranslate
import com.tinyasr.android.create
import com.tinyasr.sample.MainActivity
import com.tinyasr.sample.data.AndroidClipboard
import com.tinyasr.sample.data.model.DefaultModelRepository
import com.tinyasr.sample.data.model.ModelRepositoryFactory
import com.tinyasr.sample.data.model.RepositoryModelSource
import com.tinyasr.sample.data.prefs.AppPrefs
import com.tinyasr.sample.domain.TinyAsrEngineAdapter
import com.tinyasr.sample.domain.TinyTranslateEngineAdapter
import com.tinyasr.sample.domain.ThemeMode
import com.tinyasr.sample.ui.DarkKeyboardPalette
import com.tinyasr.sample.ui.LightKeyboardPalette
import com.tinyasr.sample.ui.TinyAsrTheme
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.WindowCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * System keyboard (InputMethodService) hosting the fully Compose [VoiceImePanel].
 * Thin Android host: lifecycle owners for ComposeView, InputConnection adapter and one warm
 * Fast-preset engine managed by [VoiceImeController]; no brand/preview duplication.
 */
class VoiceImeService : InputMethodService(), ImeInput, LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    private val store = ViewModelStore()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var repository: DefaultModelRepository
    private lateinit var controller: VoiceImeController
    private lateinit var strings: AndroidImeStrings
    private var editorInfo: EditorInfo? = null

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry
    override val viewModelStore: ViewModelStore get() = store

    override fun onCreate() {
        super.onCreate()
        savedStateController.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
        val prefs = AppPrefs(this)
        repository = ModelRepositoryFactory.create(this)
        strings = AndroidImeStrings(this)
        controller = VoiceImeController(
            repository = repository,
            modelSource = RepositoryModelSource(repository),
            translateModelSource = RepositoryModelSource(repository),
            engineFactory = { config -> TinyAsrEngineAdapter(TinyAsr.create(this, config)) },
            translatorFactory = { config -> TinyTranslateEngineAdapter(TinyTranslate.create(this, config)) },
            preferences = prefs,
            clipboard = AndroidClipboard(this),
            strings = strings,
            input = this,
            scope = scope,
            hasMicPermission = { checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED },
            extraDictionaryWords = SystemDictionaryReader.read(this),
        )
    }

    override fun onCreateInputView(): View {
        applyWindowPalette()
        return ImeComposeView(this)
    }

    /** Keeps the system navigation-bar strip identical to the keyboard background (no black mismatch). */
    private fun applyWindowPalette() {
        val dark = isDark(this)
        val bg = (if (dark) DarkKeyboardPalette else LightKeyboardPalette).background.toArgb()
        val w = window?.window ?: return
        w.decorView.setBackgroundColor(bg)
        @Suppress("DEPRECATION")
        w.setNavigationBarColor(bg)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            @Suppress("DEPRECATION")
            w.isNavigationBarContrastEnforced = false
        }
        WindowCompat.getInsetsController(w, w.decorView).isAppearanceLightNavigationBars = !dark
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        if (!restarting) controller.onInputTargetChanged()
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        editorInfo = info
        controller.setEditorInfo(editorActionOf(info), inputKindOf(info))
        strings.refresh()
        controller.refreshPreferences()
        applyWindowPalette()
        val state = lifecycleRegistry.currentState
        if (state != Lifecycle.State.RESUMED && state != Lifecycle.State.DESTROYED) lifecycleRegistry.currentState = Lifecycle.State.RESUMED
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        controller.onInputViewHidden()
        moveLifecycleToCreated()
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        controller.onInputViewHidden()
        moveLifecycleToCreated()
    }

    override fun onWindowShown() {
        super.onWindowShown()
        applyWindowPalette()
    }

    private fun moveLifecycleToCreated() {
        val state = lifecycleRegistry.currentState
        if (state != Lifecycle.State.CREATED && state != Lifecycle.State.DESTROYED) {
            lifecycleRegistry.currentState = Lifecycle.State.CREATED
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        strings.refresh()
        controller.refreshPresentation()
        applyWindowPalette()
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onDestroy() {
        controller.dispose()
        store.clear()
        if (lifecycleRegistry.currentState != Lifecycle.State.DESTROYED) lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        scope.cancel()
        super.onDestroy()
    }

    override fun setComposing(text: String) {
        currentInputConnection?.setComposingText(text, 1)
    }

    override fun finishComposing() {
        currentInputConnection?.finishComposingText()
    }

    override fun commitText(text: String) {
        currentInputConnection?.commitText(text, 1)
    }

    override fun deleteBackward() {
        val ic: InputConnection = currentInputConnection ?: return
        if (!performBackspace(ic)) sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
    }

    override fun deleteWord(): Boolean {
        val ic = currentInputConnection ?: return false
        return try {
            val extracted = ic.getExtractedText(ExtractedTextRequest(), 0) ?: return false
            val text = extracted.text ?: return false
            if (extracted.selectionStart != extracted.selectionEnd) {
                ic.commitText("", 1)
                return true
            }
            val end = extracted.selectionEnd
            if (end <= 0 || end > text.length) return false
            var i = end
            while (i > 0 && text[i - 1].isWhitespace()) i--
            val wordEnd = i
            while (i > 0 && !text[i - 1].isWhitespace()) i--
            if (i == wordEnd) return false
            ic.deleteSurroundingTextInCodePoints(Character.codePointCount(text, i, end), 0)
        } catch (_: Throwable) { false }
    }

    override fun moveCursor(steps: Int) {
        val ic = currentInputConnection ?: return
        val key = if (steps < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        repeat(kotlin.math.abs(steps).coerceAtMost(40)) {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        }
    }

    override fun replaceBeforeCursor(expected: String, replacement: String): Boolean {
        if (expected.isEmpty()) return false
        val ic = currentInputConnection ?: return false
        return try {
            val extracted = ic.getExtractedText(ExtractedTextRequest(), 0) ?: return false
            val text = extracted.text ?: return false
            if (extracted.selectionStart != extracted.selectionEnd) return false
            val end = extracted.selectionEnd
            val start = end - expected.length
            if (start < 0 || end > text.length || text.subSequence(start, end).toString() != expected) return false
            if (!ic.deleteSurroundingTextInCodePoints(expected.codePointCount(0, expected.length), 0)) return false
            ic.commitText(replacement, 1)
            true
        } catch (_: Throwable) { false }
    }

    override fun deleteInsertedText(expected: String): Boolean {
        val ic = currentInputConnection ?: return false
        return deleteInsertedTextAtCursor(ic, expected)
    }

    override fun sendSpace() {
        currentInputConnection?.commitText(" ", 1)
    }

    override fun sendEnter(): Boolean {
        val ic = currentInputConnection
        if (ic != null && performEditorEnter(ic, editorInfo)) return true
        sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        return false
    }

    override fun hideKeyboard() {
        requestHideSelf(0)
    }

    override fun openApp() {
        try {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        } catch (_: Throwable) { }
    }

    /** Compose host that publishes lifecycle/saved-state owners on the IME window root before composition. */
    private inner class ImeComposeView(context: Context) : AbstractComposeView(context) {
        override val shouldCreateCompositionOnAttachedToWindow: Boolean get() = true

        override fun onAttachedToWindow() {
            setBackgroundColor((if (isDark(this@VoiceImeService)) DarkKeyboardPalette else LightKeyboardPalette).background.toArgb())
            val root = rootView
            root.setViewTreeLifecycleOwner(this@VoiceImeService)
            root.setViewTreeSavedStateRegistryOwner(this@VoiceImeService)
            root.setViewTreeViewModelStoreOwner(this@VoiceImeService)
            setViewTreeLifecycleOwner(this@VoiceImeService)
            setViewTreeSavedStateRegistryOwner(this@VoiceImeService)
            setViewTreeViewModelStoreOwner(this@VoiceImeService)
            super.onAttachedToWindow()
        }

        @Composable
        override fun Content() {
            val state by controller.state.collectAsState()
            TinyAsrTheme(darkTheme = isDark(this@VoiceImeService)) {
                VoiceImePanel(
                    state = state,
                    languages = controller.catalog.languages,
                    strings = strings,
                    translateLanguages = controller.translateCatalog?.languages ?: emptyList(),
                    translateCatalog = controller.translateCatalog,
                    actions = ImePanelActions(
                        onKey = controller::type,
                        onBackspace = controller::backspace,
                        onSpace = controller::space,
                        onEnter = controller::enter,
                        onMic = controller::onMicClick,
                        onCopy = controller::copy,
                        onClear = controller::clear,
                        onHide = controller::hide,
                        onOpenApp = controller::openApp,
                        onSelectLanguage = controller::selectLanguage,
                        onTranslateToggle = controller::toggleTranslate,
                        onSelectTranslateTarget = controller::setTranslateTarget,
                        onToggleNumberRow = controller::setNumberRow,
                        onSelectTypingLayout = controller::setTypingLayout,
                        onSuggestion = controller::applySuggestion,
                        onPaste = controller::paste,
                        onDeleteWord = controller::deleteWord,
                        onMoveCursor = controller::moveCursor,
                        onCycleLanguage = controller::cycleLanguage,
                        onSwitchKeyboard = {
                            try { switchToNextInputMethod(false) } catch (_: Throwable) { }
                        },
                    ),
                )
            }
        }
    }

    companion object {
        /** Deletes the current selection if any, otherwise one Unicode code point before the cursor. */
        internal fun performBackspace(ic: InputConnection): Boolean {
            val selected = try { ic.getSelectedText(0) } catch (_: Throwable) { null }
            if (!selected.isNullOrEmpty()) {
                ic.commitText("", 1)
                return true
            }
            return ic.deleteSurroundingTextInCodePoints(1, 0)
        }

        /** Removes [expected] immediately before a collapsed cursor iff it still matches exactly. */
        internal fun deleteInsertedTextAtCursor(ic: InputConnection, expected: String): Boolean {
            if (expected.isEmpty()) return false
            return try {
                val extracted = ic.getExtractedText(ExtractedTextRequest(), 0) ?: return false
                val text = extracted.text ?: return false
                if (extracted.selectionStart != extracted.selectionEnd) return false
                val end = extracted.selectionEnd
                val start = end - expected.length
                if (start < 0 || end > text.length || text.subSequence(start, end).toString() != expected) return false
                ic.deleteSurroundingTextInCodePoints(expected.codePointCount(0, expected.length), 0)
            } catch (_: Throwable) { false }
        }

        /** Performs the field's advertised editor action when present; false means fall back to Enter key. */
        internal fun performEditorEnter(ic: InputConnection, info: EditorInfo?): Boolean {
            val imeOptions = info?.imeOptions ?: 0
            val action = imeOptions and EditorInfo.IME_MASK_ACTION
            val noEnterAction = (imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
            if (noEnterAction || action == EditorInfo.IME_ACTION_NONE || action == EditorInfo.IME_ACTION_UNSPECIFIED) return false
            return ic.performEditorAction(action)
        }

        internal fun editorActionOf(info: EditorInfo?): ImeEditorAction {
            val options = info?.imeOptions ?: 0
            if ((options and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) return ImeEditorAction.Default
            return when (options and EditorInfo.IME_MASK_ACTION) {
                EditorInfo.IME_ACTION_GO -> ImeEditorAction.Go
                EditorInfo.IME_ACTION_SEARCH -> ImeEditorAction.Search
                EditorInfo.IME_ACTION_SEND -> ImeEditorAction.Send
                EditorInfo.IME_ACTION_NEXT -> ImeEditorAction.Next
                EditorInfo.IME_ACTION_DONE -> ImeEditorAction.Done
                EditorInfo.IME_ACTION_PREVIOUS -> ImeEditorAction.Previous
                EditorInfo.IME_ACTION_NONE -> ImeEditorAction.None
                else -> ImeEditorAction.Default
            }
        }

        internal fun inputKindOf(info: EditorInfo?): ImeInputKind {
            val type = info?.inputType ?: return ImeInputKind.Text
            return when (type and InputType.TYPE_MASK_CLASS) {
                InputType.TYPE_CLASS_NUMBER -> if ((type and InputType.TYPE_MASK_VARIATION) == InputType.TYPE_NUMBER_VARIATION_PASSWORD) ImeInputKind.Password else ImeInputKind.Number
                InputType.TYPE_CLASS_PHONE -> ImeInputKind.Phone
                InputType.TYPE_CLASS_TEXT -> when (type and InputType.TYPE_MASK_VARIATION) {
                    InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT -> ImeInputKind.Email
                    InputType.TYPE_TEXT_VARIATION_URI -> ImeInputKind.Uri
                    InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD -> ImeInputKind.Password
                    else -> ImeInputKind.Text
                }
                else -> ImeInputKind.Text
            }
        }

        /** Keyboard follows the system light/dark theme (independent from the app's manual theme override). */
        fun isDark(context: Context): Boolean =
            (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }
}
