package com.tinyasr.sample

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import android.Manifest
import android.content.pm.PackageManager

class MainActivity : ComponentActivity() {
    private val vm: SampleViewModel by viewModels { SampleViewModelFactory(application) }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase.withAppLocale(AppPrefs.appLanguage(newBase)))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        }
        setContent {
            SampleApp(vm)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            val uri = intent.data
            if (uri != null) vm.onFilePicked(uri)
        }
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

private fun openGithub(context: Context) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/abbasnaqdi")))
    } catch (_: ActivityNotFoundException) { }
}

@Composable
private fun SampleApp(vm: SampleViewModel) {
    val state by vm.state.collectAsState()
    val context = LocalContext.current
    val darkTheme = when (state.themeMode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val filePicker = androidx.activity.compose.rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.onFilePicked(uri)
    }
    val permissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.onRecordClick() else vm.reportPermissionDenied()
    }
    val onRecordClick: () -> Unit = {
        if (state.recording) {
            vm.onRecordClick()
        } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            vm.onRecordClick()
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    val actions = SampleActions(
        onLanguageClick = vm::openLanguageSheet,
        onSettingsClick = vm::openSettingsSheet,
        onToggleTheme = vm::toggleTheme,
        onOpenFile = { filePicker.launch(arrayOf("audio/*")) },
        onRecordClick = onRecordClick,
        onCopyTranscript = vm::copyTranscript,
        onShareTranscript = { shareTranscript(context, state.transcript.display) },
        onClearTranscript = vm::clearTranscript,
        onDismissError = vm::dismissError,
        onRetryPrepare = vm::retryPrepare,
        onSelectLanguage = vm::selectLanguage,
        onDismissLanguageSheet = vm::closeLanguageSheet,
        onDismissSettings = vm::closeSettingsSheet,
        onToggleParagraphing = vm::setParagraphing,
        onToggleLowCpu = vm::setLowCpu,
        onSetBeam = vm::setBeam,
        onSetThreads = vm::setThreads,
        onSetRecognitionMode = vm::setRecognitionMode,
        onSetThemeMode = vm::setThemeMode,
        onSetAppLanguage = { lang ->
            vm.setAppLanguage(lang)
            (context as? Activity)?.recreate()
        },
        onOpenGithub = { openGithub(context) },
        onClearModels = vm::clearModels,
    )
    TinyAsrTheme(darkTheme = darkTheme) {
        SampleScreen(state, actions)
    }
}
