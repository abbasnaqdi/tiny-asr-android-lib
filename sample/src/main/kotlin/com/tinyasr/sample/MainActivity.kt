package com.tinyasr.sample

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    private val vm: SampleViewModel by viewModels { SampleViewModelFactory(application) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        }
        setContent {
            TinyAsrTheme {
                SampleApp(vm)
            }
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

@Composable
private fun SampleApp(vm: SampleViewModel) {
    val state by vm.state.collectAsState()
    val context = LocalContext.current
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
        onOpenFile = { filePicker.launch(arrayOf("audio/*")) },
        onRecordClick = onRecordClick,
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
        onClearModels = vm::clearModels,
    )
    SampleScreen(state, actions)
}
