# Public API Reference

Package: `com.tinyasr.android`. Everything else is `internal`. All public API is
in the `library` module and works through the AAR.

## Entry points

```kotlin
fun TinyAsr.Companion.create(context: Context, config: TinyAsrConfig = TinyAsrConfig()): TinyAsr
fun TinyAsr.Companion.create(context: Context, configure: TinyAsrConfigBuilder.() -> Unit): TinyAsr
fun TinyAsr.Companion.create(context: Context, language: Language, configure: TinyAsrConfigBuilder.() -> Unit = {}): TinyAsr
fun TinyAsr.Companion.createModelManager(context: Context, config: TinyAsrConfig = TinyAsrConfig()): ModelManager
```

Flat Kotlin builder (every property has a default; no nested scopes):

```kotlin
val asr = TinyAsr.create(context, Language.PERSIAN) {
    beamWidth = 4
    paragraphing = true
    lowCpuMode = false
    threads = Threading.Auto
    powerMode = PowerMode.Automatic
    recognitionMode = RecognitionMode.Balanced
    ambiguityPolicy = AmbiguityPolicy.Error
    modelDirectory = File(context.filesDir, "models")
    offline = false                // shorthand for networkAllowed = false/true
    downloadBaseUrl = null         // optional download mirror (HTTPS, or loopback for tests)
    model("fa", file)              // local raw runtime file OR official .gz (verified & installed)
    model(file)                    // infers asset id from catalog filename (fa.tzf, silero_vad.onnx, …)
    contextHints = ContextHints(title = "Chat", description = "Bio", caption = "Video",
        phrases = listOf("TinyASR"), boost = 0f)
    audioConfig = AudioConfig(sampleRate = 16_000, channel = 1, chunkMillis = 20,
        audioSource = AudioSource.AUTO)
}
```

`TinyAsrConfig` is the immutable equivalent (`TinyAsr.create(context, TinyAsrConfig(...))`).

Extensions: `Language("fa")` (operator invoke), `Language.isAuto`,
`TinyAsr.transcribe(uri|file|inputStream, Language.PERSIAN)`,
`TinyAsr.startListening(Language.PERSIAN)`,
`ListeningSession.awaitResult { partialText -> }` (collects until completion, throws typed errors),
and `TinyAsr.create(context, Language.PERSIAN)`.

Model sources:
- **Bundled assets**: if an AAR flavor ships `assets/models/<downloadFile>` (or raw
  `assets/models/<file>`), `ModelManager.ensure*` installs that asset first — offline, SHA-256
  verified — before considering the network. (The Android build may decompress `.gz` assets into
  `assets/models/<file>`; both names are handled.)
- **Local files**: `TinyAsrConfig.modelFiles` / builder `model(assetId, file)` bypass the model
  manager for that asset. Raw runtime files are passed directly to the native loader; official
  `.gz` files are verified + installed via `installFromFile`.
- **URL**: `ModelManager.installFromUrl(assetId, url, onProgress)` downloads from an explicit URL
  (HTTPS, or loopback/10.0.2.2 HTTP for tests), verifies the catalog SHA-256 and installs atomically.
- **File/stream/assets**: `installFromFile`, `installFromStream`, `installFromAssets`.
- Default: pinned HF revision download (if `networkAllowed`) or `ModelMissing`.

`TinyAsrConfig` exposes flat fields (`language`, `packId`, `beamWidth`, `lowCpuMode`,
`paragraphing`, `threads`, `modelDirectory`, `downloadBaseUrl`, `contextHints`, `networkAllowed`,
`audioConfig`, `powerMode`, `ambiguityPolicy`, `recognitionMode`, `modelFiles`), all with defaults.
`paragraphing` defaults to `true` (tinypar is downloaded if missing; set `false` to skip it).
`recognitionMode` is `Fast` (beam 1 + low-CPU live), `Balanced` (default; upstream beam 4) or
`Accurate` (beam 8 full-context). TinyASR has one INT4 weight set per language pack, so accuracy/speed
is controlled by search width and low-CPU mode rather than separate models; an explicit `beamWidth`
overrides the preset.

`create` uses `context.applicationContext`, validates config, checks the device
ABI against `{arm64-v8a, armeabi-v7a, x86_64}`, loads `libtinyasr.so`, and
builds the engine. It throws `TinyAsrException.UnsupportedAbi` or `TinyAsrException.NativeLoad`
if the native library cannot be loaded, and `TinyAsrException.InvalidInput` for invalid
config (negative `beamWidth`, non-positive threads/chunk/sample rate, non-mono
`AudioConfig.channel`). Model preparation/downloads happen lazily in
`prepare()`, `transcribe()` or a live session.

