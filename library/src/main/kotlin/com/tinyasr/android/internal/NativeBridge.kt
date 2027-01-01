package com.tinyasr.android.internal

import com.tinyasr.android.ContextHints

/** Internal error carrying the native engine's own error message. */
internal class NativeFailure(val detail: String) : Exception(detail)

/** Loads the JNI shared library once; failures are cached and surfaced as typed exceptions by the engine. */
internal object NativeLibraries {
    @Volatile private var loaded = false
    @Volatile private var failure: Throwable? = null

    @Synchronized
    fun ensureLoaded() {
        if (loaded) return
        failure?.let { throw it }
        try {
            System.loadLibrary("tinyasr")
            loaded = true
        } catch (t: Throwable) {
            failure = t
            throw t
        }
    }
}

/** Testable boundary over the JNI natives (`JniNativeBridge`). All methods are blocking. */
internal interface NativeBridge {
    fun version(): Int
    fun pinCurrentThreadToBigCores(): Int
    fun loadModels(asrPath: String, vadPath: String, paraPath: String?, threads: Int): Long
    fun modelsLanguages(handle: Long): List<String>
    fun modelsChunkMs(handle: Long): Int
    fun freeModels(handle: Long)

    fun sessionNew(models: Long, lang: String, beam: Int, lowCpu: Boolean, hints: ContextHints): Long
    fun sessionPush(handle: Long, pcm: FloatArray, offset: Int, count: Int): String
    fun sessionFinish(handle: Long): String
    fun sessionLang(handle: Long): String
    fun sessionFree(handle: Long)

    fun fileNew(models: Long, lang: String, beam: Int, hints: ContextHints): Long
    fun filePush(handle: Long, pcm: FloatArray, offset: Int, count: Int)
    fun fileFinish(handle: Long)
    fun fileNext(handle: Long): String?
    fun filePosition(handle: Long): Float
    fun fileDuration(handle: Long): Float
    fun fileLang(handle: Long): String
    fun fileFree(handle: Long)

    fun lidLoad(path: String, vadPath: String, threads: Int): Long
    fun lidLanguages(handle: Long): List<String>
    fun lidDetect(handle: Long, pcm: FloatArray, offset: Int, count: Int): String?
    fun lidSpeechSeconds(handle: Long, pcm: FloatArray, offset: Int, count: Int): Double
    fun lidPredict(handle: Long, pcm: FloatArray, offset: Int, count: Int): FloatArray
    fun lidFree(handle: Long)

    fun resamplerNew(sourceRate: Int): Long
    fun resamplerProcess(handle: Long, pcm: FloatArray, offset: Int, count: Int, eof: Boolean): FloatArray
    fun resamplerFree(handle: Long)
}

/** JNI implementation; symbol names match `native/src/jni_api.rs`. */
internal object JniNativeBridge : NativeBridge {
    external fun nativeVersion(): Int
    external fun nativeLastError(): String
    external fun nativePinCurrentThreadToBigCores(): Int
    external fun nativeLoadModels(asrPath: String, vadPath: String, paraPath: String?, threads: Int): Long
    external fun nativeModelsLanguages(handle: Long): Array<String>?
    external fun nativeModelsChunkMs(handle: Long): Int
    external fun nativeFreeModels(handle: Long)
    external fun nativeSessionNew(models: Long, lang: String, beam: Int, lowCpu: Boolean, title: String?, description: String?, caption: String?, phrases: Array<String>, boost: Float): Long
    external fun nativeSessionPush(handle: Long, pcm: FloatArray, offset: Int, count: Int): String
    external fun nativeSessionFinish(handle: Long): String
    external fun nativeSessionLang(handle: Long): String
    external fun nativeSessionFree(handle: Long)
    external fun nativeFileNew(models: Long, lang: String, beam: Int, title: String?, description: String?, caption: String?, phrases: Array<String>, boost: Float): Long
    external fun nativeFilePush(handle: Long, pcm: FloatArray, offset: Int, count: Int)
    external fun nativeFileFinish(handle: Long)
    external fun nativeFileNext(handle: Long): String?
    external fun nativeFilePosition(handle: Long): Float
    external fun nativeFileDuration(handle: Long): Float
    external fun nativeFileLang(handle: Long): String
    external fun nativeFileFree(handle: Long)
    external fun nativeLidLoad(path: String, vadPath: String, threads: Int): Long
    external fun nativeLidLanguages(handle: Long): Array<String>?
    external fun nativeLidDetect(handle: Long, pcm: FloatArray, offset: Int, count: Int): String?
    external fun nativeLidSpeechSeconds(handle: Long, pcm: FloatArray, offset: Int, count: Int): Double
    external fun nativeLidPredict(handle: Long, pcm: FloatArray, offset: Int, count: Int): FloatArray?
    external fun nativeLidFree(handle: Long)
    external fun nativeResamplerNew(sourceRate: Int): Long
    external fun nativeResamplerProcess(handle: Long, pcm: FloatArray, offset: Int, count: Int, eof: Boolean): FloatArray?
    external fun nativeResamplerFree(handle: Long)

