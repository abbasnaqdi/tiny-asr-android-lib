# Public Kotlin API Design

> **Implementation note:** this document is the pre-implementation design record.
> The implemented public API is documented in [`docs/API.md`](API.md) and differs in these details:
> `Language` has a private constructor (use `Language.of`); `Threading.Auto` (not `AUTO`);
> `preparedLanguage: LanguageInfo?`; `TinyAsr.modelManager`; `ModelPack.gzipBytes/rawBytes`;
> `LanguageInfo.ends/fullStop`; `PrepareProgress.Loading/Ready` take nullable `LanguageInfo?`;
> `DownloadPhase` has no `FAILED`; `TinyAsrCatalog.lid` (not `lidLanguages()`); unsupported language
> and concurrent access throw `TinyAsrException.*` subclasses (e.g. `Busy`); the audio-capture seam
> is internal; live pause/resume is unsupported. Exception names in this design use an `*Exception`
> shorthand for `TinyAsrException.<Name>`.


Package: `com.tinyasr.android`. Status: Phase 3 design; final signatures verified in
`docs/API.md` after implementation.

## 1. Goals

- Basic task in a few lines: create → prepare → transcribe (file) or startListening (live).
- No Rust/JNI/model format/audio preprocessing concepts in the public surface.
- Strong types for languages, results, events and errors; extensible language catalog; suspend +
  Flow; predictable `Closeable` lifecycle; advanced knobs optional and documented.

## 2. Entry point

```kotlin
val config = TinyAsrConfig(
    language = Language.AUTO,                // default: Language.AUTO
    // advanced (all optional):
    beamWidth = 4,                           // 0 = upstream default (4), 1 = greedy
    lowCpuMode = false,                      // upstream low_cpu live option
    paragraphing = true,                     // use tinypar when available (auto-downloaded)
    recognitionMode = RecognitionMode.Balanced, // Fast (beam 1 + low CPU) / Balanced (beam 4) / Accurate (beam 8)
    threads = Threading.Auto,                // Auto = big cores, or Fixed(n)
    modelDirectory = null,                   // default: context.filesDir/models
    downloadBaseUrl = null,                  // tests/mirrors; default catalog HF pinned URL
    contextHints = ContextHints(),           // title / description / caption / phrases, boost
    networkAllowed = true,                   // false = offline only (throw ModelMissing if absent)
    audioConfig = AudioConfig(),             // live capture: sample rate 16k, source auto, chunk 20ms
)
val asr = TinyAsr.create(context.applicationContext, config)
```

`TinyAsr` interface:

```kotlin
interface TinyAsr : Closeable {
    val config: TinyAsrConfig
    val catalog: TinyAsrCatalog                 // complete, immutable model/language catalog
    val modelManager: ModelManager              // catalog + local model storage/downloads

    suspend fun prepare(onProgress: (PrepareProgress) -> Unit = {})   // resolve+download+load
    val isPrepared: Boolean
    val preparedLanguage: ResolvedLanguage?     // null for AUTO before detection? (last resolved)

    suspend fun transcribe(
        uri: Uri,
        options: TranscribeOptions = TranscribeOptions(),
        onProgress: (TranscriptionProgress) -> Unit = {},
    ): TranscriptionResult

    suspend fun transcribe(
        file: File,
        options: TranscribeOptions = TranscribeOptions(),
        onProgress: (TranscriptionProgress) -> Unit = {},
    ): TranscriptionResult

    suspend fun transcribe(
        input: InputStream,
        options: TranscribeOptions = TranscribeOptions(),
        onProgress: (TranscriptionProgress) -> Unit = {},
    ): TranscriptionResult

    fun startListening(options: ListeningOptions = ListeningOptions()): ListeningSession

    override fun close()
}
```

`Uri` overload is in an Android-specific source set (`androidMain` concept: same module, uses
`android.net.Uri`); `File` and `InputStream` overloads are JVM-friendly and shared by tests.

### 2.1 Language

```kotlin
@JvmInline
value class Language(val code: String) {
    companion object {
        val AUTO = Language("auto")
        val ENGLISH = Language("en")
        val PERSIAN = Language("fa")
        val ARABIC = Language("ar")
        val CHINESE = Language("zh-Hans")
        val JAPANESE = Language("ja")
        val GERMAN = Language("de")
        val FRENCH = Language("fr")
        val HINDI = Language("hi")
        val RUSSIAN = Language("ru")
        val SPANISH = Language("es")
        // ... constants are convenience only; the full set is catalog-driven:
        fun of(code: String): Language = Language(code.trim())
        fun catalog(): List<LanguageInfo>  // requires no Context (embedded catalog resource)
    }
}
```

