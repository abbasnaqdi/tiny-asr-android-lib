package com.tinyasr.android.internal

import android.net.Uri
import com.tinyasr.android.AsrEvent
import com.tinyasr.android.AudioConfig
import com.tinyasr.android.Language
import com.tinyasr.android.LanguageInfo
import com.tinyasr.android.ListeningOptions
import com.tinyasr.android.ListeningSession
import com.tinyasr.android.ModelFiles
import com.tinyasr.android.PowerMode
import com.tinyasr.android.PrepareProgress
import com.tinyasr.android.RecognitionMode
import com.tinyasr.android.ResolvedLanguage
import com.tinyasr.android.Threading
import com.tinyasr.android.TinyAsr
import com.tinyasr.android.TinyAsrCatalog
import com.tinyasr.android.TinyAsrConfig
import com.tinyasr.android.TinyAsrException
import com.tinyasr.android.TranscribeOptions
import com.tinyasr.android.TranscriptionProgress
import com.tinyasr.android.TranscriptionResult
import com.tinyasr.android.validateListeningOptions
import com.tinyasr.android.validateTranscribeOptions
import com.tinyasr.android.internal.audio.AudioCapture
import com.tinyasr.android.internal.audio.AudioDecoder
import com.tinyasr.android.internal.audio.DecodedAudio
import com.tinyasr.android.internal.pipeline.FilePipeline
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

internal class EngineDeps(
    val decoder: AudioDecoder,
    val captureFactory: ((AudioConfig) -> AudioCapture)?,
    val hasRecordPermission: () -> Boolean,
    val supportedAbis: List<String>,
    val native: NativeBridge = JniNativeBridge,
    val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
)

internal class LoadedPack(
    val resolved: ResolvedLanguage,
    val handle: Long,
    val paragraphing: Boolean,
    val paths: List<String?> = emptyList(),
)