`createModelManager` needs no native library and is suitable for settings /
catalog screens.

## `TinyAsr`

```kotlin
interface TinyAsr : Closeable {
    val catalog: TinyAsrCatalog
    val modelManager: ModelManager
    val config: TinyAsrConfig
    val isPrepared: Boolean
    val preparedLanguage: LanguageInfo?

    suspend fun prepare(onProgress: (PrepareProgress) -> Unit = {})

    suspend fun transcribe(uri: Uri, options: TranscribeOptions = TranscribeOptions(),
                           onProgress: (TranscriptionProgress) -> Unit = {}): TranscriptionResult
    suspend fun transcribe(file: File, options: TranscribeOptions = TranscribeOptions(),
                           onProgress: (TranscriptionProgress) -> Unit = {}): TranscriptionResult
    suspend fun transcribe(input: InputStream, options: TranscribeOptions = TranscribeOptions(),
                           onProgress: (TranscriptionProgress) -> Unit = {}): TranscriptionResult

    fun startListening(options: ListeningOptions = ListeningOptions()): ListeningSession
    override fun close()
}
```

Behavior:

- `prepare()`:
  - explicit language: resolves the code (case-insensitive, `-`/`_`
    equivalent, base codes allowed, optional `config.packId`) → downloads pack
    + `vad` + `tinypar` (if `paragraphing`) → loads native models. Emits
    `PrepareProgress.Loading(language)`, `Downloading(assetId, bytesDownloaded,
    totalBytes, fraction)` for missing assets, and `Ready(language)`.
  - `Language.AUTO`: downloads/loads `tinylid` + `vad` (+ `tinypar` if
    paragraphing) → emits `Loading(null)` … `Ready(null)`. `preparedLanguage`
    stays null until a detection resolves a language.
  - `prepare()` is serialized and idempotent; it throws
    `TinyAsrException.UnsupportedLanguage` for unknown codes and typed model errors.
- `transcribe(...)`:
  - Requires no prior `prepare()`: it auto-prepares (ensures the pack/LID and
    loads models) before decoding.
  - Rejects with `TinyAsrException.Busy` while a live session is active.
  - Accepts `Uri` (`file://` or `content://`), `File`, or `InputStream`
    (non-WAV streams are copied to a bounded cache temp file and closed).
  - `options.language` overrides `config.language`; `options.beamWidth`,
    `options.paragraphing`, `options.contextHints` override config.
  - Emits `TranscriptionProgress(fraction, positionSeconds, durationSeconds)` from
    consumed decoded samples / known duration (250 ms / 1% throttle), final
    `fraction = 1f`.
  - Returns `TranscriptionResult`. Empty file/stream → `TinyAsrException.InvalidInput`; an empty
    AUTO input or AUTO audio with no speech → `TinyAsrException.NoSpeechDetected`; silent audio
    with an explicit language returns an empty result; detected `ca`/`ne`/`sw`/`tl`/`other` →
    `TinyAsrException.UnsupportedDetectedLanguage(detectedCode, confidence)`; an unsupported
    explicit language fails with `TinyAsrException.UnsupportedLanguage` (after closing the opened
    decoder/temp file).
- `startListening(options)`:
  - Synchronously validates state (`TinyAsrException.EngineClosed`), permission
    (`TinyAsrException.PermissionRequired`), capture availability (`TinyAsrException.AudioDecode`
    if no capture factory), audio config (`TinyAsrException.InvalidInput`), explicit
    language (`TinyAsrException.UnsupportedLanguage`), and single-session exclusivity
    (`TinyAsrException.Busy`).
  - Returns a `ListeningSession` immediately; preparation/loading/capture run
    asynchronously and are reported as events.
- `close()`: idempotent. Cancels live session and in-flight operations, frees
  native session/model/LID handles, shuts down the native worker. After close,
  all operations throw `TinyAsrException.EngineClosed`.

## `ListeningSession`

```kotlin
interface ListeningSession : Closeable {
    val events: Flow<AsrEvent>            // single consumer; completes when stopped or after Error
    val language: StateFlow<LanguageInfo?> // explicit immediately; AUTO after detection
    suspend fun stop()                    // graceful: flush, final events, Completed, flow completes
    fun cancel()                          // immediate: abort capture, free resources, close flow
    override fun close() = cancel()
}
```

