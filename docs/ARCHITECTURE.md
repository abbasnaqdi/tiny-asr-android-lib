# Architecture and Technical Design

Status: Phase 3 design, consistent with `docs/DECISIONS.md`. Implementation follows this design;
final implementation details are reflected in `docs/HOW_IT_WORKS.md`.

## 1. System overview

```
┌──────────────────────────────────────────────────────────────────────────────┐
│ Sample Android app (Jetpack Compose, Material 3)                             │
│  Language picker · Live screen · File screen · Model state · Settings sheet  │
└───────────────────────────────┬──────────────────────────────────────────────┘
                                │ public Kotlin API only
┌───────────────────────────────▼──────────────────────────────────────────────┐
│ tinyasr-android AAR (module :library, package com.tinyasr.android)          │
│                                                                              │
│  Public API             Engine (internal)               Audio (internal)     │
│  ─ TinyAsr              ─ EngineCoordinator             ─ AudioDecoder iface │
│  ─ TinyAsrConfig        ─ ModelsHolder (LRU 1 pack)     ─ WavDecoder         │
│  ─ Language/Info        ─ NativeSink (worker thread)    ─ MediaCodecDecoder  │
│  ─ AsrEvent/Listening   ─ LivePipeline                  ─ Resampler (native) │
│  ─ TranscriptionResult  ─ FilePipeline                  ─ AudioCapture iface │
│  ─ TinyAsrException     ─ LidCoordinator                ─ MicCapture         │
│  ─ ModelManager         ─ EventTextAccumulator                               │
│  ─ ModelPack/Progress                                                         │
│                                                                              │
│  Catalog (JSON resource)   Model storage/download       Native bridge        │
│  ─ CatalogParser           ─ ModelStore                 ─ NativeBridge iface │
│  ─ TinyAsrCatalog          ─ Downloader (HTTP/Range)    ─ JniNativeBridge    │
│                            ─ Installer (gzip+SHA-256)   ─ NativeEventParser  │
└───────────────────────────────┬──────────────────────────────────────────────┘
                                │ JNI (one library: libtinyasr.so)
┌───────────────────────────────▼──────────────────────────────────────────────┐
│ native/ (Rust crate tinyasr-jni, cdylib)                                     │
│  jni.rs (thin JNI exports)  engine.rs (pure Rust handle layer, unit-tested)  │
│  event.rs (binary-safe event serialization)  resample.rs  affinity.rs        │
└───────────────────────────────┬──────────────────────────────────────────────┘
                                │ path dependency (vendored, unmodified)
┌───────────────────────────────▼──────────────────────────────────────────────┐
│ native/third_party/tinyasr @ c2e03f2 (rlib, feature std)                    │
│  Models · Session · Transcription · lid::Model · vad · tinypar · fbank       │
└──────────────────────────────────────────────────────────────────────────────┘
```

Native binaries: `library/src/main/jniLibs/{arm64-v8a,armeabi-v7a,x86_64}/libtinyasr.so`.
Host build: `native/target/release/libtinyasr.so` (x86_64 Linux) used by JVM tests.

## 2. Design principles

1. **One language per recognition** (upstream contract). `Language.AUTO` is a two-stage pipeline:
   LID first, then one recognition session in the chosen language.
2. **Kotlin decides policy, Rust does DSP/inference.** Audio decoding and UI/policy live in
   Kotlin; all heavy numeric work (ASR, VAD, LID, resampling) runs in Rust.
3. **Bounded everything.** Buffers, queues, downloads, event dedup, memory. No unbounded growth
   with recording length or duration.
4. **Single native worker per engine.** All calls into native objects run on one dedicated
   single-thread executor, giving serialized ownership, deterministic thread affinity and no
   races; coroutines only suspend around it.
5. **No Android framework in logic classes.** Engine/catalog/model/audio pipelines depend on
   small interfaces (`File`, streams, `AudioDecoder`, `NativeBridge`, `Executor`) so they are
   testable on JVM, with real JNI host library for native paths.
6. **Minimal dependencies.** Library runtime: kotlin-stdlib + kotlinx-coroutines-core. No JSON
   library (small internal parser), no HTTP client library (`HttpURLConnection`), no FFmpeg
   (MediaExtractor/MediaCodec + WAV parser), no DI framework.

