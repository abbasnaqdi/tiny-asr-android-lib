# How It Works — Upstream Engine and Android Integration

This is the deep technical reference. It describes (1) what the pinned upstream
TinyASR engine actually does, verified from source at
`native/third_party/tinyasr` (`c2e03f2…`), and (2) exactly how this repository
integrates it on Android. File paths are relative to the repository root.

## 1. Upstream TinyASR (pinned `c2e03f2`)

### 1.1 Data flow

```
16 kHz mono f32 PCM
  → Kaldi-style log-mel fbank (src/fbank.rs): 25 ms Povey window, 10 ms hop,
    DC removal, pre-emphasis 0.97, 512-pt FFT, 80 mel bins 20–7600 Hz,
    snip_edges=false (mirrored start)
  → causal encoder (Zipformer2 in src/model.rs or Zapformer in src/zapformer.rs)
       - streaming mode: 32 feature frames per chunk with 128-frame left
         context, cached attention K/V, nonlinear-attention inputs and conv tails
       - full-context mode: whole segment, no attention mask
  → stateless decoder embedding + conv (+ optional LSTM), TDT duration head
  → joiner over per-language output blocks (shared block + language block),
    greedy for streaming, beam search (default 4) for full-context re-decodes
  → tokens → words (src/text.rs): SentencePiece "▁" word starts, punctuation
    sticking, per-language rules (units=word/char/khmer, ends, trim, quotes,
    own-character isolation)
  → word times from token frames (40 ms) aligned to VAD speech spans
  → JSON events (C ABI) or typed Rust events
```

Two model architectures share the TZF format:

- **Zipformer2** (TZF3–TZF6 packs, plus `ar`): 6 encoder stacks with
  downsampling factors 1,2,4,8,4,2, channel dims 192/256/384/512/384/256,
  chunk 16 (320 ms) or 32 (640 ms). TZF4 adds per-language decoder vectors;
  TZF5 `first_block_all=0` removes the shared English block from block 0; TZF6
  adds writing rules (`units`, `ends`, `trim`); TZF7 adds VAD thresholds.
- **Zapformer** (`arch=1`, TZF7 packs): 4 stacks with dims
  256/384/512/384, causal 3×3 Conv1d front-end + ConvNeXt, `chunk=16`,
  optional two-layer causal gated Conv1d decoder (`dec_conv2_k=4`), TDT + LSTM;
  `shared`/`lang_size` partition the joiner vocabulary per language block.

### 1.2 Model files (TZF header, verified by parsing all 38 files)

```
"TZF7" u32 n_cfg { u16 key, i32 value }*
u32 n_text { u16 key, u16 val (UTF-8) }*          (TZF3+)
u32 n_tensors { u16 name, [u8 is_int TZF2+], u8 ndim, u32 dims[],
                either f32 data (aligned 4) or
                int tensor: u8 bits(4/8), u32 group, u8 scale_type(0=f32,1=f16),
                            aligned raw codes (int4: two per byte, low nibble first,
                            codes −8..7), per-group scales }*
u32 n_pieces { u16 len, bytes }*
```

Text entries carry `lang.K` codes and rules; TZF7 adds `vad_on`/`vad_off`.
Every tensor size is validated against the file; corrupt or incompatible files
fail with an error string and never crash (`src/model.rs`).

### 1.3 Live session (`src/session.rs`)

- Audio is chopped into 40 ms frames (640 samples). The streaming pass runs on
  every frame; Silero VAD (512-sample chunks, hysteresis from `vad_on`/`vad_off`
  default 0.5/0.35, Arabic 0.10/0.06) classifies speech.
- The open sentence (after the last frozen sentence) is re-decoded with the
  full-context pass at pauses and at most every 0.32 s of new audio; re-decodes
  are throttled to ~1/3 real time using a monotonic clock (we pass an
  `Instant`-based clock).
