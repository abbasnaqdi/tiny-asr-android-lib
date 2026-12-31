package com.tinyasr.android

import android.content.Context
import java.io.Closeable

/**
 * On-device text translation engine (optional companion to [TinyAsr], powered by TinyTranslate).
 * Engine-only: model packs are supplied as local files through [TranslateModelSource] or
 * [TranslateConfig.models]; the library performs no network or storage management.
 */
interface TinyTranslate : Closeable {
    /** Immutable translation language/model metadata catalog shipped with the library (no I/O). */
    val catalog: TinyTranslateCatalog
    val config: TranslateConfig
    val isPrepared: Boolean
    /** Languages of the currently loaded native translator, or null when not prepared. */
    val preparedPair: TranslatePair?
    /** Requested active languages (updated by [switchPair]). */
    val currentSource: Language
    val currentTarget: Language

    /** Loads (or reloads) local packs for the active pair. */
    suspend fun prepare()

    /** Switches the active directed pair and loads its local packs immediately. */
    suspend fun switchPair(source: Language, target: Language)

    /** Frees the loaded translator while keeping the engine open; the next call reloads it. */
    suspend fun unload()

    /** Translates UTF-8 [text]; blank input returns an empty string without loading models. */
    suspend fun translate(text: String, options: TranslateOptions = TranslateOptions()): String

    override fun close()

    companion object
}

/** Creates a [TinyTranslate] engine bound to the application context. */
fun TinyTranslate.Companion.create(context: Context, config: TranslateConfig): TinyTranslate =
    com.tinyasr.android.internal.platform.AndroidTranslateEngine.create(context.applicationContext ?: context, config)

/** Loads the static TinyTranslate language/model metadata catalog embedded in the library. */
fun loadTinyTranslateCatalog(): TinyTranslateCatalog =
    com.tinyasr.android.internal.TranslateCatalogParser.loadEmbedded()