## 3. Kotlin layer

### 3.1 Public API (`com.tinyasr.android`)

`TinyAsr` is the entry point. `TinyAsr.create(context, config)` returns an engine with a
`Closeable` lifecycle. `TinyAsrConfig` is a small mutable builder (DSL `create(context) { }`).

Detailed contracts in `docs/API_DESIGN.md`.

### 3.2 Engine coordinator

`EngineCoordinator` (internal, implements `TinyAsr`):

- Owns `ModelManager`, `NativeBridge`, a `NativeWorker` (single-thread executor named
  `tinyasr-native`), an operation mutex, a model-load mutex and a state monitor.
- States: `Created → Preparing → Ready → Closed`. `activeJobs` tracks running operations; `close()`
  cancels the live session and jobs and waits/cleans up off the caller thread when jobs exist.
- Loads at most one ASR `ModelsHandle` at a time (plus optional LID handle when Auto is needed).
  Exclusivity guarantees no handle is freed while in use: `prepare()` throws
  `TinyAsrException.Busy` while a live session exists; `transcribe()` throws `Busy` while live;
  `startListening()` throws `Busy` while a live session, preparation, or file transcription is in
  progress; `ensureLoaded`/`ensureLidLoaded` are serialized by a load mutex. When a new pack is
  loaded it frees the previous handle only after the new one loaded successfully and no other
  operation can hold a session/file borrowing it.
- `prepare()` resolves the language:
  - explicit code → `ModelManager.ensurePack(pack)` + `ensureComponent("vad")` + optional
    `tinypar` (when paragraphing enabled), then native load (asr path, vad path, optional para
    path, threads) on the worker.
  - `AUTO` → `ensureComponent("tinylid")` + `ensureComponent("vad")`, native LID load.
- `transcribe(...)`: see §3.5.
- `startListening(...)`: creates a `LivePipeline` and returns `ListeningSession`.

### 3.3 Model manager

`ModelManager` (public facade over `DefaultModelManager`):

- `catalog: TinyAsrCatalog` parsed once from `resources/com/tinyasr/android/tinyasr-catalog.json`.
- `status(asset)`, `ensureInstalled(asset, network)` with per-asset `Mutex` dedup (a
  `ConcurrentHashMap<String, Deferred<InstalledAsset>>` keyed by asset id).
- `ModelStore` manages `<modelsDir>/` (default `context.filesDir/models`; tests inject temp dir):
  final uncompressed files (`<pack>.tzf`, `silero_vad.onnx`, `tinylid.bin`, `tinypar.tpar`),
  `.part` download files under `<modelsDir>/.tmp/`, and `manifest.json`-free metadata derived by
  re-hashing on validation? (We store a small `<file>.meta` JSON to skip re-hash on every launch;
  corrupt/missing files are re-validated lazily and re-downloaded.)
- `Downloader`: `HttpURLConnection`, redirect-following (HF `resolve` redirects to CDN), HTTPS
  with pinned URL base, Range resume from `.part` length, progress callback `(bytesRead,total)`,
  cancellation checks, timeout, non-2xx errors, bounded read buffer (64 KiB).
- `Installer`: SHA-256 of downloaded gzip stream while reading → compare catalog `sha256Gz` →
  decompress with `GZIPInputStream` counting/adler checked → SHA-256 of raw output → compare
  `sha256Raw` → write final temp raw file → `Files.move(ATOMIC_MOVE, REPLACE_EXISTING)` →
  metadata file. Any failure leaves existing installed file untouched and removes temp files.
  Handles corrupt existing file: detected by meta/size/sha check before load → delete and
  reinstall.
- Storage check: `parent.usableSpace >= gzSize + rawSize + slack` before download.
- Offline: `ensure` returns installed assets without touching network; if download fails because
  offline, error `TinyAsrException.ModelDownload` with target id and cause; existing installed assets
  remain discoverable.
- `importFromFile(assetId, source)` / `importFromStream` / `importFromAssets(context, assetPath)`
  expose manual/offline installation through the same installer verification.

### 3.4 Catalog and language resolution

- `CatalogParser` (internal, dependency-free) parses the JSON into immutable `TinyAsrCatalog`:
  upstream info, components, packs, languages.
