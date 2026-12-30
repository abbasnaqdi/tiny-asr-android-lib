# Requirements

Status: Phase 2. Each requirement has an identifier and is traceable to tests/design docs or is
explicitly marked unsupported. `[M]` = mandatory, `[O]` = optional enhancement, `[X]` = not
supported by upstream at pinned revision.

## 1. Functional requirements

### 1.1 Language support

- **FR-LANG-1 [M]** Support every language/variant genuinely present in the 38 official upstream
  ASR pack files at revision `c2e03f2`: 100 runtime codes, 94 distinct codes, 73 base languages.
  The catalog is generated from the model headers, not from file names.
- **FR-LANG-2 [M]** Represent script variants (`zh-Hans`, `zh-Hant`, `sr`/`sr_latn`, `uz-Latn`,
  `uz-Cyrl`, `uz-Latin-Russian`, `ja`/`ja-Hira`/`ja-Kana`, `hi`/`hi-Deva`, `mr`/`mr-Deva`,
  `no-Bokmål`/`no-Nynorsk`, 12 Arabic codes, `ku-Kurmanji`/`ku-Sorani`) as distinct catalog
  entries selectable by code.
- **FR-LANG-3 [M]** Language selection is extensible: a value class (`Language`) with a dynamic
  `Language.of(code)` factory plus named constants; not a restrictive enum. Accepts upstream
  codes, case-insensitive, `_`/`-` normalized, and plain base codes resolved to the model's
  first variant.
- **FR-LANG-4 [M]** `Language.AUTO` selects spoken language identification (TinyLID) at runtime.
- **FR-LANG-5 [M]** Catalog exposes for every language: code, BCP-47 tag, base language, script,
  English display name, native name, pack id, writing rules (`units`, `ends`, `fullStop`,
  `ownCharacters`), and default-for-base flag.
- **FR-LANG-6 [M]** Shared codes resolve to a canonical pack (`en -> en-ru-uk`, `fa -> fa`,
  `bn -> bn`); advanced API allows selecting a specific pack by id.
- **FR-LANG-7 [M]** Selecting one language downloads only its pack plus required shared runtime
  assets (`vad`; `tinylid` only for Auto; `tinypar` optional/prefetched).
- **FR-LANG-8 [X]** Universal code-switching, multi-language output in one session, or LID
  script-variant detection is not supported upstream and must not be claimed.

### 1.2 Model catalog and management

- **FR-MODEL-1 [M]** A reliable registry (`catalog/tinyasr-catalog.json`) containing pack
  metadata: id, format (TZF3–TZF7), architecture, chunk ms, language codes, gzip/raw size,
  HF gzip SHA-256, raw SHA-256, VAD thresholds, download file; components: VAD, TinyLID (with
  language list, map to ASR variants, unsupported list), TinyP.
- **FR-MODEL-2 [M]** Registry reproducibility tool `tools/build_catalog.py` compares local catalog
  with upstream model files (`--check`) and with pinned Hugging Face metadata (`--check-upstream`).
  CI runs `--check-upstream`; `--check` requires a local upstream checkout.
- **FR-MODEL-3 [M]** `ModelManager` operations: catalog query, installed state, ensure/install a
  pack or component, delete, import from local file/stream/assets, prefetch optional models, total
  cache size.
- **FR-MODEL-4 [M]** Downloads use the immutable HF revision URL; progress reporting; cooperative
  cancellation; temp `.part` files; resume via HTTP Range when possible; SHA-256 verification;
  atomic rename into the final location only after verification and gzip decompression; corrupt
  asset detection and recovery; insufficient storage check; offline operation when installed;
  concurrent request deduplication (one download per asset).
- **FR-MODEL-5 [M]** Never replace a valid installed asset with an incomplete download.
- **FR-MODEL-6 [M]** Only inference runtime assets are downloaded; checkpoints/training files are
  never requested.
- **FR-MODEL-7 [O]** Optional bundling for first-launch offline use via `importFromAssets`.

### 1.3 Automatic language identification (TinyLID)

- **FR-LID-1 [M]** Real spoken language identification using the official TinyLID model and
  Silero VAD speech filtering; never a fake default language.
- **FR-LID-2 [M]** Returns detected language code mapped to an ASR variant and confidence.
- **FR-LID-3 [M]** If LID identifies a language with no ASR model (`ca`, `ne`, `sw`, `tl` or
  `other`), return an explicit typed outcome/error identifying the detected code.
- **FR-LID-4 [M]** File transcription: buffer a bounded prefix (≤60 s, ~3.8 MB) of decoded audio,
  run LID on it, then resolve/load the pack (downloading if needed) and transcribe the whole file
  including the buffered prefix.
- **FR-LID-5 [M]** Live transcription: bounded pre-roll buffer; progressive confidence checks
  (speech seconds vs confidence thresholds, adapted from the official web demo: 1 s/0.85,
  2 s/0.75, 5 s/0.6, 10 s/0.6, 20 s/0.6); no unbounded queues; initial audio is replayed into
  the recognition session once the language is locked; model load/download latency is covered by
  the bounded buffer; emit language-detected and model-preparing events.

