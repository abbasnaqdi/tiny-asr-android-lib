package com.tinyasr.android.internal.platform

import android.content.Context
import android.os.Build
import com.tinyasr.android.TinyAsrException
import com.tinyasr.android.TinyTranslate
import com.tinyasr.android.TranslateConfig
import com.tinyasr.android.internal.JniTranslateBridge
import com.tinyasr.android.internal.NativeLibraries
import com.tinyasr.android.internal.TranslateCatalogParser
import com.tinyasr.android.internal.TranslateCoordinator
import com.tinyasr.android.validateTranslateConfig

internal object AndroidTranslateEngine {
    fun create(context: Context, config: TranslateConfig): TinyTranslate {
        val catalog = TranslateCatalogParser.loadEmbedded()
        validateTranslateConfig(config, catalog)
        val abis = Build.SUPPORTED_ABIS?.toList() ?: emptyList()
        if (abis.none { it in AndroidEngine.SUPPORTED_ABIS }) throw TinyAsrException.UnsupportedAbi(abis)
        try {
            NativeLibraries.ensureLoaded()
        } catch (t: Throwable) {
            throw TinyAsrException.NativeLoad("Failed to load libtinyasr.so for $abis: ${t.message}", t)
        }
        return TranslateCoordinator(config, catalog, JniTranslateBridge)
    }
}
