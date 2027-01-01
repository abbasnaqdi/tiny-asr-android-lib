# Public API Reference (`com.tinyasr.android`)

Everything else is `internal`. The library wraps the TinyASR speech engine and the optional TinyTranslate
translation engine; **the app supplies local model files** through `ModelSource`/`TranslateModelSource` (no
downloads/storage/network in the library).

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
    /** Wait for a cancelled/stopping live session to finish native teardown before unloading/switching/reloading models. */
    suspend fun awaitLiveSessionClosed() {}
    override fun close()
}
```

- `PrepareProgress`: `Loading(language: LanguageInfo?)`, `Ready(language: LanguageInfo?)`.
- `TranscribeOptions`: `language?`, `beamWidth?`, `contextHints?`, `paragraphing?`.
- `ListeningOptions`: `language?`, `beamWidth?`, `lowCpuMode?`, `paragraphing?` (per-call override of `TinyAsrConfig.paragraphing`), `audioConfig?`, `contextHints?`, `stopOnSilence` (reserved).
- `RecognitionMode`: `Fast` (beam 1 + low CPU live), `Balanced` (default beam 4), `Accurate` (beam 8 full-context). Explicit `beamWidth` overrides the preset.
- `PowerMode.LowPower` (or `Automatic` when Android battery saver is on): 1 worker thread, low-CPU live decoding, greedy default beam.
- `switchLanguage`: asks `modelSource` (or `config.models` for the initial language) for the target language, loads/switches native models, verifies the model supports the language and marks prepared; `Language.AUTO` loads TinyLID. Live sessions delegate the switch to `ListeningSession.switchLanguage` (explicit targets only).
- `unload()` frees native models/LID without closing the engine; next call reloads. It is serialized with model
  loading and rejects while a live session (including a cancelled one still tearing down) is active; callers
  should `cancel()` then `awaitLiveSessionClosed()` before unloading/switching/reloading.
- `startListening` validates permission/options synchronously (unsupported language codes, out-of-range
  `beamWidth`/audio config throw typed exceptions immediately) and runs the pipeline asynchronously. Live session
  cancellation keeps the engine busy until the pipeline job finishes releasing native session/resampler handles;
  `close()` joins all active jobs before freeing native models and closing the worker.
- `TranscribeOptions.beamWidth` / `ListeningOptions.beamWidth` are validated to `0..8`; `AudioConfig.sampleRate`
  must be in `8000..192000` and `chunkMillis` in `1..2000` (mono only).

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

## Optional translation (`TinyTranslate`, TinyTranslate engine)

Translation is an optional companion to `TinyAsr` in the same AAR/native library. It is engine-only: the app
downloads/unzips/verifies/stores five `.ttpack` files per directed pair (`core`, `source`, `sourceInput`,
`target`, `targetOutput`) and returns them as local `File`s.

```kotlin
val translator = TinyTranslate.create(
    context,
    TranslateConfig(
        sourceLanguage = Language.PERSIAN,
        targetLanguage = Language.ENGLISH,       // any of the 82 TinyTranslate catalog languages
        modelSource = myTranslateSource,         // app-owned local files/downloads
        // models = TranslateFiles(...)          // optional direct files for the initial pair
        threads = Threading.Auto,                // or Threading.Fixed(n)
    ),
)
translator.prepare()                             // or let translate() load lazily
val text = translator.translate("سلام دنیا")     // beam 4 default (highest quality)
val fast = translator.translate("سلام دنیا", TranslateOptions(beamWidth = 1))
translator.switchPair(Language.ENGLISH, Language.PERSIAN)
translator.unload()                              // free native translator, keep engine open
translator.close()
```

Boundaries and types:

```kotlin
data class TranslateFiles(
    val core: File, val source: File, val sourceInput: File,
    val target: File, val targetOutput: File,
)
interface TranslateModelSource {
    suspend fun resolve(source: Language, target: Language): TranslateFiles?
}
data class TranslateOptions(
    val beamWidth: Int = 4,          // 0/default 4, 1 greedy fastest, 2..8 beam
    val isHtml: Boolean = false,     // preserve/mask supported HTML tags for rich text hosts
    val ctrlMask: Int = 0,           // TinyTranslate control bits (gender/formality/plural/variant)
    val lengthPenalty: Float = 0.6f,
    val maxTokensPerChunk: Int = 0,  // 0 = automatic
)
data class TranslateConfig(
    val sourceLanguage: Language = Language.ENGLISH,
    val targetLanguage: Language = Language.PERSIAN,
    val modelSource: TranslateModelSource? = null,
    val models: TranslateFiles? = null,
    val threads: Threading = Threading.Auto,
)
interface TinyTranslate : Closeable {
    val catalog: TinyTranslateCatalog   // 82 languages / 247 assets / pinned revision + checksums
    val config: TranslateConfig
    val isPrepared: Boolean
    val preparedPair: TranslatePair?
    val currentSource: Language
    val currentTarget: Language
    suspend fun prepare()
    suspend fun switchPair(source: Language, target: Language)
    suspend fun unload()
    suspend fun translate(text: String, options: TranslateOptions = TranslateOptions()): String
    override fun close()
}
```

Catalog types: `TinyTranslateCatalog(upstream, core, languages: List<TranslateLanguageInfo>, assets: Map<String, AssetDescriptor>)`,
`TranslateLanguageInfo(code, aliases, bcp47, displayName, nativeName)`, `TranslatePair(source, target)`.
Asset ids are namespaced (`core`, `tt_<code>`, `tt_<code>_in`, `tt_<code>_out`) so they never collide with ASR
pack ids; `catalog.asset("fa")` also resolves aliases, `catalog.resolvePair(src, tgt)` returns null for
unsupported/equal pairs, and `catalog.assetsFor(src, tgt)` returns the five required `AssetDescriptor`s.
`loadTinyTranslateCatalog()` loads the embedded static catalog; `TranslateFiles` validation/missing paths
produce `TinyAsrException.ModelMissing`, malformed packs `ModelIncompatible`, option/language errors
`InvalidInput`/`UnsupportedLanguage`, closed engines `EngineClosed`, inference failures `Inference`.
Blank/whitespace-only input returns `""` without loading models. Default beam is **4** (TinyTranslate's best-quality batched
beam); set `beamWidth = 1` for fastest greedy decoding.

## Results and catalog metadata

- `TranscriptionResult(text, words, segments, language: LanguageInfo, durationSeconds, detectedLanguageConfidence?)`
- `Language`: extensible `@JvmInline value class` with `AUTO`, `ENGLISH`, `PERSIAN`, … and `Language.of(code)`.
- Catalog types (`TinyAsrCatalog`, `ModelPack`, `LanguageInfo`, `ComponentAsset`, `LidCatalogInfo`) describe the verified 38 packs / 94 language codes / 73 base languages. `TinyTranslateCatalog` describes 82 translation languages / 247 assets (core + 3 per language) pinned to TinyTranslate `7a5531c`. These are static metadata; downloading is documented in `docs/MODELS.md`.

## Errors

Sealed `TinyAsrException` with `code`: `NativeLoad`, `UnsupportedAbi`, `UnsupportedLanguage`, `UnsupportedDetectedLanguage`, `NoSpeechDetected`, `ModelMissing`, `ModelIncompatible`, `AudioDecode`, `InvalidInput`, `PermissionRequired`, `Inference`, `EngineClosed`, `Busy`. Cancellation is `CancellationException`.

Model download/storage errors live in the app (`ModelRepositoryException`: `InvalidInput`, `InsufficientStorage`, `ModelMissing`, `Download`, `CorruptAsset`).

## Sample app API wiring

The sample implements `ModelSource` and `TranslateModelSource` via `RepositoryModelSource(DefaultModelRepository)` and
maps UI settings in `domain/RecognitionSettings`:
`Fast → beam 1 + low CPU`, `Balanced → engine default 4`, `Accurate → beam 8`, explicit beam overrides; `paragraphing` → `TranscribeOptions`; `threads` → `TinyAsrConfig` (rebuilt lazily).
Optional translation settings (`translationEnabled`, target language) are persisted; target defaults to `auto`
(opposite language: fa↔en, English fallback), can be set to any of the 82 languages, and `MainController` translates
finished file/live transcripts with beam 4 and retranslates when enabling/changing target. Same-language selections
show a localized error rather than raw exception text. The keyboard has its own
persisted translate toggle/target (Auto = opposite of the Effective source: fa↔en, otherwise English unless source
is English), translates the completed utterance into the focused field via `InputConnection`, and falls back to the
source transcript on error. See `docs/ARCHITECTURE.md`.
