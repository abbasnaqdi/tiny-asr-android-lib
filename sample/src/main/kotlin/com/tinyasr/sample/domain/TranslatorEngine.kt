package com.tinyasr.sample.domain

import com.tinyasr.android.Language
import com.tinyasr.android.TinyTranslate
import com.tinyasr.android.TinyTranslateCatalog
import com.tinyasr.android.TranslateOptions
import com.tinyasr.android.TranslatePair
import java.io.Closeable

/** Thin app-side boundary over [TinyTranslate] so controllers are pure and testable with fakes. */
interface TranslatorEngine : Closeable {
    val catalog: TinyTranslateCatalog
    val isPrepared: Boolean
    val preparedPair: TranslatePair?
    suspend fun prepare()
    suspend fun switchPair(source: Language, target: Language)
    suspend fun translate(text: String, options: TranslateOptions = TranslateOptions()): String
    suspend fun unload()
}

class TinyTranslateEngineAdapter(private val engine: TinyTranslate) : TranslatorEngine {
    override val catalog: TinyTranslateCatalog get() = engine.catalog
    override val isPrepared: Boolean get() = engine.isPrepared
    override val preparedPair: TranslatePair? get() = engine.preparedPair
    override suspend fun prepare() = engine.prepare()
    override suspend fun switchPair(source: Language, target: Language) = engine.switchPair(source, target)
    override suspend fun translate(text: String, options: TranslateOptions): String = engine.translate(text, options)
    override suspend fun unload() = engine.unload()
    override fun close() = engine.close()
}