- Sentence end: end-of-turn head at 0.24 s of silence (always with
  `low_cpu=false`), asked again at 0.48 s; otherwise 3 s of silence;
  `finish()` freezes everything. Without an EOU head, 1.6 s.
- Events: `Commit` (final words appended), `Partial {open, tail}` (replace
  previous partial), `Replace` (with tinypar at finish), `Eou {at, p}`.
- Context biasing (`set_context(title, description, caption, boost)` or
  `set_context_phrases`) builds a BPE-aware word graph for the full-context
  beam search.
- `Options.beam` (default 4; 1 greedy), `low_cpu` (lighter live re-decodes),
  `clock`.

### 1.4 File transcription (`src/file.rs`)

`Transcription::push(pcm)`, `finish()`, then `next()` returns pieces
(`Vec<Word>`) until `None`. It keeps a sliding window and drains decoded audio
behind it, so hour-long recordings use ~2–3 MiB RAM. Pieces end at EOU head
(0.24 s pause), 3 s silence, or 20 s cap; continued pieces keep 1–4 s left
context. With `tinypar` bound, up to 5 pieces of lookahead are buffered so
paragraphing has future context.

### 1.5 TinyLID (`src/lid/`)

Whisper-tiny encoder: 80 log-mels, d=384, 6 heads, 4 layers, FFN 1536,
attention pooling + linear head; int4 weights with fp16 scales per 32; 79 output
classes (78 language codes + `other`). `detect(audio, candidates)`:
1. VAD-filters speech (`speech_ranges`: starts >0.5, ends after 100 ms ≤0.35,
   drops <250 ms, pads 200 ms, joins overlapping stretches).
2. `predict_parallel(speech, Fast)` — only real audio rounded to 20 ms frames.
3. Restricts probabilities to candidates (base subtag groups, close-language
   sisters from the model file), returns the likeliest code and its probability
   among candidates (low when out-of-domain).

### 1.6 TinyP (`src/tinypar.rs`)

TPAR4 int4-g64 4-layer transformer (d=160, 4 heads, FFN 320, 8192 buckets,
64-d embeddings + 16-d language embeddings, 15 scalars) predicts space / `\n` /
`\n\n` between sentences after ≥300 characters. `Models::set_para_file`
enables it for both sessions (emits `Replace` at finish) and files (newline
words with `join=true`).

### 1.7 Threads and SIMD (`src/par.rs`, `src/kernels.rs`)

- Built-in pool (`Models::set_threads(n)`) or host parallel-for; extra threads
  start from the calling thread and inherit its CPU affinity on Linux/Android.
  Results are bit-identical for any thread count.
- aarch64: NEON micro-kernels, runtime `dotprod` / `i8mm` detection.
- armv7 Android/Linux: NEON kernels (require NEON — enabled by our build flag;
  all modern Android armv7 devices have NEON).
- x86_64: runtime AVX/AVX2/AVX-512 integer kernels with target-feature
  functions; scalar/f32 fallback. No global `-C target-cpu` is used.
- `TINYASR_KERNEL` / `TINYASR_INT8` env overrides exist upstream.

## 2. This Android integration

### 2.1 Repository layout