- `LanguageResolver`: accepts `Language.code`, trims; case-insensitive; `_` and `-` equivalent;
  matches exact code → matches base code (first variant for pack, using canonical default pack
  map) → returns `ResolvedLanguage(languageInfo, pack, runtimeCode)`. Unknown → null.
- Auto candidates: `TinyLid`'s language list from the model, not the catalog: LID always runs
  with no candidate restriction so LID-only languages (`ca`, `ne`, `sw`, `tl`) are surfaced
  explicitly instead of being silently remapped. Mapping uses catalog `components.tinylid.toAsr`.
  Unsupported codes → `TinyAsrException.UnsupportedDetectedLanguage(code, confidence)`.

### 3.5 Recognition pipelines

Both pipelines build a `RecognitionPlan`:
`(language: ResolvedLanguage | Auto, pack, options: beam, lowCpu, paragraphing, contextHints)`.

**File transcription** (`FilePipeline`):

```
InputStream/File/Uri
  → AudioDecoder (chosen by extension/magic/MediaExtractor)
  → mono float chunk at source rate → Resampler.native → 16 kHz chunks (e.g. 1600 samples)
  → [AUTO? prefix buffer up to 60 s]
        → LID detect(prefix) → language + confidence → emit? no; download pack if needed → load pack
        → create native Transcription → push prefix → drain pieces
  → loop: push chunk to native Transcription → drain ready pieces → progress(position/duration)
  → finish() → drain remaining pieces
  → accumulate words/text → TranscriptionResult
```

- Cancellation: coroutine `ensureActive()` per chunk; `finally` frees native handles and closes
  decoder. `onProgress` called with throttling (≥1% or ≥200 ms).
- Progress = consumed decoded samples / known duration (250 ms / 1% throttle; final 1.0).
- Text assembly: concatenate `word.text`; insert `" "` before a word when `!word.join` and the
  accumulated text is non-empty and doesn't end with `\n`/space (newline words `"\n"`/`"\n\n"`
  have `join=true` and no space). Capitals/punctuation already from upstream.
- Segments: each drained piece (List<Word>) is preserved as `TranscriptionSegment(words,
  startSeconds, endSeconds)`? Public result has `segments: List<TranscriptionSegment>`.

**Live transcription** (`LivePipeline`):

```
AudioCapture (AudioRecord) ──PCM16 frames──► Channel(ring buffer, capacity N frames)
   capture coroutine (IO)                         │
                                                  ▼
                               pipeline coroutine:
                                 ├─ AUTO: accumulate pre-roll (bounded 32 s) → progressive LID
                                 │        emit LanguageDetected; ensure/load pack (emit
                                 │        ModelPreparing/DownloadProgress); create Session;
                                 │        push entire pre-roll
                                 ├─ create native Session (beam/lowCpu/context)
                                 ├─ for each chunk: session.push → parse events → update
                                 │    accumulator → emit Partial/Commit/Replace/Eou
                                 └─ on stop(): session.finish() → final events → Completed
```

- Capture runs on `Dispatchers.IO`; native worker calls are `withContext(nativeDispatcher)`.
- Audio channel is `Channel<FloatArray>(256)` of captured chunks (default 20 ms = 320 samples →
  ~5.1 s capacity); when full, capture suspends on send (backpressure). AUTO pre-roll/overflow
  buffers are bounded to 32 s with drop-oldest overflow during model loading.
- `ListeningSession.events` is a cold `Flow` backed by a `Channel` (UNLIMITED? bounded
  `BUFFERED` 64 events; events are small and UI consumes promptly; if consumer is slow, flow
  suspends producer via `send`, applying backpressure through the whole pipeline).
- `stop()` sends a stop command; pipeline drains capture → native `finish()` → emits final
  `Completed` → closes events channel. `cancel()` cancels the pipeline job, stops capture, frees
  session (on worker), closes channel with cancellation.
