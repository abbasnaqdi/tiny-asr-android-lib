package com.tinyasr.android

import android.content.Context
import com.tinyasr.android.internal.platform.AndroidEngine

/** Creates a TinyASR engine bound to the application context (uses `applicationContext` internally). */
fun TinyAsr.Companion.create(context: Context, config: TinyAsrConfig = TinyAsrConfig()): TinyAsr =
    AndroidEngine.create(context.applicationContext ?: context, config)

/** Flat builder: `TinyAsr.create(context) { language = Language.PERSIAN; offline = true; model("fa", file) }`. */
fun TinyAsr.Companion.create(context: Context, configure: TinyAsrConfigBuilder.() -> Unit): TinyAsr {
    val builder = TinyAsrConfigBuilder()
    builder.configure()
    return create(context, builder.build())
}

/** Shorthand: `TinyAsr.create(context, Language.PERSIAN) { … }`. */
fun TinyAsr.Companion.create(context: Context, language: Language, configure: TinyAsrConfigBuilder.() -> Unit = {}): TinyAsr {
    val builder = TinyAsrConfigBuilder()
    builder.language = language
    builder.configure()
    return create(context, builder.build())
}

/** Standalone model catalog / manager (no native library needed; e.g. for a model settings screen). */
fun TinyAsr.Companion.createModelManager(context: Context, config: TinyAsrConfig = TinyAsrConfig()): ModelManager =
    AndroidEngine.modelManager(context.applicationContext ?: context, config)