```
library/                 AAR module `com.tinyasr.android` (public API + internals)
  src/main/kotlin/com/tinyasr/android/
    Language.kt, Models.kt, ModelManager.kt, Config.kt, Events.kt, Results.kt,
    Errors.kt, TinyAsr.kt, AndroidEntrypoints.kt
    internal/
      Json.kt (parser), CatalogParser.kt, LanguageResolver.kt,
      NativeEventParser.kt, TextAssembler.kt, LidMapping.kt, LidDetection.kt
      NativeBridge.kt (interface + JniNativeBridge), NativeWorker.kt
      EngineCoordinator.kt       — lifecycle, model loading, prepare, file, live
      LiveSessionImpl.kt, LivePipeline.kt
      pipeline/FilePipeline.kt
      audio/{AudioCore,WavDecoder,AndroidAudioDecoder,MicCapture}.kt
      model/{ModelStore,ModelInstaller,Downloader,DefaultModelManager,Hashing}.kt
      platform/AndroidEngine.kt
  src/main/jniLibs/<abi>/libtinyasr.so   — prebuilt native libraries (committed)
  src/main/resources → build/generated/tinyasrResources/.../tinyasr-catalog.json
native/                  Rust wrapper crate `tinyasr-jni` (lib name `tinyasr`)
  src/{lib,engine,event,resample,affinity,jni_api}.rs
  tests/engine_models.rs — real-model Rust integration tests
  third_party/tinyasr/   — vendored upstream at c2e03f2 (unmodified)
catalog/tinyasr-catalog.json           — generated, verified against pinned HF
tools/                   build scripts, catalog builder/checker, test-asset fetcher
sample/                  Compose sample app `com.tinyasr.sample`
consumer-test/           independent Gradle consumer resolving the AAR
```

### 2.2 Public Kotlin API (`com.tinyasr.android`)

- `TinyAsr` (`Closeable`): `create(context) { … }` DSL / `create(context,
  config)`, `catalog`, `modelManager`, `config`, `isPrepared`,
  `preparedLanguage`, `prepare(onProgress)`, `transcribe(uri|file|inputStream,
  options, onProgress)`, `startListening(options)`, `close()`.
- `TinyAsr.create` lives in `AndroidEntrypoints.kt` as an extension on
  `TinyAsr.Companion`; it calls `AndroidEngine.create`, which validates config,
  loads `libtinyasr.so` (`NativeLibraries.ensureLoaded`), checks
  `Build.SUPPORTED_ABIS` against `{arm64-v8a, armeabi-v7a, x86_64}`, builds the
  `AndroidAudioDecoder`, `MicCapture` factory, permission check and
  `DefaultModelManager`.
- `EngineCoordinator` implements `TinyAsr`:
  - **State**: `opLock` (serializes `prepare`/file transcription), `stateMonitor`
    (guards the single live session), `activeJobs` set (cancelled/joined on
    `close()`), `loadedPack` (at most one ASR pack handle) and `lidHandle`.
  - **Native worker**: one `NativeWorker` single-thread executor per engine;
    every JNI call runs on that thread via `withContext` or `call` (blocking
    cleanup). This gives serialized access to native handles, stable CPU
    affinity, no oversubscription, and safe unordered cancellation (cleanup
    uses `worker.call`/`worker.submit` before the worker closes).
  - **Threading**: `Threading.Auto` pins the worker thread to big cores via
    `nativePinCurrentThreadToBigCores()` (reads
    `/sys/devices/system/cpu/cpu*/cpu_capacity`, selects ≥90% of max, calls
    `sched_setaffinity`), then passes that count to `Models::set_threads`.
    `Threading.Fixed(n)` clamps to available processors.
  - **Model loading**: `ensureLoaded(resolved, paragraphing, onProgress)`:
    ensures pack, `vad`, optional `tinypar` through `ModelManager`; for
    `DefaultModelManager` first deep-verifies already-installed assets
    (SHA-256) and deletes corrupt ones so they are re-fetched; loads via
    `Models::load_file(asr, vad)` + `set_para_file` + `set_threads`; reuses the
    loaded handle when the same pack + paragraphing setting is requested; frees
    the previous handle afterwards. Native load failures are mapped to
    `TinyAsrException.ModelIncompatible` for parse/format errors, else `TinyAsrException.Inference`.
  - **LID**: `ensureLidLoaded` ensures `tinylid` + `vad`, calls
    `lid::Model::from_file`, `set_vad`, `set_threads`.
  - **`prepare()`**: explicit → resolve language, emit `Loading`, ensure/load
    pack (mapping `DownloadProgress` to `PrepareProgress.Downloading`), emit
    `Ready(language)`; AUTO → ensure/load TinyLID (+ `tinypar` if enabled),
    emit `Ready(null)`. `preparedFlag`/`preparedLanguage` reflect the result.
  - **`close()`**: idempotent; cancels the live session and active jobs. If no jobs are active it
    frees `lid`/`models` on the worker and shuts it down synchronously; otherwise a daemon cleanup
    thread joins the cancelled jobs (so Main-confined job finalizers can free their native handles)
    and then frees `lid`/`models` and shuts down the worker. Subsequent operations throw
    `TinyAsrException.EngineClosed`.
  - **Exclusivity**: `prepare()` throws `Busy` while live; `transcribe()` throws `Busy` while
    live; `startListening()` throws `Busy` while live, preparing or transcribing;
    `ensureLoaded`/`ensureLidLoaded` are serialized by a load mutex. `ensureAssetHealthy`
    deep-verifies installed assets once per engine on `ioDispatcher` (corrupt files are deleted and
    reinstalled; corrupt + offline → `CorruptAsset`).