- Events channel is bounded (64); collectors should consume promptly.
- `stop()` flushes the native session (`finish`), emits final
  `Commit`/`Replace`/`Completed`, and joins the pipeline. `cancel()` is
  synchronous, clears the engine's live slot immediately, discards buffered
  events, and completes the flow (no `Completed`).
- Permission is the app's responsibility; the sample requests it with
  `ActivityResultContracts.RequestPermission`.

## `ModelManager`

```kotlin
interface ModelManager {
    val catalog: TinyAsrCatalog
    val modelDirectory: File
    fun installed(assetId: String): InstalledAsset?
    fun installedPacks(): List<String>
    fun cacheSizeBytes(): Long
    suspend fun ensurePack(packId: String, onProgress: (DownloadProgress) -> Unit = {}): InstalledAsset
    suspend fun ensureComponent(componentId: String, onProgress: (DownloadProgress) -> Unit = {}): InstalledAsset
    suspend fun installFromFile(assetId: String, source: File, onProgress: (DownloadProgress) -> Unit = {}): InstalledAsset
    suspend fun installFromUrl(assetId: String, url: String, onProgress: (DownloadProgress) -> Unit = {}): InstalledAsset
    suspend fun installFromStream(assetId: String, input: InputStream, onProgress: (DownloadProgress) -> Unit = {}): InstalledAsset
    suspend fun installFromAssets(assetPath: String, onProgress: (DownloadProgress) -> Unit = {}): InstalledAsset
    fun delete(assetId: String): Boolean
    fun deletePack(packId: String): Boolean
    fun clearAll(): Boolean
}
```

Asset ids: pack ids (`"fa"`, `"en-fa"`, …) and component ids `"vad"`,
`"tinylid"`, `"tinypar"`. `ensurePack` rejects components/pack mix-ups with
`TinyAsrException.InvalidInput`; `ensureComponent` accepts only components.

- Downloads use the pinned HF revision URL (or `config.downloadBaseUrl`;
  non-HTTPS only allowed for `127.0.0.1`/`localhost`/`10.0.2.2` test hosts).
- Concurrent `ensure` calls for the same asset share one download (per-asset
  mutex); all registered callbacks receive progress.
- Progress phases: `CONNECTING`, `DOWNLOADING`, `VERIFYING`, `INSTALLING`,
  `DONE`; `DownloadProgress(assetId, bytesDownloaded, totalBytes, fraction, phase)`.
- `installFromAssets(assetPath)` matches the path suffix against a catalog
  `downloadFile` (e.g. `"models/fa.tzf.gz"`) and reads via the Android asset
  opener; it throws `TinyAsrException.InvalidInput` for unknown paths or when not
  configured (JVM engines).
- `installFromUrl(assetId, url)` requires `networkAllowed` (otherwise `ModelMissing`), validates
  the URL scheme, downloads with resume/redirect checks, verifies SHA-256 and installs atomically.
- Bundled assets (see Entry points) are checked before the network; corrupt bundled assets throw
  `TinyAsrException.CorruptAsset` rather than silently falling back.
- `delete`/`deletePack` return whether any file was removed; `clearAll` removes
  all known asset files and `.tmp/`.
- `networkAllowed=false` and missing asset → `TinyAsrException.ModelMissing`.
- Insufficient free space (< gzip + raw + 8 MiB) → `TinyAsrException.InsufficientStorage`.

## Configuration

```kotlin
data class TinyAsrConfig(
    val language: Language = Language.AUTO,
    val packId: String? = null,
    val beamWidth: Int = 0,             // 0 = upstream default 4; 1 = greedy
    val lowCpuMode: Boolean = false,
    val paragraphing: Boolean = true,   // needs tinypar
    val threads: Threading = Threading.Auto,
    val modelDirectory: File? = null,   // default filesDir/models
    val downloadBaseUrl: String? = null,
    val contextHints: ContextHints = ContextHints(),
    val networkAllowed: Boolean = true,
    val audioConfig: AudioConfig = AudioConfig(),
)

sealed interface Threading { data object Auto : Threading; data class Fixed(val threads: Int) : Threading }

data class ContextHints(
    val title: String? = null, val description: String? = null, val caption: String? = null,
    val phrases: List<String> = emptyList(), val boost: Float = 0f, // <= 0 uses upstream default 1.5
)

data class AudioConfig(
    val sampleRate: Int = 16_000, val channel: Int = 1,
    val chunkMillis: Int = 20, val audioSource: AudioSource = AudioSource.AUTO,
)
enum class AudioSource { AUTO, VOICE_RECOGNITION, MIC }

data class TranscribeOptions(
    val language: Language? = null, val beamWidth: Int? = null,
    val contextHints: ContextHints? = null, val paragraphing: Boolean? = null,
)
data class ListeningOptions(
    val language: Language? = null, val beamWidth: Int? = null, val lowCpuMode: Boolean? = null,
    val audioConfig: AudioConfig? = null, val contextHints: ContextHints? = null,
    val stopOnSilence: Boolean = false, // reserved; currently unused
)
```