- Error path: emit `AsrEvent.Error(error)` then close channel; resources freed.
- LID progressive loop: keep float pre-roll up to 32 s (2.05 MB). At speech lengths/thresholds
  `(1s,0.85),(2s,0.75),(5s,0.6),(10s,0.6),(20s,0.6)` run `nativeLidDetect` on the whole pre-roll
  (upstream internally VAD-filters). Speech length estimated via native `lidSpeechSeconds`.
  When confident, lock language (no switching after session start; upstream language fixed).
  If user stops before confidence reached, run one final detect on buffered audio; no speech →
  `NoSpeechDetected`; unsupported → `UnsupportedDetectedLanguage`.
  During pack download/load, keep buffering up to the bounded capacity; after session creation,
  push the entire buffer in order so no initial speech is lost.

### 3.6 Error model

`TinyAsrException` sealed hierarchy with stable `code` string and optional `cause`:
- `TinyAsrException.NativeLoad(abi)` — `UnsatisfiedLinkError`
- `TinyAsrException.UnsupportedAbi`
- `TinyAsrException.UnsupportedLanguage(code)`
- `TinyAsrException.UnsupportedDetectedLanguage(code, confidence)`
- `TinyAsrException.NoSpeechDetected`
- `TinyAsrException.ModelMissing(assetId)`
- `TinyAsrException.ModelDownload(assetId, cause)` (with `NetworkUnavailable`/`HttpError` subtypes via cause)
- `TinyAsrException.CorruptAsset(assetId, reason)`
- `TinyAsrException.ModelIncompatible(reason)`
- `TinyAsrException.AudioDecode(message, cause)`
- `TinyAsrException.InvalidInput(message)`
- `TinyAsrException.PermissionRequired(permission)`
- `TinyAsrException.InsufficientStorage(required, available)`
- `TinyAsrException.Inference(message)` (native error string / panic caught)
- `TinyAsrException.Busy` / `TinyAsrException.EngineClosed`
- `CancellationException` rethrown as kotlinx.coroutines `CancellationException` (never wrapped)

Native returns error strings; the engine maps known prefixes (`model file:`, `not a tinyasr
model`, language errors, etc.) to typed exceptions with original message preserved.

## 4. Native layer (Rust)

### 4.1 Crate layout

```
native/
  Cargo.toml          # package tinyasr-jni, [lib] name="tinyasr", crate-type=["cdylib"]
  Cargo.lock          # locked dependency graph (jni, jni-sys, cesu8, combine, thiserror, log?)
  src/lib.rs          # module wiring, JNI exports
  src/engine.rs       # pure Rust handle types + operations; #[cfg(test)] unit tests
  src/event.rs        # event → compact JSON serializer (same schema as upstream v1 events)
  src/resample.rs     # streaming polyphase/windowed-sinc resampler 1k–192k → 16k, unit-tested
  src/affinity.rs     # Android/Linux big-core detection + sched_setaffinity
  third_party/tinyasr # vendored upstream (unmodified)
```

Dependency choice: `jni = "0.22.5"` (Apache-2.0/MIT, standard, small) + its transitive crates,
pinned in `Cargo.lock`; no `serde` (manual JSON writer, same escaping as upstream `ffi.rs`).

### 4.2 Handles and ownership

Opaque Java `long` pointers to `Box`-ed Rust structs; each Java-side wrapper owns exactly one and
has an idempotent `close` calling the matching `nativeFree`. All handles are used only from the
engine worker thread (enforced in Kotlin); Rust still validates null and catches panics.

| Handle | Rust type | Methods |
| --- | --- | --- |
| Models | `Box<Models>` | load(asrPath, vadPath, paraPath?, threads) → ptr; languages(); chunkMs(); free |
| Session | `Box<Session<'static>>` | new(models, lang, beam, lowCpu, hint fields) → ptr; push(samples) → String events; finish() → String events; free |
| File | `Box<Transcription<'static>>` | new(models, lang, beam) → ptr; push; finish; next() → String? or null; position; duration/progress; free |
| Lid | `Box<LidModel>` | load(path, vadPath, threads) → ptr; detect(samples, candidates?) → `"lang\tp"`?; speechSeconds(samples) → double; predict(samples) → FloatArray; languages(); free |
| Resampler | `Box<StreamResampler>` | new(fromRate) → ptr; process(samples, eof) → FloatArray; free |

