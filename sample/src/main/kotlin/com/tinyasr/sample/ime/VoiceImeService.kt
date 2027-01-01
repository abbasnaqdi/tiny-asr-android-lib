package com.tinyasr.sample.ime

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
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
import com.tinyasr.sample.ui.TinyAsrTheme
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
        )
    }

    override fun onCreateInputView(): View = ImeComposeView(this)

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        strings.refresh()
        controller.refreshPreferences()
        if (lifecycleRegistry.currentState != Lifecycle.State.RESUMED) lifecycleRegistry.currentState = Lifecycle.State.RESUMED
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        controller.onInputViewHidden()
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
    }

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
        if (!ic.deleteSurroundingTextInCodePoints(1, 0)) sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
    }

    override fun deleteInsertedText(expected: String): Boolean {
        if (expected.isEmpty()) return false
        val ic = currentInputConnection ?: return false
        return try {
            val extracted = ic.getExtractedText(ExtractedTextRequest(), 0) ?: return false
            val text = extracted.text ?: return false
            val end = extracted.selectionEnd
            val start = end - expected.length
            if (start < 0 || end > text.length || text.subSequence(start, end).toString() != expected) return false
            ic.deleteSurroundingTextInCodePoints(expected.codePointCount(0, expected.length), 0)
        } catch (_: Throwable) { false }
    }

    override fun sendSpace() {
        currentInputConnection?.commitText(" ", 1)
    }

    override fun sendEnter() {
        sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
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
                    ),
                )
            }
        }
    }

    companion object {
        fun isDark(context: Context): Boolean = when (AppPrefs(context).themeMode()) {
            ThemeMode.System -> (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            ThemeMode.Light -> false
            ThemeMode.Dark -> true
        }
    }
}