`TinyAsrConfigBuilder` mirrors the config fields for the `create(context) { }`
DSL.

Hints: non-empty `phrases` take precedence and use upstream
`set_context_phrases`; otherwise non-empty title (weight 2.0), caption (1.3),
description (1.0) use `set_context`.

## Languages and catalog

```kotlin
@JvmInline value class Language private constructor(val code: String) {
    companion object {
        val AUTO, ENGLISH, PERSIAN, ARABIC, CHINESE, JAPANESE, GERMAN, FRENCH, HINDI,
            RUSSIAN, SPANISH, KOREAN, TURKISH, HEBREW, BENGALI, URDU: Language
        fun of(code: String): Language
        fun catalog(): List<LanguageInfo>
    }
}
```

`Language` is extensible (not an enum). `Language.of` trims the code; validation
happens at resolve time (`TinyAsrException.UnsupportedLanguage`). `Language.catalog()`
returns the 94 canonical entries from the embedded catalog resource.

`TinyAsrCatalog` (from `engine.catalog` / `modelManager.catalog` /
`createModelManager`):

- `upstream: UpstreamInfo` (repo, revision, HF repo/revision, downloadBase, license)
- `packs: List<ModelPack>` (38), `pack(id)`, `packsById`
- `allLanguageEntries: List<LanguageInfo>` (100), `languages` (94 canonical),
  `languagesOf(packId)`, `findLanguage(code)`, `resolve(code, packId = null)`
- `assets: Map<String, AssetDescriptor>` (41), `asset(id)`
- `components: Components` (`vad`, `tinylid`, `tinypar`, `lid: LidCatalogInfo`)

`LanguageInfo`: `code`, `bcp47`, `baseCode`, `script`, `displayName`,
`nativeName`, `packId`, `defaultForBase`, `hasOwnCharacters`, `units`
(`WordUnits.WORD/CHAR/KHMER`), `ends`, `fullStop`, and `language: Language`.

`LidCatalogInfo`: `version`, `nMels`, `dModel`, `heads`, `layers`, `classes` (79),
`languages`, `toAsr` map, `asrSupported` (74), `asrUnsupported` (`ca`, `ne`,
`sw`, `tl`).

## Results and events

```kotlin
data class TranscriptionWord(val text: String, val startSeconds: Float, val endSeconds: Float, val join: Boolean)
data class TranscriptionSegment(val words: List<TranscriptionWord>, val text: String)
data class TranscriptionResult(
    val text: String, val words: List<TranscriptionWord>, val segments: List<TranscriptionSegment>,
    val language: LanguageInfo, val durationSeconds: Float, val detectedLanguageConfidence: Float?,
)
data class TranscriptionProgress(val fraction: Float, val positionSeconds: Float, val durationSeconds: Float)
```

Text assembly: words are concatenated; a space is inserted before a word when
`join=false` and neither side already has whitespace; newline words (`"\n"`,
`"\n\n"` from tinypar) are appended directly.

```kotlin
sealed interface PrepareProgress {
    data class Downloading(val assetId: String, val bytesDownloaded: Long, val totalBytes: Long, val fraction: Float) : PrepareProgress
    data class Loading(val language: LanguageInfo?) : PrepareProgress
    data class Ready(val language: LanguageInfo?) : PrepareProgress
}

sealed interface AsrEvent {
    data class LanguageDetected(val language: LanguageInfo, val confidence: Float) : AsrEvent
    data class ModelPreparing(val language: LanguageInfo, val progress: PrepareProgress? = null) : AsrEvent
    data class Partial(val open: List<TranscriptionWord>, val tail: List<TranscriptionWord>,
                       val openText: String, val tailText: String, val text: String) : AsrEvent
    data class Commit(val words: List<TranscriptionWord>, val text: String) : AsrEvent
    data class Replace(val words: List<TranscriptionWord>, val text: String) : AsrEvent
    data class EndOfTurn(val atSeconds: Float, val probability: Float) : AsrEvent
    data class Completed(val result: TranscriptionResult) : AsrEvent
    data class Error(val error: TinyAsrException) : AsrEvent
}
```

