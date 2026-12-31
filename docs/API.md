# Public API Reference (`com.tinyasr.android`)

Everything else is `internal`. The library wraps the TinyASR engine; **the app supplies local model files** through `ModelSource` (no downloads/storage in the library).

## Entry point and configuration

```kotlin
val asr = TinyAsr.create(
    context,
    TinyAsrConfig(
        language = Language.PERSIAN,          // or Language.AUTO
        modelSource = myModelSource,          // app-owned local files / downloads
        // optional tuning:
        beamWidth = 0,                        // 0 = upstream default (4), 1 = greedy
        lowCpuMode = false,
        paragraphing = true,                  // load tinypar when provided
        recognitionMode = RecognitionMode.Balanced, // Fast / Balanced / Accurate
        threads = Threading.Auto,             // or Threading.Fixed(n)
        powerMode = PowerMode.Automatic,      // Automatic/Balanced/LowPower
        contextHints = ContextHints(title = "Chat", phrases = listOf("TinyASR")),
        audioConfig = AudioConfig(),          // 16 kHz mono capture defaults
        models = null,                        // optional direct ModelFiles for initial language
    ),
)
```

`ModelSource` and `ModelFiles` are the only model boundary:

```kotlin
interface ModelSource {
    /** Return already-local files for an explicit language, or detector+vad for Language.AUTO. */
    suspend fun resolve(language: Language): ModelFiles?
}
data class ModelFiles(
    val packId: String,
    val vad: File,
    val asr: File? = null,          // null only for an AUTO (TinyLID) request
    val paragraph: File? = null,    // tinypar.tpar when paragraphing is desired
    val detector: File? = null,     // tinylid.bin for Language.AUTO
)
```

The library contains no HTTP client, downloader, model storage or `INTERNET` permission; resolving/downloading/installing/verifying models is the host app's responsibility (see the sample `DefaultModelRepository`). `tests` may provide files directly via `TinyAsrConfig.models`.

## `TinyAsr`

```kotlin
interface TinyAsr : Closeable {
    val catalog: TinyAsrCatalog          // static language/model metadata (no I/O)
    val config: TinyAsrConfig
    val isPrepared: Boolean
    val preparedLanguage: LanguageInfo?   // null for AUTO
    val currentLanguage: Language

    suspend fun prepare(onProgress: (PrepareProgress) -> Unit = {})
    suspend fun switchLanguage(language: Language, onProgress: (PrepareProgress) -> Unit = {}): LanguageInfo?
    suspend fun unload()
    suspend fun transcribe(uri: Uri, options: TranscribeOptions = TranscribeOptions(), onProgress: (TranscriptionProgress) -> Unit = {}): TranscriptionResult
    suspend fun transcribe(file: File, options: TranscribeOptions = TranscribeOptions(), onProgress: (TranscriptionProgress) -> Unit = {}): TranscriptionResult
    suspend fun transcribe(input: InputStream, options: TranscribeOptions = TranscribeOptions(), onProgress: (TranscriptionProgress) -> Unit = {}): TranscriptionResult
    fun startListening(options: ListeningOptions = ListeningOptions()): ListeningSession
    override fun close()
}
```

- `PrepareProgress`: `Loading(language: LanguageInfo?)`, `Ready(language: LanguageInfo?)`.
- `TranscribeOptions`: `language?`, `beamWidth?`, `contextHints?`, `paragraphing?`.
- `ListeningOptions`: `language?`, `beamWidth?`, `lowCpuMode?`, `audioConfig?`, `contextHints?`, `stopOnSilence` (reserved).
- `RecognitionMode`: `Fast` (beam 1 + low CPU live), `Balanced` (default beam 4), `Accurate` (beam 8 full-context). Explicit `beamWidth` overrides the preset.
- `PowerMode.LowPower` (or `Automatic` when Android battery saver is on): 1 worker thread, low-CPU live decoding, greedy default beam.
- `switchLanguage`: asks `modelSource` (or `config.models` for the initial language) for the target language, loads/switches native models, verifies the model supports the language and marks prepared; `Language.AUTO` loads TinyLID. Live sessions delegate the switch to `ListeningSession.switchLanguage` (explicit targets only).
- `unload()` frees native models/LID without closing the engine; next call reloads.
- `startListening` validates permission/options synchronously (unsupported language codes throw `UnsupportedLanguage` immediately) and runs the pipeline asynchronously.

## `ListeningSession`

```kotlin
interface ListeningSession : Closeable {
    val events: Flow<AsrEvent>
    val language: StateFlow<LanguageInfo?>
    suspend fun stop()                    // flush + Completed, completes the flow
    suspend fun switchLanguage(language: Language, onProgress: (PrepareProgress) -> Unit = {}): LanguageInfo?
    fun cancel()                          // immediate cancel, idempotent
}
```

`AsrEvent`: `Partial`, `Commit`, `Replace`, `EndOfTurn`, `LanguageDetected`, `ModelPreparing`, `LanguageChanged`, `Completed`, `Error`.

Extensions:
- `TinyAsr.transcribe(uri|file|inputStream, language, onProgress)`
- `TinyAsr.startListening(language)`
- `ListeningSession.awaitResult { partialText -> }`
- `TinyAsr.create(context, language, modelSource)`
- `loadTinyAsrCatalog()` and `Language.catalog()` (static metadata)

## Results and catalog metadata

- `TranscriptionResult(text, words, segments, language: LanguageInfo, durationSeconds, detectedLanguageConfidence?)`
- `Language`: extensible `@JvmInline value class` with `AUTO`, `ENGLISH`, `PERSIAN`, … and `Language.of(code)`.
- Catalog types (`TinyAsrCatalog`, `ModelPack`, `LanguageInfo`, `ComponentAsset`, `LidCatalogInfo`) describe the verified 38 packs / 94 language codes / 73 base languages. These are static metadata; downloading is documented in `docs/MODELS.md`.

## Errors

Sealed `TinyAsrException` with `code`: `NativeLoad`, `UnsupportedAbi`, `UnsupportedLanguage`, `UnsupportedDetectedLanguage`, `NoSpeechDetected`, `ModelMissing`, `ModelIncompatible`, `AudioDecode`, `InvalidInput`, `PermissionRequired`, `Inference`, `EngineClosed`, `Busy`. Cancellation is `CancellationException`.

Model download/storage errors live in the app (`ModelRepositoryException`: `InvalidInput`, `InsufficientStorage`, `ModelMissing`, `Download`, `CorruptAsset`).

## Sample app API wiring

The sample implements `ModelSource` via `RepositoryModelSource(DefaultModelRepository)` and maps UI settings in `domain/RecognitionSettings`:
`Fast → beam 1 + low CPU`, `Balanced → engine default 4`, `Accurate → beam 8`, explicit beam overrides; `paragraphing` → `TranscribeOptions`; `threads` → `TinyAsrConfig` (rebuilt lazily). See `docs/ARCHITECTURE.md`.
