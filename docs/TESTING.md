# Testing and Coverage Report

All commands below were executed on the development host. This file records
what exists, what was verified, and the honest measured coverage and gaps.

## 1. Test suites

| Suite | Location | Count | Tooling |
| --- | --- | --- | --- |
| Kotlin JVM unit tests | `library/src/test/kotlin/com/tinyasr/android/` | **76 tests** | JUnit4 + kotlinx-coroutines-test; real host `libtinyasr.so` + real model fixtures |
| Rust unit tests | `native/src/*.rs` (`#[cfg(test)]`) | **15 tests** | `cargo test --locked` |
| Rust real-model integration tests | `native/tests/engine_models.rs` | **4 tests** | `cargo test --release --locked -- --include-ignored` with cached models (skipped when absent) |
| Library Android instrumentation | `library/src/androidTest/kotlin/com/tinyasr/android/AndroidNativeIntegrationTest.kt` | **6 tests** | `androidx.test` on API 34 x86_64 emulator (real packaged `.so`, models, codecs, mic) |
| Sample Compose UI tests | `sample/src/androidTest/kotlin/com/tinyasr/sample/SampleScreenTest.kt` | **17 tests** | `createComposeRule`, semantics tags, RTL, dark theme, all states |
| Sample activity & ViewModel tests | `MainActivityTest.kt` (3), `SampleViewModelInstrumentedTest.kt` (1) | **4 tests** | `createAndroidComposeRule`, real engine + models on emulator |
| Sample JVM unit tests | `sample/src/test/kotlin/com/tinyasr/sample/HelpersTest.kt` | **3 tests** | JUnit4 |
| External consumer tests | `consumer-test/app/src/androidTest/...` | **2 tests** | Independent Gradle app resolving the locally published AAR (`mavenLocal`) |

### What the tests actually cover

- **Library JVM (76)**: JSON parser edge cases; catalog (38 packs / 100 entries /
  94 codes / 73 bases / 79 LID classes / mappings / component sizes / HF
  revision); language resolver (case, `_`/`-`, base codes, pack override,
  defaults `en→en-ru-uk`, `fa→fa`, `bn→bn`); native event parsing; text
  assembly (joins, newlines, CJK); WAV decoder (PCM 8/16/24/32, float 32/64,
  extensible, stereo/8-bit, unknown/odd chunks, truncation, slow streams,
  malformed headers); model store/installer (SHA gzip + raw, atomic install,
  corrupt/truncated/oversize, existing valid file preserved, meta corruption,
  deep verify); downloader against a local `HttpServer` (progress, resume via
  Range, ignore-Range restart, 404/500, redirects, redirect loop, missing
  Location, 416 recursion, oversize, SHA mismatches, corruption recovery,
  concurrent dedup of 8 callers → 1 request, cancellation mid-download,
  offline/insufficient storage, install from file/stream/assets); `WavDecoder`
  and `JSON`; `FloatBuffer`, `NativeWorker`; real JNI bridge (`NativeBridgeTest`)
  with invalid handles/slices/arrays and real models; **real file transcription**
  (`EngineFileTest`) Persian + English via real native, language switch pack
  eviction and back, AUTO LID (fa/en), paragraphing on/off, missing tinypar,
  empty/silent audio, errors/lifecycle/close idempotence, missing-model offline
  prepared/unprepared, cancellation mid-transcription with engine reuse; **real
  live pipeline** (`LivePipelineTest`) explicit feed, graceful stop, partial
  target text, busy rejection, cancel + re-listen, AUTO detection + `ModelPreparing`,
  AUTO no-speech error, AUTO unsupported Catalan error, permission/missing
  capture/invalid options, close during live, capture factory errors, 8 kHz
  capture resampled natively, invalid language; `LidMappingTest`; multilingual
  validation (`MultilingualHostTest`); real `ModelManager` file downloads
  (`ModelManagerTest`); error mapping (`ModelIncompatible`, `UnsupportedLanguage`).
