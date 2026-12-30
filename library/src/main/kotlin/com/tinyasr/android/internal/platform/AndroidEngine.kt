package com.tinyasr.android.internal.platform

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.tinyasr.android.ModelManager
import com.tinyasr.android.TinyAsr
import com.tinyasr.android.TinyAsrCatalog
import com.tinyasr.android.TinyAsrConfig
import com.tinyasr.android.TinyAsrException
import com.tinyasr.android.internal.CatalogParser
import com.tinyasr.android.internal.EngineCoordinator
import com.tinyasr.android.internal.EngineDeps
import com.tinyasr.android.internal.JniNativeBridge
import com.tinyasr.android.internal.NativeLibraries
import com.tinyasr.android.internal.audio.AndroidAudioDecoder
import com.tinyasr.android.internal.audio.MicCapture
import com.tinyasr.android.internal.model.DefaultModelManager
import com.tinyasr.android.internal.model.Downloader
import com.tinyasr.android.validateConfig
import kotlinx.coroutines.Dispatchers
import java.io.File

internal object AndroidEngine {
    val SUPPORTED_ABIS = setOf("arm64-v8a", "armeabi-v7a", "x86_64")

    fun create(context: Context, config: TinyAsrConfig): TinyAsr {
        validateConfig(config)
        val catalog = CatalogParser.loadEmbedded()
        config.modelFiles.keys.firstOrNull { catalog.asset(it) == null }?.let {
            throw TinyAsrException.InvalidInput("Unknown model asset id: $it")
        }
        val abis = Build.SUPPORTED_ABIS?.toList() ?: emptyList()
        if (abis.none { it in SUPPORTED_ABIS }) throw TinyAsrException.UnsupportedAbi(abis)
        try {
            NativeLibraries.ensureLoaded()
        } catch (t: Throwable) {
            throw TinyAsrException.NativeLoad("Failed to load libtinyasr.so for $abis: ${t.message}", t)
        }
        val manager = modelManager(context, config, catalog)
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
        return EngineCoordinator(config, catalog, manager, deps)
    }

    fun modelManager(context: Context, config: TinyAsrConfig, catalog: TinyAsrCatalog = CatalogParser.loadEmbedded()): ModelManager {
        val dir = config.modelDirectory ?: File(context.filesDir, "models")
        return DefaultModelManager(
            catalog = catalog,
            modelDirectory = dir,
            baseUrl = config.downloadBaseUrl ?: catalog.upstream.downloadBase,
            networkAllowed = config.networkAllowed,
            downloader = Downloader(),
            assetOpener = { path -> context.assets.open(path) },
            spaceProvider = { file -> file.usableSpace },
            ioDispatcher = Dispatchers.IO,
        )
    }
}