internal class EngineCoordinator(
    override val config: TinyAsrConfig,
    override val catalog: TinyAsrCatalog,
    internal val deps: EngineDeps,
    internal val worker: NativeWorker = NativeWorker(),
) : TinyAsr {
    private val opLock = Mutex()
    private val loadLock = Mutex()
    private val stateMonitor = Any()
    private val activeJobs: MutableSet<Job> = ConcurrentHashMap.newKeySet()
    private val resolvedFiles: MutableMap<String, ModelFiles> = ConcurrentHashMap()
    @Volatile private var closed = false
    @Volatile private var activeLanguage: Language = config.language
    @Volatile private var preparedFlag = false
    @Volatile private var preparedLanguageInfo: LanguageInfo? = null
    @Volatile internal var loadedPack: LoadedPack? = null
    @Volatile private var lidHandle: Long = 0L
    @Volatile private var live: LiveSessionImpl? = null
    private var fileOps: Int = 0 // guarded by stateMonitor
    private var pinnedThreads: Int = 0 // worker thread only

    override val isPrepared: Boolean get() = preparedFlag && !closed
    override val preparedLanguage: LanguageInfo? get() = if (closed) null else preparedLanguageInfo
    override val currentLanguage: Language get() = activeLanguage

    override fun toString(): String = "TinyAsr(language=${config.language.code})"

    private fun registerJob(job: Job?) { if (job != null) activeJobs.add(job) }
    private fun unregisterJob(job: Job?) { if (job != null) activeJobs.remove(job) }

    // ------------------------------------------------------------------ model lifecycle

    private fun mapLoadFailure(e: NativeFailure): TinyAsrException {
        val d = e.detail
        return if (d.contains("not a tinyasr model") || d.contains("model file:") || d.contains("silero_vad") ||
            d.contains("vad file") || d.contains("para") || d.contains("tinylid") || d.contains("cannot read")
        ) TinyAsrException.ModelIncompatible(d) else TinyAsrException.Inference(d)
    }

    private fun mapInferenceFailure(e: NativeFailure, languageCode: String): TinyAsrException {
        val d = e.detail
        return if (d.contains("language given") || d.contains("several languages") || d.contains("does not have the language")) {
            TinyAsrException.UnsupportedLanguage(languageCode)
        } else TinyAsrException.Inference(d)
    }

    internal fun effectiveConfig(): TinyAsrConfig {
        val low = config.powerMode == PowerMode.LowPower
        val fast = config.recognitionMode == RecognitionMode.Fast
        val accurate = config.recognitionMode == RecognitionMode.Accurate
        val beam = when {
            config.beamWidth != 0 -> config.beamWidth
            low || fast -> 1
            accurate -> 8
            else -> 0
        }
        return config.copy(
            language = activeLanguage,
            lowCpuMode = low || fast || config.lowCpuMode,
            threads = if (low) Threading.Fixed(1) else config.threads,
            beamWidth = beam,
        )
    }

    private fun canonicalLanguage(language: Language): Language =
        if (language == Language.AUTO) Language.AUTO
        else catalog.findLanguage(language.code)?.let { Language.of(it.code) } ?: language

    /** Asks the app (or direct initial files) for local model files for [language]. */
    private suspend fun filesFor(language: Language): ModelFiles? {
        val canonical = canonicalLanguage(language)
        if (canonical == canonicalLanguage(config.language) && config.models != null) return config.models
        return config.modelSource?.resolve(canonical)
    }

    /** Resolves the catalog metadata and local files for an explicit language. */
    internal suspend fun resolveExplicit(language: Language): ResolvedLanguage {
        if (language == Language.AUTO) throw TinyAsrException.InvalidInput("AUTO is not an explicit language")
        val info = catalog.findLanguage(language.code) ?: throw TinyAsrException.UnsupportedLanguage(language.code)
        val files = filesFor(Language.of(info.code)) ?: throw TinyAsrException.ModelMissing(info.code)
        val pack = catalog.packsById[files.packId] ?: catalog.packsById[info.packId]
            ?: throw TinyAsrException.UnsupportedLanguage(info.code)
        resolvedFiles[info.code] = files
        return ResolvedLanguage(info, pack)
    }

    /** AUTO-detected language resolution: asks the app's model source for local files of the detected language. */
    internal suspend fun resolveDetected(det: LidDetection): ResolvedLanguage {
        val target = catalog.lid.toAsr[det.code] ?: throw TinyAsrException.UnsupportedDetectedLanguage(det.code, det.confidence)
        return try {
            resolveExplicit(Language.of(target))
        } catch (e: TinyAsrException.UnsupportedLanguage) {
            throw TinyAsrException.UnsupportedDetectedLanguage(det.code, det.confidence)
        }
    }

    private suspend fun threadsForLoad(): Int {
        return when (val t = effectiveConfig().threads) {
            is Threading.Fixed -> t.threads.coerceIn(1, maxOf(1, Runtime.getRuntime().availableProcessors()))
            Threading.Auto -> worker.run {
                if (pinnedThreads == 0) {
                    val big = try { deps.native.pinCurrentThreadToBigCores() } catch (_: Throwable) { 0 }
                    pinnedThreads = if (big > 0) big else 1
                }
                pinnedThreads
            }
        }
    }

    private suspend fun loadModelsNative(asrPath: String, vadPath: String, paraPath: String?, threads: Int): Long {
        var created = 0L
        try {
            return worker.run {
                val h = deps.native.loadModels(asrPath, vadPath, paraPath, threads)
                created = h
                h
            }
        } catch (e: Throwable) {
            if (created != 0L) worker.submit { deps.native.freeModels(created) }
            if (e is NativeFailure) throw mapLoadFailure(e)
            throw e
        }
    }

    internal suspend fun ensureLoaded(
        resolved: ResolvedLanguage,
        paragraphing: Boolean,
    ): Long = loadLock.withLock {
        val files = resolvedFiles[resolved.language.code] ?: filesFor(Language.of(resolved.language.code))
            ?: throw TinyAsrException.ModelMissing(resolved.language.code)
        val asrPath = (files.asr ?: throw TinyAsrException.ModelMissing(resolved.pack.id)).path
        val vadPath = files.vad.path
        val paraPath = if (paragraphing) (files.paragraph ?: throw TinyAsrException.ModelMissing("tinypar")).path else null
        val existing = loadedPack
        val paths = listOf(asrPath, vadPath, paraPath)
        if (existing != null && existing.resolved.pack.id == resolved.pack.id && existing.paragraphing == paragraphing && existing.paths == paths) {
            preparedLanguageInfo = resolved.language
            return@withLock existing.handle
        }
        val threads = threadsForLoad()
        val handle = loadModelsNative(asrPath, vadPath, paraPath, threads)
        if (existing != null && existing.handle != 0L) {
            try { worker.call { deps.native.freeModels(existing.handle) } } catch (_: Throwable) { }
        }
        loadedPack = LoadedPack(resolved, handle, paragraphing, paths)
        preparedLanguageInfo = resolved.language
        return@withLock handle
    }

    internal suspend fun ensureLidLoaded(): Long = loadLock.withLock {
        val existing = lidHandle
        if (existing != 0L) return@withLock existing
        val files = if (config.language == Language.AUTO && config.models?.detector != null) config.models else config.modelSource?.resolve(Language.AUTO)
        val lidPath = (files?.detector ?: throw TinyAsrException.ModelMissing("tinylid")).path
        val vadPath = files.vad.path
        val threads = threadsForLoad()
        var created = 0L
        try {
            val h = worker.run {
                val x = deps.native.lidLoad(lidPath, vadPath, threads)
                created = x
                x
            }
            lidHandle = h
            return@withLock h
        } catch (e: Throwable) {
            if (created != 0L) worker.submit { deps.native.lidFree(created) }
            if (e is NativeFailure) throw mapLoadFailure(e)
            throw e
        }
    }

    internal fun lidHandleOrZero(): Long = lidHandle

    // ------------------------------------------------------------------ prepare

    override suspend fun prepare(onProgress: (PrepareProgress) -> Unit) {
        synchronized(stateMonitor) {
            if (closed) throw TinyAsrException.EngineClosed()
            if (live != null) throw TinyAsrException.Busy("live session active")
            fileOps++
        }
        val job = currentCoroutineContext()[Job]
        registerJob(job)
        try {
            opLock.withLock {
                if (closed) throw TinyAsrException.EngineClosed()
                val language = activeLanguage
                if (language == Language.AUTO) {
                    onProgress(PrepareProgress.Loading(null))
                    ensureLidLoaded()
                    preparedFlag = true
                    preparedLanguageInfo = null
                    onProgress(PrepareProgress.Ready(null))
                } else {
                    val resolved = resolveExplicit(language)
                    onProgress(PrepareProgress.Loading(resolved.language))
                    ensureLoaded(resolved, config.paragraphing)
                    activeLanguage = Language.of(resolved.language.code)
                    preparedFlag = true
                    preparedLanguageInfo = resolved.language
                    onProgress(PrepareProgress.Ready(resolved.language))
                }
            }
        } finally {
            unregisterJob(job)
            synchronized(stateMonitor) { fileOps = (fileOps - 1).coerceAtLeast(0) }
        }
    }

    // ------------------------------------------------------------------ file transcription

    override suspend fun transcribe(uri: Uri, options: TranscribeOptions, onProgress: (TranscriptionProgress) -> Unit): TranscriptionResult =
        transcribePipeline({ deps.decoder.openUri(uri) }, options, onProgress)

    override suspend fun transcribe(file: java.io.File, options: TranscribeOptions, onProgress: (TranscriptionProgress) -> Unit): TranscriptionResult {
        if (!file.isFile) throw TinyAsrException.InvalidInput("Audio file not found: ${file.path}")
        return transcribePipeline({ deps.decoder.openFile(file) }, options, onProgress)
    }

    override suspend fun transcribe(input: InputStream, options: TranscribeOptions, onProgress: (TranscriptionProgress) -> Unit): TranscriptionResult =
        transcribePipeline({ deps.decoder.openStream(input) }, options, onProgress)

    private suspend fun transcribePipeline(
        open: () -> DecodedAudio,
        options: TranscribeOptions,
        onProgress: (TranscriptionProgress) -> Unit,
    ): TranscriptionResult {
        validateTranscribeOptions(options)
        synchronized(stateMonitor) {
            if (closed) throw TinyAsrException.EngineClosed()
            if (live != null) throw TinyAsrException.Busy("live session active")
            fileOps++
        }
        val job = currentCoroutineContext()[Job]
        registerJob(job)
        try {
            return opLock.withLock {
                if (closed) throw TinyAsrException.EngineClosed()
                var openedRef: DecodedAudio? = null
                val opened: DecodedAudio = try {
                    withContext(deps.ioDispatcher) { openedRef = open(); openedRef!! }
                } catch (e: CancellationException) {
                    openedRef?.let { try { it.close() } catch (_: Throwable) { } }
                    throw e
                } catch (e: TinyAsrException) {
                    openedRef?.let { try { it.close() } catch (_: Throwable) { } }
                    throw e
                } catch (e: Exception) {
                    openedRef?.let { try { it.close() } catch (_: Throwable) { } }
                    throw TinyAsrException.AudioDecode(e.message ?: "Cannot open audio", e)
                }
                val eff = effectiveConfig()
                val pipeline = FilePipeline(
                    config = eff,
                    native = deps.native,
                    worker = worker,
                    ioDispatcher = deps.ioDispatcher,
                    decoded = opened,
                    options = options,
                    resolveExplicit = { lang -> resolveExplicit(lang) },
                    resolveDetected = { det -> resolveDetected(det) },
                    ensurePackLoaded = { resolved, para -> ensureLoaded(resolved, para) },
                    ensureLidLoaded = { ensureLidLoaded() },
                    lidSpeechSeconds = { pcm ->
                        val h = ensureLidLoaded()
                        worker.run { deps.native.lidSpeechSeconds(h, pcm, 0, pcm.size) }.toFloat()
                    },
                    onProgress = onProgress,
                )
                pipeline.run()
            }
        } finally {
            unregisterJob(job)
            synchronized(stateMonitor) { fileOps = (fileOps - 1).coerceAtLeast(0) }
        }
    }

    // ------------------------------------------------------------------ live transcription

    override fun startListening(options: ListeningOptions): ListeningSession {
        validateListeningOptions(options)
        if (closed) throw TinyAsrException.EngineClosed()
        if (!deps.hasRecordPermission()) throw TinyAsrException.PermissionRequired()
        val factory = deps.captureFactory ?: throw TinyAsrException.AudioDecode("Audio capture is not available on this platform")
        val eff = effectiveConfig()
        val audioConfig = options.audioConfig ?: eff.audioConfig
        if (audioConfig.channel != 1) throw TinyAsrException.InvalidInput("Only mono capture is supported (channel = 1)")
        if (audioConfig.sampleRate <= 0) throw TinyAsrException.InvalidInput("sampleRate must be > 0")
        if (audioConfig.chunkMillis <= 0) throw TinyAsrException.InvalidInput("chunkMillis must be > 0")
        val requested = options.language ?: activeLanguage
        if (requested != Language.AUTO && catalog.findLanguage(requested.code) == null) {
            throw TinyAsrException.UnsupportedLanguage(requested.code)
        }
        val initialInfo = if (requested == Language.AUTO) null else catalog.findLanguage(requested.code)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val pipeline = LivePipeline(
            config = eff,
            options = options,
            resolveExplicit = { lang -> resolveExplicit(lang) },
            resolveDetected = { det -> resolveDetected(det) },
            detectedLanguageInfo = { det ->
                catalog.lid.toAsr[det.code]?.let { catalog.findLanguage(it) }
            },
            onActiveLanguage = { info ->
                // Keep AUTO as the configured session language after auto-detection; only explicit
                // session-level switches should change the default language for the next session.
                if (activeLanguage != Language.AUTO) activeLanguage = canonicalLanguage(Language.of(info.code))
                preparedLanguageInfo = info
                preparedFlag = true
            },
            native = deps.native,
            worker = worker,
            ioDispatcher = deps.ioDispatcher,
            captureFactory = factory,
            audioConfig = audioConfig,
            ensurePackLoaded = { resolved, para -> ensureLoaded(resolved, para) },
            ensureLidLoaded = { ensureLidLoaded() },
            lidDetect = { pcm ->
                val h = ensureLidLoaded()
                parseLidDetect(worker.run { deps.native.lidDetect(h, pcm, 0, pcm.size) })
            },
            lidSpeechSeconds = { pcm ->
                val h = ensureLidLoaded()
                worker.run { deps.native.lidSpeechSeconds(h, pcm, 0, pcm.size) }.toFloat()
            },
            initialLanguage = initialInfo,
        )
        val job = scope.launch(start = CoroutineStart.LAZY) { pipeline.run() }
        val session = LiveSessionImpl(scope, job, pipeline)
        synchronized(stateMonitor) {
            if (closed) { scope.cancel(); throw TinyAsrException.EngineClosed() }
            if (live != null) { scope.cancel(); throw TinyAsrException.Busy("live session active") }
            if (fileOps > 0) { scope.cancel(); throw TinyAsrException.Busy("transcription or preparation in progress") }
            live = session
        }
        activeJobs.add(job)
        job.invokeOnCompletion {
            activeJobs.remove(job)
            synchronized(stateMonitor) { if (live === session) live = null }
        }
        job.start()
        return session
    }

    // ------------------------------------------------------------------ adaptive language switching / unload

    override suspend fun switchLanguage(language: Language, onProgress: (PrepareProgress) -> Unit): LanguageInfo? {
        if (closed) throw TinyAsrException.EngineClosed()
        val liveSession = synchronized(stateMonitor) { live }
        if (liveSession != null) {
            if (language == Language.AUTO) {
                throw TinyAsrException.InvalidInput("Switching a live session to AUTO is not supported; stop it and start a new session")
            }
            val info = liveSession.switchLanguage(language, onProgress)
            activeLanguage = canonicalLanguage(language)
            if (info != null) {
                activeLanguage = canonicalLanguage(Language.of(info.code))
                preparedLanguageInfo = info
                preparedFlag = true
            }
            return info
        }
        synchronized(stateMonitor) {
            if (closed) throw TinyAsrException.EngineClosed()
            if (live != null) throw TinyAsrException.Busy("live session active")
            fileOps++
        }
        val job = currentCoroutineContext()[Job]
        registerJob(job)
        try {
            return opLock.withLock {
                if (closed) throw TinyAsrException.EngineClosed()
                if (language == Language.AUTO) {
                    onProgress(PrepareProgress.Loading(null))
                    ensureLidLoaded()
                    activeLanguage = Language.AUTO
                    preparedFlag = true
                    preparedLanguageInfo = null
                    onProgress(PrepareProgress.Ready(null))
                    return@withLock null
                }
                val resolved = resolveExplicit(language)
                onProgress(PrepareProgress.Loading(resolved.language))
                ensureLoaded(resolved, config.paragraphing)
                activeLanguage = Language.of(resolved.language.code)
                preparedFlag = true
                preparedLanguageInfo = resolved.language
                onProgress(PrepareProgress.Ready(resolved.language))
                resolved.language
            }
        } finally {
            unregisterJob(job)
            synchronized(stateMonitor) { fileOps = (fileOps - 1).coerceAtLeast(0) }
        }
    }

    override suspend fun unload() {
        synchronized(stateMonitor) {
            if (closed) throw TinyAsrException.EngineClosed()
            if (live != null) throw TinyAsrException.Busy("live session active")
            fileOps++
        }
        val job = currentCoroutineContext()[Job]
        registerJob(job)
        try {
            opLock.withLock {
                loadLock.withLock {
                    if (closed) throw TinyAsrException.EngineClosed()
                    val pack = loadedPack
                    loadedPack = null
                    val lid = lidHandle
                    lidHandle = 0L
                    if (pack != null || lid != 0L) {
                        try {
                            worker.call {
                                if (lid != 0L) deps.native.lidFree(lid)
                                if (pack != null && pack.handle != 0L) deps.native.freeModels(pack.handle)
                            }
                        } catch (_: Throwable) { }
                    }
                    preparedFlag = false
                    preparedLanguageInfo = null
                }
            }
        } finally {
            unregisterJob(job)
            synchronized(stateMonitor) { fileOps = (fileOps - 1).coerceAtLeast(0) }
        }
    }

    // ------------------------------------------------------------------ close

    override suspend fun awaitLiveSessionClosed() {
        val session = synchronized(stateMonitor) { live }
        (session as? LiveSessionImpl)?.awaitClosed()
        // Also wait for any cancelled file/prepare/switch jobs so models cannot be freed under them.
        activeJobs.toList().forEach { it.join() }
    }

    override fun close() {
        val l: LiveSessionImpl?
        val jobs: List<Job>
        synchronized(stateMonitor) {
            if (closed) return
            closed = true
            l = live
            jobs = activeJobs.toList()
        }
        preparedFlag = false
        preparedLanguageInfo = null
        l?.cancel()
        jobs.forEach { it.cancel() }
        val cleanup = Runnable {
            // Never free native models while a session/file job can still touch them. Cancelled jobs
            // finish their native teardown first; only then acquire engine locks and release handles.
            runBlocking {
                jobs.forEach { it.join() }
                // Jobs registered between the snapshot and close are also drained.
                while (true) {
                    val rest = activeJobs.toList()
                    if (rest.isEmpty()) break
                    rest.forEach { it.join() }
                }
                opLock.withLock {
                    loadLock.withLock {
                        val lid = lidHandle
                        lidHandle = 0L
                        val pack = loadedPack
                        loadedPack = null
                        if (lid != 0L || (pack != null && pack.handle != 0L)) {
                            try {
                                worker.call {
                                    if (lid != 0L) deps.native.lidFree(lid)
                                    if (pack != null && pack.handle != 0L) deps.native.freeModels(pack.handle)
                                }
                            } catch (_: Throwable) { }
                        }
                    }
                }
            }
            worker.close()
        }
        if (jobs.isEmpty()) {
            cleanup.run()
        } else {
            Thread(cleanup, "tinyasr-cleanup").apply { isDaemon = true; start() }
        }
    }
}