- **Library instrumentation (6)**: native library load/version/pinning on the
  device ABI; public API `TinyAsr.create` prepare + Persian file + AUTO English
  file with LID on emulator; typed errors for bad language/file/streams;
  MediaCodec decoding of AAC/MP3/Opus(48 kHz)/FLAC + full transcription of AAC,
  Opus (native resampler path), MP3 via `InputStream` (temp cleanup verified),
  `content://` URI via `FileProvider`, `file://` URI; `RECORD_AUDIO` denial via
  Context wrapper + real `AudioRecord` start/read/close + real live session
  start/cancel with the emulator microphone; `ModelManager` installFromFile
  (`tinypar` from device file) / cache size / delete / offline error / public
  `createModelManager`.
- **Sample UI (17)**: initial empty state/brand/actions + callbacks; explicit
  language pill; preparing determinate/indeterminate + disabled record; error
  banner retry/dismiss (with and without Failure); recording partial/stop/open
  disabled; recording empty; file progress determinate/indeterminate + disabled
  actions; RTL/LTR transcript layout direction; clear callback; detected chip;
  language sheet auto row, search by code (uz-cyrl), search by native name
  (فارسی) with installed+size subtitle, no results, clear search, select
  callbacks; settings switches/steppers/cache/clear/about; stepper lower bounds;
  dark theme + Persian text.
- **Sample activity (3)**: launch empty state, open language sheet + search
  Persian row, open settings sheet.
- **Sample VM device test (1)**: real `SampleViewModel` + engine + models:
  initial cache info; select Persian → prepare → transcribe FLEURS fa file →
  «سند»; clear; switch AUTO → prepare → transcribe en file → detected English;
  settings changes recreate engine/re-prepare; missing file error + dismiss.
- **Consumer (2)**: resolves the locally published AAR from `mavenLocal` (run
  `./gradlew :library:publishToMavenLocal` first), loads packaged native
  lib on emulator, prepare + transcribe Persian file; catalog + error via public
  API.
- **Multilingual host test**: real inference + script + word assertions for
  fa/en/zh-Hans/ja/de/ar/hi when fetched, zh-Hans/zh-Hant variant switching,
  and LID correctness for en/fa/ja/de/ar/hi/zh (all 7 matched).

## 2. TDD record (RED → GREEN → REFACTOR)

Production implementation was written test-first per module; representative
recorded RED states and final GREEN runs:

1. **Rust wrapper**: first wrote `event.rs`, `resample.rs`, `affinity.rs` tests
   against `todo!()` stubs → `cargo test`: **11 failed** ("not yet implemented").
   Implemented modules (fixing two test expectations that misunderstood f32
   rounding and FIR warm-up) → **15/15 passed**. Later added real-model
   integration tests (`engine_models.rs`, 4 passed) exercising `Models`,
   `Session`, `Transcription`, TinyLID, resampler through the Rust layer.
2. **Kotlin catalog/JSON/resolver/text/events**: wrote `JsonTest`,
   `CatalogTest`, `EventAndTextTest` first → compilation **RED** (unresolved
   internal APIs, 0 tests run). Implemented parser/catalog/resolver/assembler →
   3 assertion mismatches fixed in tests (trailing JSON bracket, CJK join flags,
   clipped string) → **9/9 passed**.
3. **WAV decoder**: wrote `WavDecoderTest` against missing audio package →
   compile **RED**; implemented decoder → fixed two fixture bugs (stereo buffer
   size, mono average expectation) → **15 total library tests passed**.
4. **Model manager**: wrote `ModelManagerTest` (download/install/corrupt/range/
   dedup/cancel/import) before implementation → compile **RED**; implemented
   store/installer/downloader/manager → fixed test-server fixture issues
   (malformed fake gzip sizes, delete removing `.part`) → **25 tests passed**.
5. **Engine & live**: wrote `NativeBridgeTest`, `EngineFileTest`,
   `LivePipelineTest` → compile **RED**; implemented JNI bridge, `NativeWorker`,
   `EngineCoordinator`, `FilePipeline`, `LivePipeline` → fixed real issues found
   by tests: JNI float-array bounds leaked a Java AIOOBE (moved bounds check
   before `get_float_array_region`), negative sentinel checks for
   `filePosition`/`lidSpeechSeconds`, live pipeline treating capture-end during
   model load as an error (changed to break + flush), live session slot not
   cleared on cancel (added `onClosed` callback), resampler 16 kHz eof flush,
   and test flakiness (wait for target word before stop). Final: **47 tests** at
   that stage, now **58** after extra coverage tests.