`Language.of("uz-Cyrl")`, `Language.of("sr-latn")`, `Language.of("fa")` all work. Unknown codes
fail at prepare/transcribe with `TinyAsrException.UnsupportedLanguage`. Resolution normalizes
case/underscores and base codes (first variant in model order). Pack override:
`TinyAsrConfig.packId: String?` (advanced; e.g. `"en-fa"` with language `"en"`).

`LanguageInfo`:

```kotlin
data class LanguageInfo(
    val code: String,            // upstream model code, e.g. "sr_latn"
    val bcp47: String,           // e.g. "sr-Latn"
    val baseCode: String,        // e.g. "sr"
    val script: String,          // ISO 15924, e.g. "Latn"
    val displayName: String,     // English, e.g. "Serbian (Latin)"
    val nativeName: String,      // e.g. "Srpski (latinica)"
    val packId: String,          // e.g. "bg-sr-hr-bs-sl-mk"
    val defaultForBase: Boolean,
    val units: WordUnits,        // WORD / CHAR / KHMER
    val fullStop: String,
    val sentenceEnds: String,
    val hasOwnCharacters: Boolean,
)
val LanguageInfo.language: Language get() = Language(code)
```

### 2.2 Catalog & model manager

```kotlin
class TinyAsrCatalog internal constructor(...) {
    val upstream: UpstreamInfo
    val packs: List<ModelPack>
    val languages: List<LanguageInfo>
    val components: Components                     // vad, tinylid, tinypar descriptors
    fun findLanguage(code: String): LanguageInfo?
    fun resolve(code: String): ResolvedLanguage?   // includes canonical pack
    fun languagesOf(packId: String): List<LanguageInfo>
    fun lidLanguages(): LidCatalogInfo
}

data class ModelPack(
    val id: String, val file: String, val downloadFile: String,
    val format: String, val architecture: String, val chunkMs: Int,
    val languages: List<String>, val downloadBytes: Long, val rawBytes: Long,
    val sha256Gz: String, val sha256Raw: String, val vadOn: Float, val vadOff: Float,
)

data class InstalledAsset(val assetId: String, val path: String, val bytes: Long, val sha256: String)

interface ModelManager {
    val catalog: TinyAsrCatalog
    val modelDirectory: File
    fun installed(assetId: String): InstalledAsset?
    fun installedPacks(): List<String>
    fun cacheSizeBytes(): Long
    suspend fun ensurePack(packId: String, onProgress: (DownloadProgress) -> Unit = {}): InstalledAsset
    suspend fun ensureComponent(componentId: String, onProgress: (DownloadProgress) -> Unit = {}): InstalledAsset
    suspend fun installFromFile(assetId: String, source: File): InstalledAsset
    suspend fun installFromStream(assetId: String, input: InputStream): InstalledAsset
    suspend fun installFromAssets(assetPath: String): InstalledAsset  // android main
    fun delete(assetId: String): Boolean
    fun deletePack(packId: String): Boolean
    fun clearAll(): Boolean
}
// TinyAsr.modelManager: ModelManager  (or TinyAsr.createModelManager(context, config))
```

`DownloadProgress(assetId, bytesDownloaded, totalBytes, fraction, phase: DownloadPhase)`
(`CONNECTING`, `DOWNLOADING`, `VERIFYING`, `INSTALLING`, `DONE`, `FAILED`?), `PrepareProgress`
(phase: RESOLVING/DOWNLOADING/LOADING/READY, assetIds, download progress, fraction):
simplify with:

```kotlin
sealed interface PrepareProgress {
    data class Downloading(val assetId: String, val downloaded: Long, val total: Long, val fraction: Float) : PrepareProgress
    data class Loading(val language: LanguageInfo) : PrepareProgress
    data class Ready(val language: LanguageInfo) : PrepareProgress
    data class DetectingLanguage(val speechSeconds: Float) : PrepareProgress
}
```

### 2.3 Results