### 1.4 Public Kotlin API and lifecycle

- **FR-API-1 [M]** Minimal basic usage:
  ```kotlin
  val asr = TinyAsr.create(context) { language = Language.PERSIAN }
  asr.prepare()
  val result = asr.transcribe(uri)
  println(result.text)
  ```
- **FR-API-2 [M]** Suspend functions for prepare/transcribe; `Flow<AsrEvent>` for live sessions;
  typed result (`TranscriptionResult`, `TranscriptionWord`) and typed errors
  (`TinyAsrException` sealed hierarchy); no native pointers/handles in public API.
- **FR-API-3 [M]** Strong lifecycle: `CREATED -> PREPARING -> READY -> ACTIVE -> CLOSED`; methods
  validate state and throw typed errors; `close()` is idempotent and releases native resources;
  active sessions are cancelled on close.
- **FR-API-4 [M]** Advanced configuration with sensible defaults: language, pack override,
  threads/auto CPU pinning, beam width, low-CPU mode, paragraphing toggle, VAD thresholds
  (model defaults), context biasing hints, model storage directory, download base URL override for
  testing/mirrors, audio capture settings.
- **FR-API-5 [M]** Lifecycle/errors cover: native load failure, unsupported ABI, unsupported
  language, missing model, download failure, corrupt asset, incompatible model, audio decode
  error, invalid input, permission required, storage exhausted, inference failure, concurrent
  access/closed use, cancellation.
- **FR-API-6 [M]** No audio or transcript logging by default.

### 1.5 Live microphone transcription

- **FR-LIVE-1 [M]** Capture mono PCM via `AudioRecord` (`VOICE_RECOGNITION` preferred, fallback
  `MIC`), request 16 kHz, convert PCM16→float [-1,1], handle device failure and permission errors.
- **FR-LIVE-2 [M]** Event stream: partial updates (`open`/`tail` words + combined text),
  committed words, paragraph replace, end-of-turn diagnostics, language detected, model
  preparing/download progress, completed result, error.
- **FR-LIVE-3 [M]** Stop → flush native `finish()`, emit final committed/replaced text, complete
  flow; cancel → stop capture, free native session, bounded buffer cleanup.
- **FR-LIVE-4 [M]** Bounded buffering with backpressure/loss policy: capture ring buffer is
  bounded; worker serializes native calls; no main-thread work; dedicated single-thread worker
  per engine (avoids thread oversubscription and keeps CPU affinity).
- **FR-LIVE-5 [M]** Pause/resume: upstream has no pause; implement as capture pause with silence
  injection? **Not supported** — pause means stop; documented. (Upstream streaming state cannot be
  suspended without feeding audio.)
- **FR-LIVE-6 [M]** Developer requests `RECORD_AUDIO`; library checks grant and throws
  `TinyAsrException.PermissionRequired`.

### 1.6 Audio file transcription

- **FR-FILE-1 [M]** Accept `android.net.Uri` (content/file), `java.io.File`, and `InputStream`
  (bounded copy to cache temp file). Validate readability/size and emit typed errors.
- **FR-FILE-2 [M]** Decode audio using Android `MediaExtractor` + `MediaCodec` (no FFmpeg) for
  common containers/codecs available on the device (AAC/M4A, MP3, Opus/OGG, FLAC, AMR-NB/WB,
  Vorbis, PCM WAV), plus a dependency-free Kotlin WAV parser (PCM 8/16/24/32 and IEEE float,
  mono/stereo) usable on JVM tests and for uncompressed files.
- **FR-FILE-3 [M]** Convert arbitrary channel layout to mono, resample to 16 kHz with an
  anti-aliased streaming resampler (native Rust windowed-sinc polyphase filter; passthrough for
  16 kHz), convert to float32.
- **FR-FILE-4 [M]** Stream decoding → bounded native `Transcription`; forward decoded PCM in
  chunks; drain decoded word pieces; report progress (0..1) from decoded samples consumed over the
  known duration; support cancellation, releasing native objects and temp files.
- **FR-FILE-5 [M]** Long recordings: bounded audio memory — native sliding window (`~2–3 MiB`),
  chunked decoder and bounded LID prefix buffer (60 s); never load full recording audio into RAM.
  (Returned word/segment lists and text necessarily grow with transcript length.)
- **FR-FILE-6 [M]** Output: full text, words with start/end seconds and `join`, detected/selected
  language, duration; segments = pieces (word groups) as emitted by upstream.
- **FR-FILE-7 [X]** Forced alignment/word-level timestamps for arbitrary formats not supported by
  the platform are unavailable; timestamps come from upstream tokens/VAD spans as provided.

### 1.7 Advanced recognition features

- **FR-ADV-1 [M]** Expose where supported: beam width, low-CPU mode, paragraphing (`tinypar`),
  streaming + full-context second pass (automatic upstream behavior), VAD thresholds (per model,
  from file), EOU events, TinyLID, word timestamps, segment grouping, thread count, pack
  selection, context biasing (title/description/caption + explicit phrases).
