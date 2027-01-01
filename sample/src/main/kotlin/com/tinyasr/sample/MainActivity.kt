package com.tinyasr.sample

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.content.ContextCompat
import com.tinyasr.sample.data.prefs.AppPrefs
import com.tinyasr.sample.data.prefs.withAppLocale
import com.tinyasr.sample.domain.AppLanguage
import com.tinyasr.sample.domain.ThemeMode
import com.tinyasr.sample.ui.MainScreen
import com.tinyasr.sample.ui.MainViewModel
import com.tinyasr.sample.ui.MainViewModelFactory
import com.tinyasr.sample.ui.TinyAsrTheme
import com.tinyasr.sample.ui.buildActions

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels { MainViewModelFactory(application) }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase.withAppLocale(AppPrefs(newBase).appLanguage()))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
            if (intent?.getBooleanExtra(EXTRA_OPEN_SETTINGS, false) == true) vm.openSettingsSheet()
        }
        setContent { MainApp(vm) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_SETTINGS, false)) vm.openSettingsSheet()
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            val uri = intent.data
            // Exported launcher/VIEW activity: only accept content:// URIs from other apps, never
            // arbitrary process-readable file:// paths.
            if (uri != null && uri.scheme == "content") vm.onFilePicked(uri)
        }
    }

    companion object {
        const val EXTRA_OPEN_SETTINGS = "open_settings"
    }
}

private fun shareTranscript(context: Context, text: String) {
    if (text.isBlank()) return
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    try {
        context.startActivity(Intent.createChooser(send, context.getString(R.string.share_chooser)))
    } catch (_: ActivityNotFoundException) { }
}

private fun enableKeyboardSettings(context: Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
    } catch (_: ActivityNotFoundException) { }
}

private fun pickKeyboard(context: Context) {
    try {
        val imm = context.getSystemService(InputMethodManager::class.java)
        imm?.showInputMethodPicker()
    } catch (_: Throwable) { }
}

@Composable
private fun MainApp(vm: MainViewModel) {
    val state by vm.state.collectAsState()
    val context = LocalContext.current
    val darkTheme = when (state.themeMode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = !darkTheme
        controller.isAppearanceLightNavigationBars = !darkTheme
    }
    val filePicker = androidx.activity.compose.rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.onFilePicked(uri)
    }
    val permissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.onRecordClick() else vm.reportPermissionDenied()
    }
    val notificationPermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val onRecordClick: () -> Unit = {
        if (state.recording) {
            vm.onRecordClick()
        } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            vm.onRecordClick()
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    val actions = buildActions(
        vm = vm,
        context = context,
        onToggleTheme = vm::toggleTheme,
        onOpenFile = { filePicker.launch(arrayOf("audio/*")) },
        onRecord = onRecordClick,
        onShare = { shareTranscript(context, state.transcript.display) },
        onAppLanguage = { lang: AppLanguage -> vm.setAppLanguage(lang) },
        onEnableKeyboard = { enableKeyboardSettings(context) },
        onPickKeyboard = { pickKeyboard(context) },
        onToggleAutoModelUpdates = { enabled ->
            vm.setAutoModelUpdates(enabled)
            if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                try { notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) } catch (_: Throwable) { }
            }
        },
    )
    TinyAsrTheme(darkTheme = darkTheme) {
        MainScreen(state, actions)
    }
}
