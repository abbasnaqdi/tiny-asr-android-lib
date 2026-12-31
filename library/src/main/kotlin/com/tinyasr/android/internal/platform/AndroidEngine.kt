package com.tinyasr.android.internal.platform

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import com.tinyasr.android.PowerMode
import com.tinyasr.android.TinyAsr
import com.tinyasr.android.TinyAsrConfig
import com.tinyasr.android.TinyAsrException
import com.tinyasr.android.internal.CatalogParser
import com.tinyasr.android.internal.EngineCoordinator
import com.tinyasr.android.internal.EngineDeps
import com.tinyasr.android.internal.JniNativeBridge
import com.tinyasr.android.internal.NativeLibraries
import com.tinyasr.android.internal.audio.AndroidAudioDecoder
import com.tinyasr.android.internal.audio.MicCapture
import com.tinyasr.android.validateConfig
import kotlinx.coroutines.Dispatchers

internal object AndroidEngine {
    val SUPPORTED_ABIS = setOf("arm64-v8a", "armeabi-v7a", "x86_64")

    fun create(context: Context, config: TinyAsrConfig): TinyAsr {
        validateConfig(config)
        val catalog = CatalogParser.loadEmbedded()
        val abis = Build.SUPPORTED_ABIS?.toList() ?: emptyList()
        if (abis.none { it in SUPPORTED_ABIS }) throw TinyAsrException.UnsupportedAbi(abis)
        try {
            NativeLibraries.ensureLoaded()
        } catch (t: Throwable) {
            throw TinyAsrException.NativeLoad("Failed to load libtinyasr.so for $abis: ${t.message}", t)
        }
        val deps = EngineDeps(
            decoder = AndroidAudioDecoder(context),
            captureFactory = { audioConfig -> MicCapture(context, audioConfig) },
            hasRecordPermission = {
                context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            },
            supportedAbis = abis,
            native = JniNativeBridge,
            ioDispatcher = Dispatchers.IO,
        )
        val effective = if (config.powerMode == PowerMode.Automatic) {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (pm?.isPowerSaveMode == true) config.copy(powerMode = PowerMode.LowPower) else config
        } else config
        return EngineCoordinator(effective, catalog, deps)
    }
}
