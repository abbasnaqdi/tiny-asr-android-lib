package com.tinyasr.android.internal

import com.tinyasr.android.Language
import com.tinyasr.android.Threading
import com.tinyasr.android.TinyAsrException
import com.tinyasr.android.TinyTranslate
import com.tinyasr.android.TranslateConfig
import com.tinyasr.android.TranslateFiles
import com.tinyasr.android.TranslateLanguageInfo
import com.tinyasr.android.TranslateOptions
import com.tinyasr.android.TranslatePair
import com.tinyasr.android.TinyTranslateCatalog
import com.tinyasr.android.validateTranslateOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/** Pure engine coordinator mirroring [EngineCoordinator]: testable with a fake [TranslateNativeBridge]. */
internal class TranslateCoordinator(
    override val config: TranslateConfig,
    override val catalog: TinyTranslateCatalog,
    private val native: TranslateNativeBridge,
    private val worker: NativeWorker = NativeWorker("tinyasr-translate"),
) : TinyTranslate {
    private val opLock = Mutex()
    @Volatile private var closed = false
    @Volatile private var handle: Long = 0L
    @Volatile private var loadedPair: TranslatePair? = null
    @Volatile private var activeSource: Language = config.sourceLanguage
    @Volatile private var activeTarget: Language = config.targetLanguage
    private var pinnedThreads = 0 // worker thread only

    override val isPrepared: Boolean get() = !closed && handle != 0L
    override val preparedPair: TranslatePair? get() = if (closed) null else loadedPair
    override val currentSource: Language get() = activeSource
    override val currentTarget: Language get() = activeTarget

    override fun toString(): String = "TinyTranslate(${activeSource.code}->${activeTarget.code})"

    private fun requireClosed() {
        if (closed) throw TinyAsrException.EngineClosed()
    }

    private fun pairFor(source: Language, target: Language): TranslatePair {
        val s = catalog.resolve(source) ?: throw TinyAsrException.UnsupportedLanguage(source.code)
        val t = catalog.resolve(target) ?: throw TinyAsrException.UnsupportedLanguage(target.code)
        if (s.code == t.code) throw TinyAsrException.InvalidInput("sourceLanguage and targetLanguage must differ")
        return TranslatePair(s, t)
    }

    private suspend fun filesFor(pair: TranslatePair): TranslateFiles {
        val direct = config.models
        val sameAsConfig = pair.source.code == catalog.resolve(config.sourceLanguage)?.code &&
            pair.target.code == catalog.resolve(config.targetLanguage)?.code
        val files = if (direct != null && sameAsConfig) direct
        else config.modelSource?.resolve(pair.source.language, pair.target.language)
            ?: throw TinyAsrException.ModelMissing("${pair.source.code}->${pair.target.code}")
        validateFiles(files, pair)
        return files
    }

    private fun validateFiles(files: TranslateFiles, pair: TranslatePair) {
        val checks = listOf(
            "core" to files.core,
            "${pair.source.code}" to files.source,
            "${pair.source.code}_in" to files.sourceInput,
            "${pair.target.code}" to files.target,
            "${pair.target.code}_out" to files.targetOutput,
        )
        for ((label, file) in checks) {
            if (!file.isFile) throw TinyAsrException.ModelMissing(label)
        }
    }

    private suspend fun threadsForLoad(): Int = when (val t = config.threads) {
        is Threading.Fixed -> t.threads.coerceIn(1, maxOf(1, Runtime.getRuntime().availableProcessors()))
        Threading.Auto -> worker.run {
            if (pinnedThreads == 0) {
                val big = try { native.pinCurrentThreadToBigCores() } catch (_: Throwable) { 0 }
                pinnedThreads = if (big > 0) big else 1
            }
            pinnedThreads
        }
    }

    private fun mapLoadFailure(e: NativeFailure): TinyAsrException {
        val d = e.detail
        return if (d.contains("file missing") || d.contains("cannot read")) TinyAsrException.ModelMissing(d)
        else if (d.contains("translate core") || d.contains("translate model") || d.contains("TTPACK") || d.contains("mismatch")) {
            TinyAsrException.ModelIncompatible(d)
        } else TinyAsrException.Inference(d)
    }

    private suspend fun loadNative(files: TranslateFiles, threads: Int): Long = try {
        worker.run {
            native.load(
                files.core.path, files.source.path, files.sourceInput.path,
                files.target.path, files.targetOutput.path, threads,
            )
        }
    } catch (e: NativeFailure) {
        throw mapLoadFailure(e)
    }

    private suspend fun freeHandle(handleToFree: Long) {
        if (handleToFree == 0L) return
        try { worker.call { native.free(handleToFree) } } catch (_: Throwable) { }
    }

    private suspend fun loadPairLocked(pair: TranslatePair) {
        val files = filesFor(pair)
        val threads = threadsForLoad()
        val old = handle
        handle = 0L
        loadedPair = null
        freeHandle(old)
        val h = try {
            loadNative(files, threads)
        } catch (e: CancellationException) {
            throw e
        }
        handle = h
        loadedPair = pair
    }

    override suspend fun prepare() {
        opLock.withLock {
            requireClosed()
            if (handle != 0L) return
            loadPairLocked(pairFor(activeSource, activeTarget))
        }
    }

    override suspend fun switchPair(source: Language, target: Language) {
        val pair = pairFor(source, target)
        opLock.withLock {
            requireClosed()
            val current = loadedPair
            if (handle != 0L && current != null && current.source.code == pair.source.code && current.target.code == pair.target.code) {
                activeSource = pair.source.language
                activeTarget = pair.target.language
                return
            }
            val files = filesFor(pair)
            val threads = threadsForLoad()
            val old = handle
            handle = 0L
            loadedPair = null
            activeSource = pair.source.language
            activeTarget = pair.target.language
            freeHandle(old)
            handle = loadNative(files, threads)
            loadedPair = pair
        }
    }

    override suspend fun unload() {
        opLock.withLock {
            requireClosed()
            val old = handle
            handle = 0L
            loadedPair = null
            freeHandle(old)
        }
    }

    override suspend fun translate(text: String, options: TranslateOptions): String {
        validateTranslateOptions(options)
        requireClosed()
        if (text.isBlank()) return ""
        return opLock.withLock {
            requireClosed()
            if (handle == 0L) loadPairLocked(pairFor(activeSource, activeTarget))
            val beam = if (options.beamWidth == 0) 4 else options.beamWidth
            try {
                worker.run {
                    native.translate(
                        handle, text, beam, options.isHtml, options.ctrlMask,
                        options.lengthPenalty, options.maxTokensPerChunk,
                    )
                }
            } catch (e: NativeFailure) {
                throw TinyAsrException.Inference(e.detail)
            }
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        val old = handle
        handle = 0L
        loadedPair = null
        if (old != 0L) {
            try { worker.call { native.free(old) } } catch (_: Throwable) { }
        }
        worker.close()
    }
}
