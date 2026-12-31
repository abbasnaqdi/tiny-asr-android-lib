package com.tinyasr.android.internal

/** Testable boundary over the TinyTranslate JNI natives (`JniTranslateBridge`). All methods block. */
internal interface TranslateNativeBridge {
    fun version(): Int
    fun pinCurrentThreadToBigCores(): Int
    fun load(corePath: String, sourcePath: String, sourceInputPath: String, targetPath: String, targetOutputPath: String, threads: Int): Long
    fun translate(handle: Long, text: String, beam: Int, isHtml: Boolean, ctrlMask: Int, lengthPenalty: Float, maxTokens: Int): String
    fun free(handle: Long)
}

/** JNI implementation; symbol names match `native/src/translate_jni.rs`. */
internal object JniTranslateBridge : TranslateNativeBridge {
    external fun nativeVersion(): Int
    external fun nativeLastError(): String
    external fun nativePinCurrentThreadToBigCores(): Int
    external fun nativeLoad(corePath: String, sourcePath: String, sourceInputPath: String, targetPath: String, targetOutputPath: String, threads: Int): Long
    external fun nativeTranslate(handle: Long, text: String, beam: Int, isHtml: Boolean, ctrlMask: Int, lengthPenalty: Float, maxTokens: Int): String?
    external fun nativeFree(handle: Long)

    private fun error(fallback: String): NativeFailure {
        val msg = nativeLastError()
        return NativeFailure(msg.ifEmpty { fallback })
    }

    override fun version(): Int = nativeVersion()

    override fun pinCurrentThreadToBigCores(): Int = nativePinCurrentThreadToBigCores()

    override fun load(corePath: String, sourcePath: String, sourceInputPath: String, targetPath: String, targetOutputPath: String, threads: Int): Long {
        val h = nativeLoad(corePath, sourcePath, sourceInputPath, targetPath, targetOutputPath, threads)
        if (h == 0L) throw error("translate load failed")
        return h
    }

    override fun translate(handle: Long, text: String, beam: Int, isHtml: Boolean, ctrlMask: Int, lengthPenalty: Float, maxTokens: Int): String =
        nativeTranslate(handle, text, beam, isHtml, ctrlMask, lengthPenalty, maxTokens) ?: throw error("translate failed")

    override fun free(handle: Long) = nativeFree(handle)
}
