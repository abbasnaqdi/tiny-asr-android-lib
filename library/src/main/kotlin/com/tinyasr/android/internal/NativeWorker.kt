package com.tinyasr.android.internal

import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Single thread that owns every native call of one engine. Serializes access to native handles,
 * keeps CPU affinity stable and avoids thread oversubscription.
 */
internal class NativeWorker(private val threadName: String = "tinyasr-native") : Closeable {
    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, threadName).apply { isDaemon = true } }
    private val dispatcher = executor.asCoroutineDispatcher()
    private val closed = AtomicBoolean(false)

    suspend fun <T> run(block: () -> T): T = withContext(dispatcher) { block() }

    /** Blocking call on the worker thread (for cleanup in non-suspend paths such as `finally`). */
    fun <T> call(block: () -> T): T {
        try {
            return executor.submit(block).get()
        } catch (e: ExecutionException) {
            val cause = e.cause
            if (cause is RuntimeException) throw cause
            throw RuntimeException(cause)
        }
    }

    fun submit(block: () -> Unit) {
        try { executor.execute(block) } catch (_: RejectedExecutionException) { }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        dispatcher.close()
        executor.shutdown()
        try {
            // Never interrupt a native free/cleanup running on the worker; queued cleanups must finish.
            executor.awaitTermination(30, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }
}
