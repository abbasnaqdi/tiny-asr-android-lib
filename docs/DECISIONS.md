# Architecture Decision Records

Each record: context → options → decision → consequences. Evidence classification:
V = verified in source/docs, T = tested, I = inferred, U = unknown.

## ADR-001 Native integration: Rust JNI wrapper over cdylib (V)

- **Context**: upstream provides an rlib/staticlib crate and a C ABI (`c-api`) that speaks JSON
  and copies model bytes; Android needs a `.so` per ABI loaded via JNI.
- **Options**: (a) C ABI staticlib + C JNI shim; (b) own Rust cdylib exposing JNI using the
  typed Rust API; (c) UniFFI/Kotlin-Native; (d) subprocess/native activity.
- **Decision**: (b). `native/` crate depends on vendored upstream by path with `std`, exports
  thin JNI functions, does typed work in a pure-Rust `engine` module. JNI dependency `jni 0.22.5` (`EnvUnowned` + `Env`, panic-safe `with_env`)
  pinned in `Cargo.lock`.
- **Why**: avoids JSON tilde double-encoding overhead on push, uses `Models::load_file` streaming
  and `lid::Model::from_file`, keeps native types/ownership explicit, enables Rust unit tests
  and host-JVM integration tests against the same `.so`.
- **Consequences**: we maintain our own event serializer (mirroring upstream JSON schema) and
  JNI glue (~400 lines) with panic guards; upstream remain unmodified and updatable by
  re-vendoring.

## ADR-002 One language per recognition; AUTO is a LID pre-stage (V, upstream contract)

- **Context**: commit `39021c5` removed multi-language sessions; `Session::new`/`Transcription::new`
  require exactly one code.
- **Decision**: model `Language.Auto` separately from explicit codes; pipelines run TinyLID on a
  bounded prefix (file: ≤60 s; live: progressive until confident) then lock one language and
  start a single-language session. Never fake Auto with a default language.
- **Consequences**: live Auto needs pre-roll buffering; script variants are chosen by default
  (`zh -> zh-Hans`, `uz -> uz-Latn`) because LID cannot distinguish them; LID-only languages
  produce a typed error (`TinyAsrException.UnsupportedDetectedLanguage`) rather than a wrong guess.

## ADR-003 Language selection API: value class, not enum (V)

- **Decision**: `@JvmInline value class Language(val code: String)` with named constants and
  `Language.of(code)`; catalog-driven resolution accepts case-insensitive codes, `_`/`-` forms
  and base codes (first model variant). No `when` exhaustiveness needed.
- **Why**: 100 codes incl. variants; a sealed hierarchy or enum would block future packs and
  break consumers on catalog additions. Upstream accepts base codes for variants.

## ADR-004 Model distribution: pinned HF revision, lazy per-pack downloads, prebuilt `.so` (V)

- **Decision**: download runtime `.gz` files from
  `https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c…/models/<file>`; verify HF
  LFS SHA-256 (gzip) and raw SHA-256 after decompression; store uncompressed under app files;
  never bundle models in the AAR; commit prebuilt native `.so` for JitPack.
- **Consequences**: AAR stays small; explicit language downloads pack + VAD + tinypar (optional
  default on), Auto additionally downloads TinyLID; total ~31–40 MB per language; offline after
  first install; JitPack needs no Rust/NDK.

## ADR-005 Download implementation: `HttpURLConnection` + resumable installer (V/T)

- **Options**: OkHttp/ktor (extra ~1 MB+, version churn) vs JDK/Android `HttpURLConnection`.
- **Decision**: `HttpURLConnection` with manual redirects (HF redirects to CDN), Range resume,
  progress callback, cancellation, configurable base URL. SHA-256 + GZIP + raw SHA verified
  before atomic `ATOMIC_MOVE`; corrupt existing install is re-downloaded.
- **Consequences**: zero network dependency; tested on JVM against a local `HttpServer` and on
  Android in instrumentation tests (or emulator network).

## ADR-006 Audio decoding: platform MediaExtractor/MediaCodec + own WAV parser; no FFmpeg (V/T)

- **Decision**: pure-Kotlin WAV reader for PCM/float WAV; MediaExtractor/MediaCodec for
  AAC/M4A, MP3, Opus/OGG, FLAC, Vorbis, AMR on device; mono downmix in Kotlin; resample in Rust.
- **Why**: FFmpeg adds 10+ MB/ABI and LGPL/GPL concerns; platform decoders cover practical
  Android audio and are hardware accelerated; WAV parser gives deterministic JVM tests.
- **Consequences**: format support depends on device codecs (documented); no FLAC-on-JVM unit
  test (verified on emulator with MediaExtractor).

## ADR-007 Resampling in Rust, streaming polyphase FIR (V design, T)

- **Decision**: windowed-sinc polyphase resampler in `native/src/resample.rs`, stateful across
  chunks, exported via JNI; passthrough at 16 kHz. Kotlin never resamples in hot loops.
- **Why**: quality anti-aliasing matters for 44.1/48 kHz → 16 kHz ASR input; Rust is fast and
  already loaded; unit-testable deterministically.

## ADR-008 Threading: one native worker thread per engine + upstream threads (V/T)