```kotlin
data class TranscriptionWord(
    val text: String,
    val startSeconds: Float,
    val endSeconds: Float,
    val join: Boolean,            // write without space before it (CJK/Khmer units)
)

data class TranscriptionSegment( // one fully decoded piece (sentence/piece) with times
    val words: List<TranscriptionWord>,
    val text: String,
)
data class TranscriptionResult(
    val text: String,
    val words: List<TranscriptionWord>,
    val segments: List<TranscriptionSegment>,
    val language: LanguageInfo,          // actual language used (after LID for AUTO)
    val durationSeconds: Float,          // decoded audio duration
    val detectedLanguageConfidence: Float?, // non-null when AUTO detected it
)
```

Text assembly rule: for each word: if text is non-empty and `!word.join` and last char is not
whitespace and word is not `"\n"`/`"\n\n"` → append `' '`; then append `word.text`.
Newline words (`"\n"`, `"\n\n"` from tinypar) are appended directly.

### 2.4 Events and live session

```kotlin
sealed interface AsrEvent {
    data class LanguageDetected(val language: LanguageInfo, val confidence: Float) : AsrEvent
    data class ModelPreparing(val language: LanguageInfo, val progress: PrepareProgress?) : AsrEvent
    data class Partial(
        val open: List<TranscriptionWord>, val tail: List<TranscriptionWord>,
        val openText: String, val tailText: String, val text: String,
    ) : AsrEvent
    data class Commit(val words: List<TranscriptionWord>, val text: String) : AsrEvent
    data class Replace(val words: List<TranscriptionWord>, val text: String) : AsrEvent
    data class EndOfTurn(val atSeconds: Float, val probability: Float) : AsrEvent
    data class Completed(val result: TranscriptionResult) : AsrEvent
    data class Error(val error: TinyAsrException) : AsrEvent
}

interface ListeningSession : Closeable {
    val events: Flow<AsrEvent>      // single consumer; completes after stop()/error; cancelled on cancel()
    val language: StateFlow<LanguageInfo?>   // resolved language once known
    suspend fun stop()              // graceful end: finish stream, emit Completed
    fun cancel()                    // immediate stop, free resources, cancel flow
    override fun close()            // = cancel()
}
```

`Partial.openText`/`tailText`/`text` are concatenations (open + tail) with the same spacing rule;
`Partial.text` = openText + (space between if needed) + tailText using join flags.
`Commit`: incremental finalized words, `text` = full committed text so far (with tinypar newlines
when present). `Replace`: full committed text replaced (paragraph formatting at finish).
`Completed.result`: final text (replace if emitted, else commits + final), all words, language,
duration, segments = committed chunks.

Order guarantees: `LanguageDetected` (AUTO) once before speech events; `ModelPreparing` events
only if download/load needed after detection; `Partial` may repeat only on change; `Commit`
monotonic; `Replace` replaces all previous commits; `EndOfTurn` diagnostics interleaved;
`Completed` exactly once on stop; `Error` then completion on failure.

### 2.5 Options

```kotlin
data class TranscribeOptions(
    val language: Language? = null,          // overrides config language for this call
    val beamWidth: Int? = null,
    val contextHints: ContextHints? = null,
    val paragraphing: Boolean? = null,
)
data class ListeningOptions(
    val language: Language? = null,
    val beamWidth: Int? = null,
    val lowCpuMode: Boolean? = null,
    val audioConfig: AudioConfig? = null,
    val contextHints: ContextHints? = null,
    val stopOnSilence: Boolean = false,      // reserved: upstream end-of-turn does not auto-stop
)
data class ContextHints(
    val title: String? = null,
    val description: String? = null,
    val caption: String? = null,
    val phrases: List<String> = emptyList(),
    val boost: Float = 0f,                   // <=0 uses upstream default 1.5
)
data class AudioConfig(
    val sampleRate: Int = 16_000,            // capture requests 16 kHz; non-16k resampled by native
    val channel: Int = 1,                    // mono only
    val chunkMillis: Int = 20,
    val audioSource: AudioSource = AudioSource.AUTO,  // AUTO, VOICE_RECOGNITION, MIC
)
```

### 2.6 Threading config

```kotlin
sealed interface Threading {
    data object Auto : Threading          // pin worker to big cores; threads = big core count (≥1)
    data class Fixed(val threads: Int) : Threading  // 1..cpuCount (clamped, validated ≥1)
}
```

