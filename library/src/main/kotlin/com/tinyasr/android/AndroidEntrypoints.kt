package com.tinyasr.android

import android.content.Context
import com.tinyasr.android.internal.CatalogParser
import com.tinyasr.android.internal.platform.AndroidEngine

/** Creates a TinyASR engine bound to the application context (uses `applicationContext` internally). */
fun TinyAsr.Companion.create(context: Context, config: TinyAsrConfig): TinyAsr =
    AndroidEngine.create(context.applicationContext ?: context, config)

/** Shorthand for an explicit language with an app-provided [ModelSource]. */
fun TinyAsr.Companion.create(context: Context, language: Language, modelSource: ModelSource): TinyAsr =
    create(context, TinyAsrConfig(language = language, modelSource = modelSource))

/** Loads the static language/model metadata catalog embedded in the library (no network or storage). */
fun loadTinyAsrCatalog(): TinyAsrCatalog = CatalogParser.loadEmbedded()