- `Partial.text` = open text + tail words with spacing/join rules; `Commit.text`
  = all committed words so far; `Replace.text` = all committed replaced (tinypar
  paragraphs at finish).
- `ModelPreparing`: explicit and AUTO sessions emit at least `Ready(language)`
  (`send`, guaranteed); download progress events are emitted best-effort with
  `trySend` and may be coalesced/dropped if the 64-item event buffer is full.
- AUTO order: `LanguageDetected` → `ModelPreparing` → speech events → `Completed`
  (or `Error`).
- `Completed` is emitted once on `stop()`/end-of-capture; `Error` is followed by
  flow completion (no `Completed`) and is sent even under cancellation
  (`NonCancellable`), but requires a collector to drain the bounded channel.
  `cancel()` discards buffered events and closes the flow without events.

## Adaptive switching, model resolution and power

```kotlin
interface TinyAsr {
    val currentLanguage: Language
    suspend fun switchLanguage(language: Language, packId: String? = null, onProgress: (PrepareProgress) -> Unit = {}): LanguageInfo?
    suspend fun unload()
}
interface ListeningSession {
    suspend fun switchLanguage(language: Language, packId: String? = null, onProgress: (PrepareProgress) -> Unit = {}): LanguageInfo?
}
interface ModelManager {
    fun resolve(language: Language, packId: String? = null): ModelResolution
}
```

- **Language resolution** (explicit language, no `packId`): the catalog candidates supporting the code
  are checked against installed packs (and `modelFiles` overrides). Exactly one available → it is used
  even if it is not the canonical pack. More than one → `TinyAsrException.AmbiguousModel(code,
  candidates)` with `candidates: List<ModelCandidate(packId, languageCode, displayName)>` unless
  `ambiguityPolicy = AmbiguityPolicy.PreferDefault` (uses the canonical default) or a `packId` is set
  (config, `TranscribeOptions.packId`, `ListeningOptions.packId`, `switchLanguage(packId=…)`). None →
  the canonical default is resolved and prepared/downloaded normally; offline failure is
  `TinyAsrException.ModelMissing`. AUTO-detected languages prefer a unique installed pack, otherwise the
  canonical default (never throws ambiguity); the chosen pack is visible as `result.language.packId`.
- **`switchLanguage` (engine)**: with no live session, resolves/prepares/downloads the new language
  under the engine lock, updates `currentLanguage`/`preparedLanguage` and subsequent calls default to
  it; `Language.AUTO` prepares TinyLID and returns `null`. With an active live session it delegates to
  `ListeningSession.switchLanguage` (explicit targets only; switching a live session to AUTO throws
  `InvalidInput` — stop and start a new session).
- **`ListeningSession.switchLanguage`**: flushes the current native session (final `Commit`/`Replace`),
  frees its handle, loads the new model if needed (emitting `ModelPreparing`; audio keeps flowing into
  the bounded capture channel), starts a new native session for the new language, updates
  `language` StateFlow and emits `AsrEvent.LanguageChanged(language)`. Validation errors (unsupported
  language, ambiguous model, AUTO) are thrown to the caller and leave the current session running. If
  model download/load fails after teardown, the previous session is restored and the exception is
  thrown; committed words across languages are kept in the final `TranscriptionResult` (whose
  `language` is the final session language).
- **`unload()`**: frees the loaded ASR/LID native handles (engine stays open); the next prepare,
  transcribe or live session reloads/installs as needed. Throws `Busy` while a live session is active.
- **`ModelManager.resolve(language, packId?)`** returns `ModelResolution`: `Ready(language, pack,
  installed)`, `Bundled(language, pack)`, `NeedsDownload(language, pack, gzipBytes)`,
  `Ambiguous(languageCode, installed)`, `Unsupported(languageCode)`, or `Auto(lidInstalled,
  vadInstalled, lidGzipBytes)`.