### 2.3 Rust JNI wrapper (`native/`)

Crate `tinyasr-jni`, `[lib] name = "tinyasr"`, `crate-type = ["cdylib","rlib"]`,
depends on vendored upstream as `tinyasr_engine = { package = "tinyasr", path =
"third_party/tinyasr" }`; only other dependency is `jni 0.22.5` (pinned in
`Cargo.lock`). Release profile: opt-level 3, thin LTO, codegen-units 1,
`panic = "unwind"`, debuginfo stripped.

- `engine.rs` (safe Rust, unit-tested):
  - `ModelsHandle::load` → `Models::load_file` + optional `set_para_file` +
    `set_threads`; exposes `languages()`, `chunk_ms()`, raw `models_ptr()`.
  - `SessionHandle::new(models_ptr, SessionConfig {lang, beam, low_cpu,
    hints})` → `Session::new` with an `Instant`-based monotonic clock; applies
    phrase hints or title/caption/description weights (2.0/1.3/1.0). Stores
    `Session<'static>` under the documented ownership invariant (Kotlin never
    frees models while a session exists). `push`/`finish` serialize events.
  - `FileHandle` → `Transcription::new`, `push`, `finish`, `next`, `position`,
    `duration`.
  - `LidHandle` → `lid::Model::from_file`, reads `silero_vad.onnx` and calls
    `set_vad`, `set_threads`; `languages`, `detect` (no candidate restriction
    → all 78 LID languages + `other`), `speech_seconds` (sum of VAD speech
    ranges / 16000), `predict` (`Mode::Fast`).
  - `format_detect` encodes `lang\tprob` at 4 decimals.
- `event.rs`: JSON identical to upstream `ffi.rs::events_json`
  (`commit`/`replace`/`partial`/`eou`, words with 2-decimal times, 3-decimal p,
  `join` only when true, string escaping `\" \\ \n \u00xx`, non-finite → zeros).
- `resample.rs`: streaming polyphase windowed-sinc resampler: Kaiser β=8, 32
  taps (HALF=16), cutoff `0.45 * min(1, 16000/src)` cycles/sample, 1024 phase
  table + linear interpolation, normalized rows, stateful history/index so
  chunked input is bit-identical to one-shot; 16 kHz is exact passthrough.
  Accepts 4–192 kHz.
- `affinity.rs`: `big_cores_from_capacities` + `sched_setaffinity`.
- `jni_api.rs`: 29 exported `Java_com_tinyasr_android_internal_JniNativeBridge_*`
  functions. Every export wraps its body in `catch_unwind`; errors return
  `0` (`jlong`) with a thread-local message (`nativeLastError()`) or an
  `!ERR!`-prefixed string for string results; no Java exceptions are thrown
  from Rust. Float arrays are bounds-checked before `get_float_array_region`
  (invalid bounds return an error instead of a pending Java exception).
  `filePush`/`fileFinish` are void (handles are validated in Kotlin).
