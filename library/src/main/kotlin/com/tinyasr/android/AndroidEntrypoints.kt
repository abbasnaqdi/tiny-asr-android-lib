package com.tinyasr.android

import android.content.Context
import com.tinyasr.android.internal.platform.AndroidEngine

/** Creates a TinyASR engine bound to the application context (uses `applicationContext` internally). */
fun TinyAsr.Companion.create(context: Context, config: TinyAsrConfig = TinyAsrConfig()): TinyAsr =
    AndroidEngine.create(context.applicationContext ?: context, config)

/** Shorthand for an explicit language with all-default options. */
fun TinyAsr.Companion.create(context: Context, language: Language): TinyAsr =
    create(context, TinyAsrConfig(language = language))

/** Standalone model catalog / manager (no native library needed; e.g. for a model settings screen). */
fun TinyAsr.Companion.createModelManager(context: Context, config: TinyAsrConfig = TinyAsrConfig()): ModelManager =
    AndroidEngine.modelManager(context.applicationContext ?: context, config)