Because upstream `Session<'m>` / `Transcription<'m>` borrow `&'m Models`, the wrapper stores
`&'static Models` from a raw pointer after validating ownership contract: Kotlin guarantees the
Models handle outlives all sessions/files and is not freed while sessions exist (EngineCoordinator
exclusivity rules: no live session exists during prepare/transcribe/startListening and model
loads are serialized; `close()` cancels sessions/files first and frees models afterwards). Rust documents
this as an unsafe invariant (same contract as upstream C API).

`Session::push` events are serialized with the exact upstream JSON schema:
`[{"type":"commit","words":[...]}, {"type":"partial","open":[...],"tail":[...]}, ...]`. Kotlin
parses with `NativeEventParser` (internal minimal JSON parser) into typed events.
For `Transcription::next()`, Rust returns words JSON `[...]` or null.

JNI array transfer: `JNIEnv::get_float_array_region` into a Rust `Vec<f32>` (one copy; cost
negligible vs inference). No `GetPrimitiveArrayCritical` held across inference to avoid blocking
GC. Strings returned via `JNIEnv::new_string` (UTF-8/CESU-8 safe). Exceptions: JNI functions
never throw Java exceptions directly; they return null/empty or a sentinel string and the Kotlin
bridge throws typed Kotlin exceptions — simpler and uniform. Panic safety: each exported function
runs `std::panic::catch_unwind(AssertUnwindSafe(...))` and maps panic to an error result.

### 4.3 Options and threading

- Models loaded with `Models::load_file(asr, vad)`, `set_para_file`, `set_threads(n)`.
- Thread pinning: `nativePinCurrentThreadToBigCores()` reads
  `/sys/devices/system/cpu/cpu*/cpu_capacity`, selects cores with capacity ≥ 90% of max, calls
  `sched_setaffinity(0, ...)`, returns count (0 on failure/non-Linux). The Kotlin worker thread
  calls this once before loading models when threads=auto; `set_threads(bigCount)`.
- Session options: clock = `std::time::Instant`-based monotonic seconds; `beam` (0=default 4,
  1=greedy); `low_cpu`.
- `Transcription` built with `beam.max(1)`.
- Context biasing: session/file `set_context([(title,2.0),(caption,1.3),(description,1.0)], score)`
  and `set_context_phrases` exposed as optional config.

### 4.4 Resampler

Streaming band-limited resampler in `resample.rs`: windowed-sinc (Kaiser/Hann) polyphase
low-pass with 32 taps per phase, cutoff 0.45 × min(1, 16k/src) cycles/sample, stateful history
for chunk continuity; passthrough when source rate is 16 kHz; handles 4–192 kHz. Pure Rust,
deterministic, unit-tested (impulse response, sine aliasing suppression, continuity across chunk
boundaries, length). Kotlin `Resampler` wrapper calls it on the native worker.

## 5. Audio decoding and capture

- **WAV parser** (`WavDecoder`, pure Kotlin): RIFF/WAVE chunks, PCM 8-bit unsigned, 16/24/32-bit
  signed LE, IEEE float 32/64, extensible format tag 0xFFFE, mono/stereo/multichannel → mono
  average, chunks of 1600 frames. Rejects malformed headers with `TinyAsrException.AudioDecode`.
- **Platform decoder** (`MediaCodecDecoder`): `MediaExtractor` selects first audio track,
  `MediaCodec` async? no — synchronous loop `dequeueInputBuffer/dequeueOutputBuffer`, feeds
  extractor samples, reads `INFO_OUTPUT_FORMAT_CHANGED` to learn sample rate/channel count,
  converts PCM16 output to mono float (handles channel count changes and PCM_FLOAT output if
  codec emits it? MediaCodec decoders output PCM16 (`ENCODING_PCM_16BIT`)); handles EOS
  `BUFFER_FLAG_END_OF_STREAM`. Releases codec/extractor in `finally`.
- **Selection**: extension/magic check → WAV parser for `.wav`; else MediaExtractor path. On
  emulator, MediaExtractor supports AAC/MP3/Opus/FLAC/Vorbis/AMR. Tests cover WAV on JVM and
  AAC/MP3 (generated with host ffmpeg, pushed to emulator) on instrumentation.