### 2.7 Errors

```kotlin
sealed class TinyAsrException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class NativeLoad(message: String, cause: Throwable?) : TinyAsrException(message, cause)
    class UnsupportedAbi(val abis: List<String>) : TinyAsrException(...)
    class UnsupportedLanguage(val code: String) : TinyAsrException(...)
    class UnsupportedDetectedLanguage(val detectedCode: String, val confidence: Float) : TinyAsrException(...)
    class NoSpeechDetected : TinyAsrException(...)
    class ModelMissing(val assetId: String) : TinyAsrException(...)
    class ModelDownload(val assetId: String, message: String, cause: Throwable? = null) : TinyAsrException(...)
    class CorruptAsset(val assetId: String, val reason: String) : TinyAsrException(...)
    class ModelIncompatible(val reason: String) : TinyAsrException(...)
    class AudioDecode(message: String, cause: Throwable? = null) : TinyAsrException(...)
    class InvalidInput(message: String) : TinyAsrException(...)
    class PermissionRequired(val permission: String) : TinyAsrException(...)
    class InsufficientStorage(val requiredBytes: Long, val availableBytes: Long) : TinyAsrException(...)
    class Inference(message: String) : TinyAsrException(...)
    class EngineClosed : TinyAsrException(...)
    class Busy(val operation: String) : TinyAsrException(...)
}
```

All subclasses expose `code: String` stable identifiers (`NATIVE_LOAD`, `UNSUPPORTED_ABI`, …).

### 2.8 Behavior contract table

| Operation | Preconditions | Success | Failure |
| --- | --- | --- | --- |
| `create(context, config)` | native lib loadable for ABI; catalog resource present | engine CREATED | `NativeLoad`/`UnsupportedAbi` (lazy load can be deferred to first native use, but `create` validates catalog/config; explicit `loadNative()` on first prepare/start) |
| `prepare()` | not closed; if explicit: pack+vad(+tinypar) installable; if AUTO: tinylid+vad | READY, model/LID loaded, progress Ready | typed errors; stays CREATED/previous state |
| `transcribe(...)` | not closed; not actively listening? (serialized on worker; allowed) | result | typed errors; cancellation propagates |
| `startListening()` | not closed; RECORD_AUDIO granted; prepared or auto-prepared lazily | session | `PermissionRequired`, `Busy` if another session active |
| `stop()` | session active | final Completed, flow completes | Error event if finish fails |
| `close()` | any | idempotent, frees native, cancels sessions | — |
| `ModelManager` | directory writable | atomic install | typed errors |

## 3. Basic usage examples (documented before implementation)

```kotlin
// 1. Minimal, explicit language
val asr = TinyAsr.create(context, Language.PERSIAN)
asr.prepare()
val result = asr.transcribe(audioUri)
println(result.text)
asr.close()

// 2. Automatic language identification
val asr = TinyAsr.create(context, Language.AUTO)
asr.prepare { progress -> /* download progress */ }
val result = asr.transcribe(audioUri)
println("${result.language.displayName}: ${result.text}")

// 3. Live microphone
val asr = TinyAsr.create(context, Language.AUTO)
val session = asr.startListening()
session.events.collect { event ->
    when (event) {
        is AsrEvent.Partial -> render(event.text)
        is AsrEvent.Commit -> renderCommitted(event.text)
        is AsrEvent.Completed -> final(event.result.text)
        is AsrEvent.Error -> show(event.error)
        else -> Unit
    }
}
// elsewhere: session.stop()

// 4. Any catalog language dynamically
val code = Language.catalog().first { it.baseCode == "uz" && it.script == "Cyrl" }.code
val asr = TinyAsr.create(context, TinyAsrConfig(language = Language.of(code)))
```


## Final API shape (post-implementation adjustment)

The public creation API uses the immutable `TinyAsrConfig` data class with named arguments and
defaults as the single configuration surface (`TinyAsr.create(context, config)`), plus
`TinyAsr.create(context, language)` for the common explicit-language case. Nested DSL scopes and
mutable builders from early drafts were removed: they added indirection and duplicate field names
without making the common case shorter. Model file overrides are a plain
`modelFiles: Map<String, File>`. `RecognitionMode` maps to full-context beam width and low-CPU live
decoding (upstream ships one weight set per pack, not separate fast/accurate models).