6. **Android layer**: implemented `AndroidAudioDecoder`, `MicCapture`,
   `AndroidEngine`; wrote instrumentation tests; fixed test runner issues
   (JUnit4 void methods, `pm revoke` killing the instrumentation process →
   Context wrapper denial check), then added native round-trip fixes
   (live Busy after cancel). Final **7/7** on emulator.
7. **Sample app**: wrote `HelpersTest` first → `isRtlText` first-strong rule
   mismatch fixed in test → green. Wrote `SampleScreenTest` (17) and
   `MainActivityTest` (3) and `SampleViewModelInstrumentedTest` first against
   the planned state model/screen API → implementation added merge-descendant
   semantics and fixed test expectations; final **21/21** on emulator.
8. **Consumer**: created independent Gradle project; fixed Kotlin metadata
   version (`org.jetbrains.kotlin.android` 2.5.0 on consumer classpath for AGP 9
   built-in Kotlin) and extension receiver qualification; **2/2** on emulator.

## 3. Running tests

```bash
python3 tools/fetch_test_assets.py smoke
./gradlew :library:testDebugUnitTest :sample:testDebugUnitTest
TASKS=":library:connectedDebugAndroidTest :sample:connectedDebugAndroidTest" tools/run-instrumented-tests.sh
(cd consumer-test && ./gradlew :app:connectedDebugAndroidTest)
tools/build-all-abis.sh
tools/verify-aar.sh
```

### Multilingual validation results (host, real FLEURS clips, 4 threads)

| Language | Output | LID |
| --- | --- | --- |
| fa | این سند بر اساس این درز اطلاعاتی است و به اختلاف مرزی مربوط می‌شود که در آن فلسطین خواستار | fa 0.976 |
| en | However, due to the slow communication channels. Styles in the West could lag behind by 25 to 30 years. | en 0.929 |
| zh-Hans | 这并不是告别，这是一个篇章的结束，也是新篇章的开始。 | zh 0.970 |
| zh-Hant | 這並不是告別，這是一個篇章的結束，也是新篇章的開始。 | (variant) |
| ja | インターネットで敵対的環境構成について検索すると、おそらく現地企業の住所が出てくるでしょう。 | ja 0.984 |
| de | Für die besten Aussichten auf Hongkong sollten sie die Insel verlassen und zugegeben werden. | de 0.595 |
| ar | تشكلت في المحيط الأطلسي ليوم عاشر عاصفة مسماة لموسم الأعاصير الأطلسية، العاصفة شبه الاستوائية جيري. | ar 0.934 |
| hi | कुछ अणुओं में अस्थिर केंद्रक होता है जिसका मतलब यह है कि उनमें थोड़े या बिना किसी झटके से टूटने की प्रवृत्ति होती है. | hi 0.960 |

(German clip was trimmed at 10 s; its tail differs from the full FLEURS
sentence. Qwen/hi punctuation final mark came from the model.)

## 4. Coverage (measured)

Tools: JaCoCo 0.8.14 merged reports (`:library:jacocoMergedReport`,
`:sample:jacocoMergedReport`) combining AGP unit-test coverage and connected
instrumentation `.ec` data over original Kotlin class output; Rust via
`llvm-cov`/`llvm-profdata` (`tools/rust-coverage.sh`) over `native/src` with
cargo unit + real-model integration tests plus JVM JNI tests run against an
instrumented cdylib. Kover 0.9.11 also runs on unit tests (`koverXmlReportDebug`)
but does not merge Android instrumentation data, so JaCoCo is used for the
merged numbers.

| Module | Instruction | Line | Branch | Method | Function |
| --- | --- | --- | --- | --- | --- |
| Kotlin library (`com.tinyasr.android.*`) | 82.63% (19468/23560) | **90.21% (2331/2584)** | **72.55% (1160/1599)** | 82.91% (757/913) | — |
| Sample app (`com.tinyasr.sample.*`) | 86.78% (11302/13024) | **86.30% (970/1124)** | **61.38% (329/536)** | 86.30% (233/270) | — |
| Rust wrapper (`native/src`) | — | **90.70% (751/828)** | — | — | **91.34% (116/127)**; regions 88.08% (1271/1443) |