- Kotlin `JniNativeBridge` implements the internal `NativeBridge` interface,
  checks handles/`!ERR!` sentinels and converts them to `NativeFailure`.
  `NativeLibraries` loads `libtinyasr.so` once and caches failures.

### 2.4 Model catalog

`catalog/tinyasr-catalog.json` is generated by `tools/build_catalog.py` from the
actual upstream model files: TZF headers (languages, rules, chunk, arch, VAD
thresholds), TinyLID header (79 classes, sister groups, `toAsr` mapping derived
from catalog), TinyP/VAD payloads. Gzip sizes and SHA-256 come from Hugging Face
`paths-info/<pinned-revision>` (LFS OIDs); raw size/SHA-256 from decompressed
payloads. `--check-upstream` verifies the catalog against the pinned HF
revision; `--check` regenerates from an upstream checkout and diffs.

The Kotlin `CatalogParser` parses the JSON resource into `TinyAsrCatalog`
(38 packs, 100 pack-language entries, 94 canonical language entries, 73 base
languages, components + LID info). `LanguageResolver` implements
case-insensitive, `-`/`_`-normalized exact matching then base-language matching
(default pack per shared code: `en → en-ru-uk`, `fa → fa`, `bn → bn`), with an
optional explicit `packId` override. `resolveDetected` maps TinyLID codes to
ASR variants (`ckb→ku-Sorani`, `kmr→ku-Kurmanji`, `no→no-Bokmål`,
`zh→zh-Hans`, `uz→uz-Latn`, identity otherwise) and throws
`TinyAsrException.UnsupportedDetectedLanguage` for `ca`, `ne`, `sw`, `tl`, `other`.

### 2.5 Model store, downloader, installer

Sources (in order): installed valid cache → bundled asset (`assets/models/<downloadFile>` `.gz` or
`assets/models/<file>` raw; AGP may decompress `.gz` assets into the raw name, so both are checked;
raw installs verify size/raw SHA-256) → explicit override files (`TinyAsrConfig.modelFiles`; raw files
go directly to the native loader, `.gz` files are verified+installed via `installFromFile`) →
network download (if allowed). `ModelManager.installFromUrl` performs an explicit URL download with
scheme validation, SHA-256 verification and atomic install.

- Layout under `modelDirectory` (default `filesDir/models`): uncompressed final
  files (`<pack>.tzf`, `silero_vad.onnx`, `tinylid.bin`, `tinypar.tpar`),
  `<file>.meta` JSON receipts (`id`, `sha256Gz`, `sha256Raw`, `revision`), and
  `.tmp/` (`<downloadFile>.part`, `<file>.installing`).
- `ModelStore.isInstalled` checks file size + receipt matching catalog hashes
  and revision; `verifyDeep` re-hashes the raw file (used by the engine before
  loading, providing corruption recovery). `writeMeta` and final install use
  atomic `Files.move(ATOMIC_MOVE, REPLACE_EXISTING)` with fallback.
- `Downloader` uses `HttpURLConnection` (no HTTP library): manual redirect
  following (max 5, 301/302/303/307/308), `Accept-Encoding: identity`, Range
  resume from `.part`, 416 restart, 200 restart when server ignores Range,
  size bound (never exceeds catalog gzip size), 64 KiB copy loop with
  cancellation check, progress callback, connect/read timeouts (15 s/60 s),
  non-2xx → `DownloadException("HTTP …")`.
- `ModelInstaller.verifyAndInstall`: gzip SHA-256 check → `GZIPInputStream`
  streaming to `.installing` with raw SHA-256 + byte counter capped at expected
  raw size (zip-bomb guard) → raw size + raw SHA checks → fsync → atomic move →
  write meta → delete part. Failure deletes `.installing`, leaves any existing
  installed file intact; manager deletes `.part` on corrupt content.
