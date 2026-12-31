package com.tinyasr.android.internal

import android.net.Uri
import com.tinyasr.android.AsrEvent
import com.tinyasr.android.AudioConfig
import com.tinyasr.android.DownloadProgress
import com.tinyasr.android.InstalledAsset
import com.tinyasr.android.InstalledAsset as InstalledAssetAlias
import com.tinyasr.android.Language
import com.tinyasr.android.ListeningOptions
import com.tinyasr.android.ListeningSession
import com.tinyasr.android.ModelManager
import com.tinyasr.android.AmbiguityPolicy
import com.tinyasr.android.LanguageInfo
import com.tinyasr.android.PowerMode
import com.tinyasr.android.RecognitionMode
import com.tinyasr.android.PrepareProgress
import com.tinyasr.android.ResolvedLanguage
import com.tinyasr.android.Threading
import com.tinyasr.android.TinyAsr
import com.tinyasr.android.TinyAsrCatalog
import com.tinyasr.android.TinyAsrConfig
import com.tinyasr.android.TinyAsrException
import com.tinyasr.android.TranscribeOptions
import com.tinyasr.android.TranscriptionProgress
import com.tinyasr.android.TranscriptionResult
import com.tinyasr.android.internal.audio.AudioCapture
import com.tinyasr.android.internal.audio.AudioDecoder
import com.tinyasr.android.internal.audio.DecodedAudio
import com.tinyasr.android.internal.model.DefaultModelManager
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
import java.io.File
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
    override val modelManager: ModelManager,
    internal val deps: EngineDeps,
    internal val worker: NativeWorker = NativeWorker(),
) : TinyAsr {
    private val opLock = Mutex()
    private val loadLock = Mutex()
    private val stateMonitor = Any()
    private val activeJobs: MutableSet<Job> = ConcurrentHashMap.newKeySet()
    private val verifiedAssets: MutableSet<String> = ConcurrentHashMap.newKeySet()
    @Volatile private var closed = false
    @Volatile private var activeLanguage: Language = config.language
    @Volatile private var activePackId: String? = config.packId
    @Volatile private var preparedFlag = false
    @Volatile private var preparedLanguageInfo: com.tinyasr.android.LanguageInfo? = null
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
            packId = activePackId,
            lowCpuMode = low || fast || config.lowCpuMode,
            threads = if (low) Threading.Fixed(1) else config.threads,
            beamWidth = beam,
        )
    }

    /** Installed-aware, ambiguity-aware explicit language resolution (see `docs/API.md`). */
    internal fun resolveExplicit(language: Language, packIdOverride: String? = null, ambiguityOverride: AmbiguityPolicy? = null): ResolvedLanguage {
        if (language == Language.AUTO) throw TinyAsrException.InvalidInput("AUTO is not an explicit language")
        val override = packIdOverride ?: activePackId
        if (override != null) {
            return catalog.resolve(language.code, override) ?: throw TinyAsrException.UnsupportedLanguage(language.code)
        }
        val candidates = catalog.packs.mapNotNull { p -> catalog.resolve(language.code, p.id) }
        if (candidates.isEmpty()) throw TinyAsrException.UnsupportedLanguage(language.code)
        val available = candidates.filter { modelManager.installed(it.pack.id) != null || config.modelFiles.containsKey(it.pack.id) }
        return when {
            available.size == 1 -> available[0]
            available.size > 1 -> {
                val policy = ambiguityOverride ?: config.ambiguityPolicy
                if (policy == AmbiguityPolicy.PreferDefault) catalog.resolve(language.code, null) ?: available[0]
                else throw TinyAsrException.AmbiguousModel(
                    language.code,
                    available.map { TinyAsrException.ModelCandidate(it.pack.id, it.language.code, it.language.displayName) },
                )
            }
            else -> catalog.resolve(language.code, null) ?: candidates.first()
        }
    }

    /** AUTO-detected language resolution: uses a unique installed pack, else the canonical default (never ambiguous). */
    internal fun resolveDetected(det: LidDetection): ResolvedLanguage {
        val target = catalog.lid.toAsr[det.code] ?: throw TinyAsrException.UnsupportedDetectedLanguage(det.code, det.confidence)
        return try {
            resolveExplicit(Language.of(target), null, AmbiguityPolicy.PreferDefault)
        } catch (e: TinyAsrException.UnsupportedLanguage) {
            throw TinyAsrException.UnsupportedDetectedLanguage(det.code, det.confidence)
        }
    }

    private fun installedPath(assetId: String): String =
        modelManager.installed(assetId)?.path ?: throw TinyAsrException.CorruptAsset(assetId, "asset not installed")

    private suspend fun ensureAssetHealthy(
        assetId: String,
        ensure: suspend ((DownloadProgress) -> Unit) -> InstalledAssetAlias,
        onProgress: (DownloadProgress) -> Unit,
    ): InstalledAssetAlias {
        val mm = modelManager
        var wasCorrupt = false
        if (mm is DefaultModelManager && assetId !in verifiedAssets && mm.installed(assetId) != null) {
            val ok = withContext(deps.ioDispatcher) {
                if (mm.deepVerify(assetId)) true else { mm.delete(assetId); false }
            }
            if (ok) verifiedAssets.add(assetId) else wasCorrupt = true
        }
        val result = try {
            ensure(onProgress)
        } catch (e: TinyAsrException.ModelMissing) {
            if (wasCorrupt) throw TinyAsrException.CorruptAsset(assetId, "installed file is corrupt and network is disabled")
            throw e
        }
        verifiedAssets.add(assetId)
        return result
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

    private fun isGzip(file: File): Boolean = try {
        file.inputStream().use { s ->
            val h = ByteArray(2)
            s.read(h) == 2 && h[0] == 0x1f.toByte() && h[1] == 0x8b.toByte()
        }
    } catch (_: java.io.IOException) { false }

    private suspend fun overridePath(assetId: String, file: File, onProgress: (DownloadProgress) -> Unit): String {
        if (!file.isFile) throw TinyAsrException.ModelMissing(assetId)
        if (!isGzip(file)) return file.path
        val installed = try {
            modelManager.installFromFile(assetId, file, onProgress)
        } catch (e: TinyAsrException.InvalidInput) {
            throw TinyAsrException.ModelMissing(assetId)
        }
        verifiedAssets.add(assetId)
        return installed.path
    }

    private suspend fun ensureAssetPath(
        assetId: String,
        ensure: suspend ((DownloadProgress) -> Unit) -> InstalledAssetAlias,
        onProgress: (DownloadProgress) -> Unit,
    ): String {
        val override = config.modelFiles[assetId]
        if (override != null) return overridePath(assetId, override, onProgress)
        ensureAssetHealthy(assetId, ensure, onProgress)
        return installedPath(assetId)
    }

    internal suspend fun ensureLoaded(
        resolved: ResolvedLanguage,
        paragraphing: Boolean,
        onDownloadProgress: (DownloadProgress) -> Unit = {},
    ): Long = loadLock.withLock {
        val asrPath = ensureAssetPath(resolved.pack.id, { cb -> modelManager.ensurePack(resolved.pack.id, cb) }, onDownloadProgress)
        val vadPath = ensureAssetPath("vad", { cb -> modelManager.ensureComponent("vad", cb) }, onDownloadProgress)
        val paraPath = if (paragraphing) ensureAssetPath("tinypar", { cb -> modelManager.ensureComponent("tinypar", cb) }, onDownloadProgress) else null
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

    internal suspend fun ensureLidLoaded(onDownloadProgress: (DownloadProgress) -> Unit = {}): Long = loadLock.withLock {
        val existing = lidHandle
        if (existing != 0L) return@withLock existing
        val lidPath = ensureAssetPath("tinylid", { cb -> modelManager.ensureComponent("tinylid", cb) }, onDownloadProgress)
        val vadPath = ensureAssetPath("vad", { cb -> modelManager.ensureComponent("vad", cb) }, onDownloadProgress)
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
                val dl = { p: DownloadProgress -> onProgress(PrepareProgress.Downloading(p.assetId, p.bytesDownloaded, p.totalBytes, p.fraction)) }
                val language = activeLanguage
                if (language == Language.AUTO) {
                    onProgress(PrepareProgress.Loading(null))
                    ensureLidLoaded(dl)
                    if (config.paragraphing) {
                        ensureAssetHealthy("tinypar", { cb -> modelManager.ensureComponent("tinypar", cb) }, dl)
                    }
                    preparedFlag = true
                    onProgress(PrepareProgress.Ready(null))
                } else {
                    val resolved = resolveExplicit(language, activePackId)
                    onProgress(PrepareProgress.Loading(resolved.language))
                    ensureLoaded(resolved, config.paragraphing, dl)
                    preparedFlag = true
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

    override suspend fun transcribe(file: File, options: TranscribeOptions, onProgress: (TranscriptionProgress) -> Unit): TranscriptionResult {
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
                    resolveExplicit = { lang, pack -> resolveExplicit(lang, pack, eff.ambiguityPolicy) },
                    resolveDetected = { det -> resolveDetected(det) },
                    ensurePackLoaded = { resolved, para -> ensureLoaded(resolved, para) },
                    ensureLidLoaded = { ensureLidLoaded() },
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
        if (closed) throw TinyAsrException.EngineClosed()
        if (!deps.hasRecordPermission()) throw TinyAsrException.PermissionRequired()
        val factory = deps.captureFactory ?: throw TinyAsrException.AudioDecode("Audio capture is not available on this platform")
        val eff = effectiveConfig()
        val audioConfig = options.audioConfig ?: eff.audioConfig
        if (audioConfig.channel != 1) throw TinyAsrException.InvalidInput("Only mono capture is supported (channel = 1)")
        if (audioConfig.sampleRate <= 0) throw TinyAsrException.InvalidInput("sampleRate must be > 0")
        if (audioConfig.chunkMillis <= 0) throw TinyAsrException.InvalidInput("chunkMillis must be > 0")
        val requested = options.language ?: activeLanguage
        val packOverride = options.packId ?: activePackId
        val initialResolved = if (requested != Language.AUTO) {
            resolveExplicit(requested, packOverride, eff.ambiguityPolicy)
        } else null
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val pipeline = LivePipeline(
            config = eff,
            options = options,
            resolveExplicit = { lang, pack -> resolveExplicit(lang, pack, eff.ambiguityPolicy) },
            resolveDetected = { det -> resolveDetected(det) },
            native = deps.native,
            worker = worker,
            ioDispatcher = deps.ioDispatcher,
            captureFactory = factory,
            audioConfig = audioConfig,
            ensurePackLoaded = { resolved, para, progress -> ensureLoaded(resolved, para, progress) },
            ensureLidLoaded = { ensureLidLoaded() },
            lidDetect = { pcm ->
                val h = ensureLidLoaded()
                parseLidDetect(worker.run { deps.native.lidDetect(h, pcm, 0, pcm.size) })
            },
            lidSpeechSeconds = { pcm ->
                val h = ensureLidLoaded()
                worker.run { deps.native.lidSpeechSeconds(h, pcm, 0, pcm.size) }.toFloat()
            },
            initialLanguage = initialResolved?.language,
        )
        val job = scope.launch(start = CoroutineStart.LAZY) { pipeline.run() }
        var sessionRef: LiveSessionImpl? = null
        val onClosed = { synchronized(stateMonitor) { if (sessionRef != null && live === sessionRef) live = null } }
        val session = LiveSessionImpl(scope, job, pipeline, onClosed)
        sessionRef = session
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

    override suspend fun switchLanguage(language: Language, packId: String?, onProgress: (PrepareProgress) -> Unit): LanguageInfo? {
        if (closed) throw TinyAsrException.EngineClosed()
        val liveSession = synchronized(stateMonitor) { live }
        if (liveSession != null) {
            if (language == Language.AUTO) {
                throw TinyAsrException.InvalidInput("Switching a live session to AUTO is not supported; stop it and start a new session")
            }
            val info = liveSession.switchLanguage(language, packId, onProgress)
            activeLanguage = language
            activePackId = packId
            preparedLanguageInfo = info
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
                activeLanguage = language
                activePackId = packId
                val dl = { p: DownloadProgress -> onProgress(PrepareProgress.Downloading(p.assetId, p.bytesDownloaded, p.totalBytes, p.fraction)) }
                if (language == Language.AUTO) {
                    onProgress(PrepareProgress.Loading(null))
                    ensureLidLoaded(dl)
                    if (config.paragraphing) ensureAssetHealthy("tinypar", { cb -> modelManager.ensureComponent("tinypar", cb) }, dl)
                    preparedFlag = true
                    preparedLanguageInfo = null
                    onProgress(PrepareProgress.Ready(null))
                    return@withLock null
                }
                val resolved = resolveExplicit(language, packId, effectiveConfig().ambiguityPolicy)
                onProgress(PrepareProgress.Loading(resolved.language))
                ensureLoaded(resolved, config.paragraphing, dl)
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
                verifiedAssets.clear()
                preparedFlag = false
                preparedLanguageInfo = null
            }
        } finally {
            unregisterJob(job)
            synchronized(stateMonitor) { fileOps = (fileOps - 1).coerceAtLeast(0) }
        }
    }

    // ------------------------------------------------------------------ close

    override fun close() {
        val l: LiveSessionImpl?
        val jobs: List<Job>
        synchronized(stateMonitor) {
            if (closed) return
            closed = true
            l = live
            live = null
            jobs = activeJobs.toList()
        }
        preparedFlag = false
        preparedLanguageInfo = null
        l?.cancel()
        jobs.forEach { it.cancel() }
        val cleanup = Runnable {
            if (jobs.isNotEmpty()) {
                // Jobs may still be finishing native calls / freeing their handles (worker.call). Wait for them
                // off the caller thread so a Main-confined caller can never deadlock its own job finalizers.
                runBlocking {
                    withTimeoutOrNull(10_000) {
                        for (j in jobs) j.join()
                    }
                }
            }
            worker.submit {
                val lid = lidHandle
                if (lid != 0L) { lidHandle = 0L; deps.native.lidFree(lid) }
                val pack = loadedPack
                loadedPack = null
                if (pack != null && pack.handle != 0L) deps.native.freeModels(pack.handle)
            }
            worker.close()
        }
        if (jobs.isEmpty()) cleanup.run()
        else Thread(cleanup, "tinyasr-cleanup").apply { isDaemon = true; start() }
    }
}