- **Capture**: `MicCapture` with `AudioRecord.Builder`; `MediaRecorder.AudioSource.VOICE_RECOGNITION`
  if available else `MIC`; 16 kHz mono PCM16; buffer = max(minBuffer, 4×chunk); loop `read(short[])`
  with cancellation; convert to float chunk (320 samples = 20 ms) and send to pipeline channel.
  Errors (init failure, read error) become `TinyAsrException.AudioDecode`/`TinyAsrException.Inference`; permission
  checked before starting.
- **Native 16 kHz requirement**: all recognition audio is mono float32 16 kHz in [-1,1].

## 6. Data flow diagrams

### 6.1 Explicit-language file transcription

```
Uri ──open──► AudioDecoder ──PCM16 mono raw──► Float mono ──► Rust resampler ──► 16k f32 chunks
                                                                                  │
        ┌─────────────────────────────────────────────────────────────────────────┘
        ▼
 Native Transcription.push(chunk) ──► Rust Transcription (bounded window, VAD, EOU, full-context)
        │ every chunk: while (next() != null) words ──► Kotlin accumulator ──► progress callback
        ▼
 finish() ──► drain ──► TranscriptionResult(text, words, segments, language, duration)
```

### 6.2 Auto live transcription

```
AudioRecord ─► chat channel (bounded) ─► pipeline coroutine
                                            │ pre-roll buffer (≤32 s) + native Lid.detect/speech
                                            │   thresholds (1s/.85, 2s/.75, 5s/.6, 10s/.6, 20s/.6)
                                            ▼
                                    LanguageDetected(lang,p) ─► ModelManager.ensure(pack) if missing
                                            │ (DownloadProgress events while buffering continues)
                                            ▼
                              worker: Models.load_file + Session.new(lang)
                                            │ push pre-roll, then live chunks
                                            ▼
                     events ──► NativeEventParser ──► AsrEvent.Partial/Commit/Replace/Eou
                                            │ stop() → Session.finish → final Commit/Replace
                                            ▼
                                       AsrEvent.Completed(result)
```

## 7. Concurrency and lifecycle

- Single-thread `NativeWorker` owns all native handles; Kotlin facade uses `Mutex` for engine
  state transitions. A `transcribe` in progress and a live session serialize on the worker, so
  native objects are never accessed concurrently.
- Model pack ownership: one `LoadedPack(pack, modelsHandle, paragraphing)` at a time. Language
  switches load the new pack then free the old handle; live/file/prepare mutual exclusion guarantees
  no session or file borrows the handle being replaced. `EngineCoordinator.close()` cancels the
  live session/jobs, waits for their cleanup off the caller thread, then frees LID/models on the
  worker.
- Cancellation is cooperative at chunk boundaries and before/after native calls; large native
  calls (`Session.push` 20 ms chunk, `Transcription.push` ~1600 samples) are short (~ms), so
  cancellation latency is bounded by one chunk; `Transcription.finish()`/final decode is not
  interruptible inside upstream — cancellation takes effect right after it returns; we mark
  handles freed in `finally` on the worker.
- No `GlobalScope`; engine owns a `SupervisorJob` + dispatcher for pipelines, cancelled on close.

## 8. Build/packaging architecture

- Gradle modules: `:library` (Android library `com.tinyasr.android`, AAR), `:sample` (app),
  `:consumer-test`? external standalone Gradle project under `consumer-test/` (not in root
  settings) that resolves the locally published AAR via `mavenLocal()` and later JitPack.
- Library `jniLibs` contains prebuilt `.so`; no NDK/CMake in Gradle build. Host native build is
  a Gradle task/cargo invocation used for JVM tests (not for AAR).
- Catalog JSON copied into library Java resources by Gradle task from `catalog/`.
- See `docs/BUILD_DESIGN.md` for exact toolchain/publishing architecture.

## 9. Alternatives considered (summary; details in DECISIONS.md)

- Direct use of upstream C ABI via `ProcessBuilder`/JNI C shim: rejected (JSON, copies, no LID
  file load, extra layer).
- Background `Service`/WorkManager for downloads: rejected (library should not own app lifecycle;
  suspend API + foreground app in sample).
- FFmpeg audio decoding: rejected (10+ MB per ABI, licensing, unnecessary for common formats).
- Room/DataStore for model state: rejected (a few files + metadata; file-system state is enough).
- Hilt/Koin: rejected (no DI needed).
- Separate Gradle modules per layer: rejected for a small library (single module with packages).