- `DefaultModelManager`: per-asset `Mutex` deduplicates concurrent `ensure`
  calls; registered callbacks receive progress from the single active download;
  storage check (`usableSpace ≥ gzip + raw + 8 MiB` slack) → `InsufficientStorage`;
  `networkAllowed=false` → `ModelMissing` unless installed; `installFromFile` /
  `installFromStream` (1-byte bound check) / `installFromAssets` (catalog match
  by `downloadFile`, opener supplied by Android context) reuse the same
  verification; `delete`/`deletePack`/`clearAll`/`cacheSizeBytes`/`installedPacks`.
  Base URL defaults to the pinned HF revision and rejects non-HTTPS except
  loopback/emulator host test mirrors.

### 2.6 Android audio decoding and capture

- `AndroidAudioDecoder`: detects RIFF/WAVE via 12-byte header → `WavDecoder`;
  otherwise `MediaExtractor` (path, or content URI via `setDataSource(context,
  uri, null)`) + `MediaCodec` synchronous loop (`dequeueInputBuffer` /
  `writeSampleData` / `dequeueOutputBuffer`, 10 ms timeouts, EOS handling,
  `INFO_OUTPUT_FORMAT_CHANGED` updates rate/channels/PCM encoding, stall guard
  2000 iterations). PCM16 and float output are downmixed to mono float.
  `InputStream` non-WAV inputs are copied with a 64 KiB buffer to
  `cacheDir/tinyasr-in-<uuid>.tmp` (4 GiB limit; input closed; temp deleted on
  close/failure) so the extractor can seek. `openUri` handles `file://` and
  `content://`.
- `WavDecoder`: pure Kotlin RIFF/WAVE parser supporting PCM 8/16/24/32-bit,
  IEEE float 32/64-bit, `WAVE_FORMAT_EXTENSIBLE`, 1–16 channels averaged to
  mono, odd chunk padding, unknown chunk skipping, `0xFFFFFFFF` unknown data
  size, truncated data, 1600-frame streaming chunks.
- `MicCapture`: `AudioRecord.Builder`, `VOICE_RECOGNITION` with `MIC` fallback
  (or explicit source), 16 kHz mono PCM16, buffer ≥2× minBuffer and 4 chunks,
  initialization/start validation, blocking `read` on the IO dispatcher,
  idempotent close.

### 2.7 File transcription pipeline (`FilePipeline`)

`transcribe(uri/file/stream)` runs under `opLock` (rejects `Busy` while a live
session is active). Steps:

1. Open `DecodedAudio` on `ioDispatcher`; errors map to `TinyAsrException.AudioDecode`.
2. Explicit language: resolve + `ensureLoaded` + native `fileNew`. AUTO: ensure
   LID loaded.
3. Loop decoded chunks on IO; resample via native resampler (recreated if the
   decoder reports a different sample rate mid-stream, e.g. Opus 48 kHz);
   AUTO buffers up to 60 s, attempts LID at ≥30 s or EOF, buffers more up to
   60 s if no speech was detected; if 60 s of non-speech elapses before EOF the
   window slides (silence dropped) and listening/LID continues. Resolution maps
   LID → pack, calls `ensureLoaded`, creates the native file handle and pushes
   the prefix; remainder handling keeps order.
4. Push resampled chunks to native `Transcription`, drain all ready pieces via
   `fileNext` on the worker, parse with `NativeEventParser.parseWords` into
   `TranscriptionSegment`s, accumulate words, throttle progress
   (`TranscriptionProgress(fraction, position, duration)`; fraction from decoded
   samples vs known duration, position from consumed samples; final 1.0).
5. `fileFinish` + drain, then assemble `TranscriptionResult` (text via
   `TextAssembler`: space before words with `join=false`, newline words appended
   directly; language info; duration; AUTO confidence).