- **Power**: `PowerMode.Automatic` (default; Android battery saver ⇒ LowPower), `Balanced`,
  `LowPower` (1 worker thread, `lowCpuMode = true`, greedy beam when beam is default). Configure via
  `TinyAsrConfig.powerMode` (or `powerMode = …` in the builder).
- **Accuracy/speed**: `RecognitionMode.Fast` (beam 1 + low-CPU live), `Balanced` (upstream
  default beam 4), `Accurate` (beam 8 full-context). There is no separate fast/accurate weight file
  upstream; an explicit `beamWidth` wins over the preset and `PowerMode.LowPower` forces greedy when
  `beamWidth` is default.
- **`AsrEvent.LanguageChanged(language)`** is emitted after a successful live switch.

## Errors

`sealed class TinyAsrException(message, cause) : Exception`, each with
`abstract val code: String`:

| Class | Fields | Code |
| --- | --- | --- |
| `NativeLoad` | message, cause | `NATIVE_LOAD` |
| `UnsupportedAbi` | `abis` | `UNSUPPORTED_ABI` |
| `UnsupportedLanguage` | `languageCode` | `UNSUPPORTED_LANGUAGE` |
| `AmbiguousModel` | `languageCode`, `candidates` | `AMBIGUOUS_MODEL` |
| `UnsupportedDetectedLanguage` | `detectedCode`, `confidence` | `UNSUPPORTED_DETECTED_LANGUAGE` |
| `NoSpeechDetected` | — | `NO_SPEECH` |
| `ModelMissing` | `assetId` | `MODEL_MISSING` |
| `ModelDownload` | `assetId`, message, cause | `MODEL_DOWNLOAD` |
| `CorruptAsset` | `assetId`, `reason` | `CORRUPT_ASSET` |
| `ModelIncompatible` | `reason` | `MODEL_INCOMPATIBLE` |
| `AudioDecode` | message, cause | `AUDIO_DECODE` |
| `InvalidInput` | message | `INVALID_INPUT` |
| `PermissionRequired` | `permission` (default `"android.permission.RECORD_AUDIO"`) | `PERMISSION_REQUIRED` |
| `InsufficientStorage` | `requiredBytes`, `availableBytes` | `INSUFFICIENT_STORAGE` |
| `Inference` | message | `INFERENCE` |
| `EngineClosed` | — | `ENGINE_CLOSED` |
| `Busy` | `operation` | `BUSY` |

Cancellation is `kotlinx.coroutines.CancellationException` (never wrapped).
User callbacks passed to download/transcribe progress that throw are isolated
for shared downloads (they cannot break other waiters).

## Threading and lifecycle rules

- One `NativeWorker` thread owns all native handles of an engine. `prepare`,
  `transcribe` and model loading are serialized on the worker and an operation
  lock; only one live session may exist at a time.
- Exclusivity: `prepare()` throws `Busy` while a live session is active;
  `transcribe()` throws `Busy` while live; `startListening()` throws `Busy` while
  a live session, preparation, or file transcription is in progress.
  `prepare()`/`transcribe()` serialize with each other via an operation lock; a
  model-load mutex serializes `ensureLoaded`/`ensureLidLoaded`.
- Language switching via `transcribe(options.language = …)` loads the new pack
  and frees the old model handle after the new one loads; live sessions keep
  their language fixed (start a new session to change it).
- `close()` cancels the live session and active jobs. If no jobs are active it
  frees models/LID and shuts the worker down synchronously; otherwise a daemon
  cleanup thread joins the cancelled jobs (their finalizers free session/file
  handles on the worker), then frees models/LID and shuts the worker down — this
  avoids deadlocking a Main-confined caller while keeping handle lifetime safe.
  It is safe to call multiple times.

## Minimal examples

```kotlin
// Auto language, file
val asr = TinyAsr.create(context) { language = Language.AUTO }
try {
    asr.prepare { /* PrepareProgress */ }
    val r = asr.transcribe(uri) { p -> /* TranscriptionProgress */ }
    println("${r.language.displayName}: ${r.text}")
} finally { asr.close() }

// Explicit Persian, live
val asr = TinyAsr.create(context) { language = Language.PERSIAN }
val session = asr.startListening()
session.events.collect { e ->
    when (e) {
        is AsrEvent.Partial -> render(e.text)
        is AsrEvent.Completed -> render(e.result.text)
        is AsrEvent.Error -> show(e.error)
        else -> Unit
    }
}
```