Per-package line/branch (library merged): `internal/audio` 86.3%/69.9% (316/366,
197/282), `internal/pipeline` 79.7%/54.2% (141/177, 65/120), `com.tinyasr.android`
(public API) 94.5%/80.8% (394/417, 59/73), `internal/platform` 88.9%/50.0%
(32/36, 12/24), `internal` 89.9%/73.7% (1017/1131, 615/835), `internal/model`
94.3%/80.4% (431/457, 213/265). Rust files: `resample.rs` 98.1%, `engine.rs`
93.9%, `jni_api.rs` 91.6%, `affinity.rs` 91.7%, `event.rs` 75.5%.

Reports: `build/reports/coverage/summary.{md,json}`, `library/build/reports/jacoco/merged/`,
`sample/build/reports/jacoco/merged/`, `build/reports/coverage/rust-coverage.{txt,json}`.

### Honest gap statement (100% target)

The project target is 100% line/branch/function coverage with no exclusions.
**Measured first-party coverage is currently below that target** (see table).
Remaining uncovered code is concentrated in:

- Error-path branches in `FilePipeline` (overflow/truncation/slow LID/null
  guards), `EngineCoordinator` (job cancellation/close races, some failure
  mappings), `LivePipeline` (overflow & concurrent-load branches, cancel during
  load), `MediaCodecDecodedAudio`/`AndroidAudioDecoder` (device-specific format
  branches/timeouts/stalls/`InputStream` guards), `MicCapture` fallback source
  paths, `Downloader` (some HTTP error/redirect branches), `Json` (malformed
  input branches), `WavDecoder` (truncated/float edge branches).
- Rust: untested error branches in `engine.rs` (some context-hint/error paths)
  and `event.rs` (some serialization/escape paths), `jni_api.rs`
  null/panic/error paths; `affinity.rs` failure fallbacks.
- Sample: Compose generated/UI branches, error/retry paths of ViewModel during
  live preparation download (real network during test avoided), settings-change
  guards while recording/transcribing, `clearModels` on writable storage,
  `onCleared` edge, sheet dismiss callbacks, content descriptions, some
  `SampleScreen` branches (file picker launch, permission launcher).

No files, JNI, or error paths were excluded from measurement; only
compiler/synthetic code is filtered by the tools themselves (Compose/JaCoCo
generated code is included in the raw numbers above). Closing to 100% requires
additional seam-based tests for the device/framework branches above; this is
tracked as unfinished work rather than masked with exclusions or lower
thresholds. `tools/coverage-policy.json` enforces a **non-regression floor**
equal to roughly the measured baseline; it also prints non-blocking notes for
every metric below the 100% target.

## 5. Mutation testing (practical check)

Measured output is preserved in `docs/VERIFICATION.md`.

A lightweight mutation script `tools/mutation_check.sh` performs targeted
source mutations and verifies the test suite catches them:
- Kotlin `LanguageResolver.eq` forced to `false` for `-`/`_` equivalence →
  `CatalogTest` must fail.
- Kotlin `ModelInstaller` SHA comparison inverted (accept mismatch) →
  `ModelManagerTest` must fail.
- Rust `event::push_fixed` rounding changed → `cargo test` must fail.
- Rust `resample` passthrough returns empty → `cargo test` must fail.

(Results are printed by the script; each mutant is restored afterwards.) A
full PIT/cargo-mutants run was not installed in this environment; these
targeted mutants verify the core invariants are enforced by tests.

## 6. Verification evidence

Command outputs, test counts, multilingual transcripts, performance/memory
measurements, mutation results and coverage summaries are captured in
[`docs/VERIFICATION.md`](VERIFICATION.md).

## 7. Environment limitations

- No physical ARM device was available: `arm64-v8a` and `armeabi-v7a` binaries
  are compiled and ELF-verified but **not runtime-executed**. Emulator is
  x86_64 API 34.
- JVM unit tests run on x86_64 Linux (host native library); Android-specific
  code is covered by emulator instrumentation.
- Compose UI tests verify semantics/layout; visual QA was done with emulator
  screenshots (`docs/screenshots/`) inspected manually in light/dark and
  Persian RTL/English LTR.
- MediaCodec format support depends on device codecs; verified formats on the
  emulator: AAC/M4A, MP3, Opus/OGG (48 kHz output), FLAC, PCM WAV.