6. `finally`: free native file handle and resampler via `worker.call`, close
   decoder. Cancellation is checked per chunk; `CancellationException` is
   rethrown unwrapped; native calls complete before cleanup.

### 2.8 Live streaming pipeline (`LivePipeline` / `LiveSessionImpl`)

- `startListening` checks closed/permission/capture factory/audio config/
  language, creates a per-session `CoroutineScope` + lazy job, a `LivePipeline`
  (`events` is a `Channel(64).receiveAsFlow()`, `language` a `StateFlow`), and
  registers it as the engine's single live session. `cancel()` aborts capture,
  cancels the scope, closes the events channel and clears the live slot
  immediately; `stop()` sets `stopRequested` and joins the job.
- `LivePipeline.run`: resolves explicit language (sets initial `language`),
  creates capture; for explicit calls `ensurePackLoaded` (emitting `ModelPreparing`
  progress via `trySend` and a guaranteed `Ready` via `send`) + `sessionNew`, for
  AUTO calls `ensureLidLoaded` before capture starts, opens a native resampler if
  capture rate ≠ 16 kHz, then starts capture on IO. Capture loop reads `AudioRecord` chunks (default 20 ms),
  converts PCM16→float, sends to a bounded `Channel(256)` (≈5.1 s at 20 ms);
  when `stopRequested`/`cancelRequested`/read error occurs it closes the audio
  channel.
- Main loop resamples and:
  - explicit/locked: `sessionPush` on the worker (or pushes chunks while
    loading), parses events: `Commit` → append committed words + groups +
    `AsrEvent.Commit(words, fullCommittedText)`; `Replace` → replace all
    committed; `Partial` → `openText`/`tailText`/combined `text`;
    `Eou` → `AsrEvent.EndOfTurn`.
  - AUTO unlocked: appends to a `FloatBuffer(32 s)`. At speech milestones
    `(1s,0.85) (2s,0.75) (5s,0.6) (10s,0.6) (20s,0.6)` (minimum speech seconds
    from native VAD-filtered duration and required confidence) it runs
    `lidDetect`; when confident (or when the buffer is full) it locks:
    emits `LanguageDetected`, starts `ensurePackLoaded` asynchronously while
    continuing to drain audio into a bounded overflow buffer (drop-oldest),
    emits `ModelPreparing` progress via `trySend`, creates the native session,
    then pushes pre-roll snapshot + remainder + overflow in order (overflow drops oldest samples if the 32 s bound is exceeded).
  - When capture ends before lock (auto), a final `lidDetect` on the buffer
    either locks (any confidence) or emits `NoSpeechDetected`.
- `finishAndComplete`: `sessionFinish` events → final `Commit`/`Replace`;
  builds `TranscriptionResult` (words, segments from commit groups, language,
  duration = pushed samples/16000, AUTO confidence) and sends
  `AsrEvent.Completed`.
- Errors: typed `TinyAsrException` or unknown exceptions are mapped and sent as
  `AsrEvent.Error` (via `trySend`), then the channel closes. Cancellation
  rethrows. `finally` closes capture, frees session + resampler on the worker
  (blocking `call` so resources are gone before the job completes), and clears
  the engine slot via `invokeOnCompletion`.

### 2.9 Sample application

Single-activity Compose app (`sample/`): `MainActivity` + `SampleViewModel`
(`StateFlow<SampleUiState>`), pure `SampleScreen(state, actions)` composable,
`LanguageSheet` (search over `Language.catalog()`, native names with per-row
text direction, pack size/installed label), `SettingsSheet` (paragraphing,
low CPU, beam/thread steppers, cache info + clear, about), transcript area
with Vazirmatn font and automatic RTL `LayoutDirection` from a first-strong-
character bidi heuristic, pulsing "Listening…" state, file progress, error
banner with retry/dismiss, record/stop action dock with pulse ring, light/dark
Material 3 themes, `ACTION_VIEW` audio intent handling and a `FileProvider`
for share/open. All functionality is real; no mocked results.