- **Decision**: `NativeWorker` single-thread executor; all JNI calls for a `TinyAsr` instance run
  there. On Android, configure upstream built-in threads (`set_threads`) equal to big-core count
  after pinning worker via `sched_setaffinity`; auto = big cores (0 → 1). Expose `threads`
  override. Engine operations are mutually exclusive: file/prepare (`Busy` while live), live
  (`Busy` while file/prepare), model loads serialized by a mutex.
- **Why**: upstream objects are not thread-safe per object; single worker removes races and
  matches upstream affinity advice; avoids oversubscription; re-decoding/capture coroutines only
  hand off chunks.
- **Consequences**: concurrent transcriptions queue (documented); no concurrent access to one
  `Models`; exclusivity rules prevent freeing models while sessions/files use them.

## ADR-009 No external JSON/DI/DB dependencies (V)

- **Decision**: internal `Json` parser/writer for catalog + native events (~180 lines, fully
  unit-tested); `SharedPreferences`-free config (in-memory + optional sample persistence);
  model state from filesystem; manual dependency wiring.
- **Why**: minimal AAR, no transitive bloat or version conflicts, JVM-testable.

## ADR-010 Gradle/AGP/Kotlin stack (V from environment)

- **Decision**: latest stable versions as of 2026-12-31: Gradle 9.9.4 wrapper, AGP 9.5.3,
  Kotlin 2.5.0, Compose BOM 2026.12.00, core-ktx 1.20.0, activity-compose 1.13.1, lifecycle 2.11.1,
  coroutines 1.11.0, Kover 0.9.11, JaCoCo 0.8.16, jni 0.22.5, Rust 1.101.0; compileSdk
  37/minor 1, minSdk 26, targetSdk 37, JVM 17/21; dependencies pinned in
  `gradle/libs.versions.toml`.
- **Why**: these are the versions present in the offline-ish cache and proven by the sibling
  Android project in this environment; avoids risky downloads.
- **Test tools**: Kover (or JaCoCo) for Kotlin coverage — to be finalized after compatibility
  probe; `cargo test` + `cargo llvm-cov` (if llvm-tools unavailable, LLVM source-based coverage
  via `-Cinstrument-coverage` + `llvm-profdata/llvm-cov` checked at build time).

## ADR-011 Error model: sealed Kotlin exceptions; Rust returns error strings (V)

- **Decision**: Rust JNI endpoints never throw Java exceptions; they return `null`/empty or
  encoded error markers, and Kotlin maps them to a sealed `TinyAsrException` hierarchy.
  Cancellation uses kotlinx `CancellationException` unchanged. Native panics caught with
  `catch_unwind` (release profile `panic = "unwind"` in our root crate).
- **Consequences**: uniform error handling across JNI; a panic cannot abort the app; upstream's
  own `panic = "abort"` profile only applies when it is the root package (we are the root).

## ADR-012 Model caching: at most one ASR pack loaded; LRU(1) (V)

- **Decision**: `EngineCoordinator` keeps one loaded pack for the current language; switching
  language frees the old handle once its sessions finish. LID kept only when Auto is configured
  or used. `ModelManager` deletes/clears files independently.
- **Why**: each pack uses ~100 MB RAM in inference; loading all would be wasteful; upstream
  model load is ~1 s from file.

## ADR-013 Sample app architecture: single-activity Compose, MVVM state holder (V design)

- **Decision**: `MainActivity` + `TinyAsrViewModel` (AndroidViewModel-less, uses application
  context + `viewModelScope`), `StateFlow<UiState>`, sealed screen state (`Idle/Live/File`),
  Material 3 expressive-minimal design, no navigation library (single screen with sheets and
  bottom panes), no DI. See `docs/SAMPLE_APP_DESIGN.md`.
- **Why**: sample must be simple yet production-feeling; fewer dependencies and screens.

## ADR-014 Testing strategy: real native in JVM tests + emulator instrumentation (V/T)

- **Decision**: build host x86_64 `.so` and load it from JVM unit tests (`java.library.path`);
  no native mocks. Android-specific code (AudioRecord, MediaCodec, UI, AAR loading) tested with
  instrumented tests on the running API 34 x86_64 emulator. Downloader tested with a local
  `HttpServer`. Real speech test clips from FLEURS (CC BY 4.0) via an on-demand fetch tool, small
  committed fixtures for smoke tests.
- **Why**: JVM tests are fast and measure native integration; emulator tests cover the Android
  ABI and framework paths; avoids fake inference results.

## ADR-015 Licensing (V)

- **Decision**: our code Apache-2.0; upstream engine/model pinned revision is Apache-2.0
  (relicensed at ded454f; we do not use any earlier GPL revision); NOTICE records upstream,
  YODAS v3 CC BY 3.0, Silero VAD MIT, FLEURS CC BY 4.0 samples and Rust/Kotlin dependency
  licenses. `third_party/tinyasr/LICENSE` kept verbatim.

## ADR-016 Build reproducibility and JitPack (V design)

- **Decision**: vendor upstream source by pinned revision in `native/third_party/tinyasr` and
  lock our Cargo dependencies; commit `Cargo.lock`; commit ABI `.so` built by
  `tools/build-all-abis.sh` with pinned NDK r28c and `--locked`; verify locally via `./build.sh`
  catalog, Rust tests/coverage, Kotlin unit tests/coverage, AAR contents/ELF, and instrumented
  tests (when an emulator is available); JitPack builds the Gradle project only.