    private fun error(fallback: String): NativeFailure {
        val msg = nativeLastError()
        return NativeFailure(msg.ifEmpty { fallback })
    }

    private fun checkHandle(handle: Long, what: String): Long {
        if (handle == 0L) throw error("$what failed")
        return handle
    }

    private fun checkEvents(s: String): String {
        if (s.startsWith("!ERR!")) throw NativeFailure(s.removePrefix("!ERR!"))
        return s
    }

    private fun checkNullable(s: String?): String? {
        if (s != null && s.startsWith("!ERR!")) throw NativeFailure(s.removePrefix("!ERR!"))
        return s
    }

    override fun version(): Int = nativeVersion()

    override fun pinCurrentThreadToBigCores(): Int = nativePinCurrentThreadToBigCores()

    override fun loadModels(asrPath: String, vadPath: String, paraPath: String?, threads: Int): Long =
        checkHandle(nativeLoadModels(asrPath, vadPath, paraPath, threads), "loadModels")

    override fun modelsLanguages(handle: Long): List<String> =
        nativeModelsLanguages(handle)?.toList() ?: throw error("modelsLanguages failed")

    override fun modelsChunkMs(handle: Long): Int = nativeModelsChunkMs(handle)

    override fun freeModels(handle: Long) = nativeFreeModels(handle)

    override fun sessionNew(models: Long, lang: String, beam: Int, lowCpu: Boolean, hints: ContextHints): Long =
        checkHandle(nativeSessionNew(models, lang, beam, lowCpu, hints.title, hints.description, hints.caption, hints.phrases.toTypedArray(), hints.boost), "sessionNew")

    override fun sessionPush(handle: Long, pcm: FloatArray, offset: Int, count: Int): String =
        checkEvents(nativeSessionPush(handle, pcm, offset, count))

    override fun sessionFinish(handle: Long): String = checkEvents(nativeSessionFinish(handle))

    override fun sessionLang(handle: Long): String = checkEvents(nativeSessionLang(handle))

    override fun sessionFree(handle: Long) = nativeSessionFree(handle)

    override fun fileNew(models: Long, lang: String, beam: Int, hints: ContextHints): Long =
        checkHandle(nativeFileNew(models, lang, beam, hints.title, hints.description, hints.caption, hints.phrases.toTypedArray(), hints.boost), "fileNew")

    override fun filePush(handle: Long, pcm: FloatArray, offset: Int, count: Int) {
        // Void JNI exports report failures via thread-local LAST_ERROR; ensure it is fresh and checked.
        nativeLastError()
        nativeFilePush(handle, pcm, offset, count)
        val err = nativeLastError()
        if (err.isNotEmpty()) throw NativeFailure(err)
    }

    override fun fileFinish(handle: Long) {
        nativeLastError()
        nativeFileFinish(handle)
        val err = nativeLastError()
        if (err.isNotEmpty()) throw NativeFailure(err)
    }

    override fun fileNext(handle: Long): String? = checkNullable(nativeFileNext(handle))

    override fun filePosition(handle: Long): Float {
        val v = nativeFilePosition(handle)
        if (v < 0f) throw error("filePosition failed")
        return v
    }

    override fun fileDuration(handle: Long): Float {
        val v = nativeFileDuration(handle)
        if (v < 0f) throw error("fileDuration failed")
        return v
    }

    override fun fileLang(handle: Long): String = checkEvents(nativeFileLang(handle))

    override fun fileFree(handle: Long) = nativeFileFree(handle)

    override fun lidLoad(path: String, vadPath: String, threads: Int): Long =
        checkHandle(nativeLidLoad(path, vadPath, threads), "lidLoad")

    override fun lidLanguages(handle: Long): List<String> =
        nativeLidLanguages(handle)?.toList() ?: throw error("lidLanguages failed")

    override fun lidDetect(handle: Long, pcm: FloatArray, offset: Int, count: Int): String? =
        checkNullable(nativeLidDetect(handle, pcm, offset, count))

    override fun lidSpeechSeconds(handle: Long, pcm: FloatArray, offset: Int, count: Int): Double {
        val v = nativeLidSpeechSeconds(handle, pcm, offset, count)
        if (v < 0.0) throw error("lidSpeechSeconds failed")
        return v
    }

    override fun lidPredict(handle: Long, pcm: FloatArray, offset: Int, count: Int): FloatArray =
        nativeLidPredict(handle, pcm, offset, count) ?: throw error("lidPredict failed")

    override fun lidFree(handle: Long) = nativeLidFree(handle)

    override fun resamplerNew(sourceRate: Int): Long = checkHandle(nativeResamplerNew(sourceRate), "resamplerNew")

    override fun resamplerProcess(handle: Long, pcm: FloatArray, offset: Int, count: Int, eof: Boolean): FloatArray =
        nativeResamplerProcess(handle, pcm, offset, count, eof) ?: throw error("resamplerProcess failed")

    override fun resamplerFree(handle: Long) = nativeResamplerFree(handle)
}