### 2.9.1 Adaptive language switching, model resolution, power

- `EngineCoordinator.resolveExplicit(language, packId, ambiguityOverride)` collects candidate packs via
  `catalog.resolve(code, pack.id)` for every pack, treats a pack as available when
  `modelManager.installed(pack)` is non-null or `config.modelFiles` overrides it, and: unique available
  → it; multiple → `AmbiguousModel` (or canonical default with `PreferDefault`); none → canonical
  default. `resolveDetected` maps LID codes and forces `PreferDefault`.
- `switchLanguage` without live runs under `opLock`/`fileOps` like `prepare`; with live it calls
  `LivePipeline.requestSwitch` (a `Channel<SwitchRequest>` command with a `CompletableDeferred` reply).
  `LivePipeline.Run.processPendingSwitches()` runs at each audio chunk: `switchTo` validates/resolves
  first (so validation errors keep the current session), flushes + frees the old native session,
  calls `ensurePackLoaded` (emitting `ModelPreparing` via `trySend`, guaranteed `Ready` via `send`),
  creates a new native `Session`, updates `resolved`/`modelsHandle`/`languageFlow`, and emits
  `AsrEvent.LanguageChanged`. On post-teardown failure the previous session is restored and the
  exception is returned to the caller. Pending switch commands are failed with `EngineClosed` in the
  pipeline's `finally`.
- `unload()` frees the loaded pack/LID handles on the worker under `opLock` and clears
  `preparedFlag`/`verifiedAssets`; models remain installed on disk.
- Power: `effectiveConfig()` in `EngineCoordinator` maps `PowerMode.LowPower` to
  `Threading.Fixed(1)`, `lowCpuMode = true`, and greedy default beam (`beam = 1` when config beam is
  0); `AndroidEngine` maps `PowerMode.Automatic` to `LowPower` when `PowerManager.isPowerSaveMode` is
  true. No wake locks, polling or timers exist; idle threads block on queues.

### 2.10 Build, packaging and distribution

`./build.sh` is the single build entry point: catalog check → host + 3-ABI native builds + ELF
verify → JVM/Rust tests → upstream staticlib size measurement → release AAR → `tools/make_dist.py`
creates `dist/<version>/` with the universal model-free AAR, 3 per-ABI AARs, universal bundled
variants (`-fa`, `-en`, `-auto-en-fa`; official `.gz` assets under `assets/models/`), `SHA256SUMS`,
and regenerates `docs/ARTIFACT_SIZES.md`. Measured sizes: upstream `libtinyasr.a` 22.2–27.3 MB per
target; wrapper `libtinyasr.so` 1.11–1.92 MB per ABI unstripped (0.86–1.70 MB stripped in AAR,
5.23 MB → 4.18 MB combined); AARs 2.53 MB universal, 1.01–1.26 MB per-ABI, 41.00 MB fa, 38.58 MB en,
78.28 MB auto-en-fa.



Gradle 9.9.4 wrapper, AGP 9.5.3 (built-in Kotlin; the root classpath supplies
Kotlin 2.5.0 via the Compose plugin alias), Kover 0.9.11 (unit tests),
JaCoCo 0.8.16 merged unit+instrumentation report task in both modules. Native
libs are built outside Gradle with `tools/build-native.sh` (cargo-ndk, NDK
r28c, API 26, `-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384`,
`-C target-feature=+neon` for armeabi-v7a) and verified by
`tools/verify-native.sh` (ELF machine, NEEDED only libc/libm/libdl, all 29 JNI
symbols, 16 KB LOAD alignment). The AAR packages those committed `.so` files,
`classes.jar`, and the catalog resource; `tools/verify-aar.sh` inspects it.
Host JVM tests use a separately built host `libtinyasr.so` via
`java.library.path` (`buildHostNative` Gradle task depends on `native/` sources).