- **FR-ADV-2 [M]** Do not invent options; every exposed option maps to an upstream API.

## 2. Non-functional requirements

- **NFR-1 [M] Android compatibility**: minSdk 26, compileSdk 37 (minor 1), targetSdk 37; no
  Google Play Services dependency; no AndroidX Compose dependency in the library module.
- **NFR-2 [M] ABIs**: `arm64-v8a`, `armeabi-v7a`, `x86_64` packaged in the AAR; `x86` not supported
  (Rust/NDK tier 3/deprecated and not required). All `.so` files ELF-verified for machine, Android
  API level, no unexpected `DT_NEEDED` beyond `libc/libm/libdl`.
- **NFR-3 [M] Native validation**: arm64-v8a runtime inference expected to work (compiled,
  SIMD paths verified in source), x86_64 verified on emulator; armeabi-v7a compiled + ELF
  validated, runtime unverified without ARMv7 hardware.
- **NFR-4 [M] Performance**: JNI crossings minimized (one call per audio chunk, one call per
  event batch); direct FloatArray transfer; no per-chunk model reload; model load once per pack;
  worker thread avoids oversubscription; optional big-core pinning + threads; no allocations
  proportional to recording length (bounded buffers).
- **NFR-5 [M] Memory**: document actual measured host RSS and sizes; one pack loaded at a time
  by default; evict previous pack when language changes (old native handle freed after sessions
  done); LID model loaded only for Auto.
- **NFR-6 [M] Privacy/security**: all inference on device; no network except pinned HTTPS HF
  downloads; no audio/transcripts logged or sent; downloaded assets are data validated by
  SHA-256+gzip+magic checks and never executed; catalog and URLs immutable/pinned; supports
  clearing cache and deleting models.
- **NFR-7 [M] Reliability**: no resource leaks (`Closeable` native handles, `try/finally`),
  cancellation-safe, idempotent close, defensive validation on every JNI boundary, panics caught
  and converted to typed errors at the boundary (panic=unwind profile with `catch_unwind`).
- **NFR-8 [M] Maintainability**: zero third-party runtime dependencies in Kotlin library (only
  kotlin-stdlib + coroutines), Rust wrapper with locked dependencies, single catalog source,
  clear package boundaries, documented decisions.
- **NFR-9 [M] Testing**: unit tests (Rust + JVM Kotlin with real host-native JNI), Android
  instrumentation tests on the x86_64 emulator (real `.so` loading, model load, inference, audio
  decode, UI tests), TDD Red→Green→Refactor records, coverage measured per module/metric.
- **NFR-10 [M] Coverage**: target 100% line/statement/function/branch for first-party production
  code per module; only generated/compiler-only code excluded with explicit justification.
  Honest reporting of unavoidable measurement limits (e.g. Android framework glue, JNI dispatch).
- **NFR-11 [M] Documentation**: README for consumers + maintainers, complete manual build
  instructions verified by executing commands, deep technical docs, catalog/language tables,
  API docs, testing, coverage, publishing.
- **NFR-12 [M] Packaging/JitPack**: AAR contains `.so` for all ABIs + catalog resource; consumer
  does not need Rust/NDK; JitPack-compatible Gradle build; clean external consumer project
  verified against locally published AAR; GitHub repo/CI/release prepared, pushed only when
  credentials permit and verified.
- **NFR-13 [M] Licensing**: Apache-2.0 LICENSE for project, NOTICE with upstream engine/models
  (Apache-2.0), YODAS v3 CC BY 3.0 attribution, Silero VAD MIT, test samples license (FLEURS
  CC BY 4.0), dependency licenses documented.
- **NFR-14 [M] No fabricated claims**: unverified ABI/runtime/JitPack status reported explicitly.

## 3. Dependencies between requirements

- FR-LANG/FR-MODEL feed FR-LID and FR-FILE/LIVE (language pack resolution).
- FR-API-3 depends on native lifetime model (NATIVE_DESIGN).
- FR-LIVE-5 is unsupported; sample app exposes start/stop only.
- FR-FILE-2 Android Decoder cannot run on JVM; WAV parser + seam cover JVM tests; MediaExtractor
  path verified on emulator.
- Coverage target depends on tool support: Kover/JaCoCo + cargo-llvm-cov; see COVERAGE_STRATEGY.
- NFR-12 GitHub publication depends on available credentials (SSH + token present in this
  environment; public repo creation is authorized by the task).

## 4. Acceptance criteria summary

1. Library builds as AAR with 3 ABIs and catalog resource; clean consumer compiles and loads native.
2. Host JVM + emulator tests prove real native model load, LID, streaming session and file
   transcription in English, Persian and additional packs.
3. Catalog matches HF pinned revision (CI check).
4. Sample app runs real features, passes UI tests, screenshots inspected in light/dark/LTR/RTL.
5. All docs exist, are consistent with implementation, and every manual build command was run.
6. Coverage report generated per module/metric with honest numbers.
