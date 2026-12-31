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
import android.view.inputmethod.InputConnection
import android.inputmethodservice.InputMethodService
import com.tinyasr.android.TinyAsr
import com.tinyasr.android.create
import com.tinyasr.sample.MainActivity
import com.tinyasr.sample.data.AndroidClipboard
import com.tinyasr.sample.data.model.DefaultModelRepository
import com.tinyasr.sample.data.model.ModelRepositoryFactory
import com.tinyasr.sample.data.model.RepositoryModelSource
import com.tinyasr.sample.data.prefs.AppPrefs
import com.tinyasr.sample.domain.TinyAsrEngineAdapter
import com.tinyasr.sample.domain.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Minimal system keyboard (InputMethodService) with voice typing. Uses classic Views (no Compose)
 * and keeps one warm Fast-preset engine for performance; models are owned/downloaded by the app
 * repository shared with the main screen.
 */
class VoiceImeService : InputMethodService(), ImeInput {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var repository: DefaultModelRepository
    private lateinit var controller: VoiceImeController
    private lateinit var strings: AndroidImeStrings
    private var view: VoiceImeView? = null
    private var stateJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        repository = ModelRepositoryFactory.create(this)
        strings = AndroidImeStrings(this)
        controller = VoiceImeController(
            repository = repository,
            modelSource = RepositoryModelSource(repository),
            engineFactory = { config -> TinyAsrEngineAdapter(TinyAsr.create(this, config)) },
            clipboard = AndroidClipboard(this),
            strings = strings,
            input = this,
            scope = scope,
            hasMicPermission = { checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED },
        )
    }

    override fun onCreateInputView(): View {
        val v = VoiceImeView(this)
        view = v
        v.applyTheme(isDark(this))
        v.bind(
            onMic = { controller.onMicClick() },
            onCopy = { controller.copy() },
            onClear = { controller.clear() },
            onLanguage = { controller.cycleLanguage() },
            onBackspace = { controller.backspace() },
            onSpace = { controller.space() },
            onEnter = { controller.enter() },
            onHide = { controller.hide() },
            onOpenApp = { controller.openApp() },
        )
        stateJob?.cancel()
        stateJob = scope.launch {
            controller.state.collect { st -> view?.render(st, strings) }
        }
        return v
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        view?.applyTheme(isDark(this))
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        controller.onInputViewHidden()
    }

    override fun onDestroy() {
        stateJob?.cancel()
        view = null
        controller.dispose()
        scope.cancel()
        super.onDestroy()
    }

    override fun setComposing(text: String) {
        currentInputConnection?.setComposingText(text, 1)
    }

    override fun finishComposing() {
        currentInputConnection?.finishComposingText()
    }

    override fun deleteBackward() {
        val ic: InputConnection = currentInputConnection ?: return
        if (!ic.deleteSurroundingText(1, 0)) sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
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

    companion object {
        fun isDark(context: Context): Boolean = when (AppPrefs(context).themeMode()) {
            ThemeMode.System -> (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            ThemeMode.Light -> false
            ThemeMode.Dark -> true
        }
    }
}
