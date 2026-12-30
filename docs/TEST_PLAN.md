# Test Plan

Status: Phase 4, defined before production implementation. Coverage strategy in
`docs/COVERAGE_STRATEGY.md`.

## 1. Test levels and tools (investigated for this environment)

| Level | Scope | Tooling | Runs |
| --- | --- | --- | --- |
| Rust unit | wrapper `engine`, `event`, `resample`, `affinity` parsing | `cargo test --locked` (built-in harness); optional mutation via `cargo-mutants` if installable | host |
| Kotlin JVM unit | catalog/language resolver, JSON parser, model store/installer, downloader (local `HttpServer`), WAV decoder, resampler wrapper, text assembly, event parser, engine coordinator (fake-free except seams), ViewModel logic | JUnit4 + `kotlinx-coroutines-test` (cached 1.11.0) | host JVM, `testDebugUnitTest` |
| Native JNI integration (JVM) | real host `libtinyasr.so` via `java.library.path`: load real model, transcribe real WAV, LID detection, streaming session, resampler, error paths | JUnit4 invoking `JniNativeBridge` through public-ish internal engine; real models downloaded/cached by test setup | host JVM |
| Android instrumentation | real `libtinyasr.so` x86_64 in emulator APK: native load, model load, file transcription (WAV + AAC/MP3 via MediaCodec), live pipeline with injected PCM + real AudioRecord init, `ModelManager` on device storage, downloader against loopback/real network, sample UI tests | `androidx.test.ext:junit 1.3.0`, `runner`, Compose `ui-test-junit4` (BOM 2026.12.00) | `emulator-5554` API 34 x86_64 |
| Sample UI | Compose semantics/interaction tests, state transitions, RTL, themes, error/loading states | Compose UI test + pure `SampleScreen` state tests | instrumentation |
| Visual verification | screenshots light/dark, fa/en, recording, results, sheets | `adb exec-out screencap` + manual inspection | emulator |
| Multilingual validation | real FLEURS clips per language; at least representative packs en/fa/ja/zh/de/ar/hi + all-pack validation tool | JVM native integration driver + FLEURS fetch tool | host |
| Performance/memory | model load time, first-result latency, RTF, peak RSS (host `/proc/self/status`, emulator `dumpsys meminfo`/RSS) | benchmark script/tests | host + emulator |
| Concurrency/cancellation | download dedup/cancel, pipeline cancel, concurrent ensure, close during active session | coroutines tests + instrumentation | both |
| Mutation (practical) | critical modules: `LanguageResolver`, installer verification, `WavDecoder`, event parser, resample | manual mutation check script or PIT/cargo-mutants if available; otherwise documented targeted mutation review | host |

## 2. TDD process (mandatory)

Every module follows Red → Green → Refactor:
1. Write failing test(s) defining the behavior before production code.
2. Run and capture the failure reason (recorded in `docs/TESTING.md` chronological log; each
   feature committed in test-first order where practical).
3. Implement the smallest correct code.
4. Run focused test → full module tests.
5. Refactor with green tests; measure coverage; add edge cases.

Test-first order planned:
1. Catalog JSON parser + `LanguageResolver` + catalog invariants.
2. `ModelStore` validation + `Installer` (gzip/sha/atomic) + `Downloader` (local HttpServer: progress, range resume, errors, cancellation, dedup).
3. Rust `event` serialization + `resample` + `engine` handle semantics (`cargo test`).
4. Kotlin `NativeEventParser`, `TextAssembler`, `Resampler` interface/passthrough.
5. JNI bridge + host native integration: model load error, real model transcribe (WAV), LID, session push/finish, resampler.
6. `WavDecoder` (formats, channels, truncation, errors).
7. `FilePipeline` (explicit, auto LID, progress, cancellation, long/bounded, errors).
8. `LivePipeline` / `ListeningSession` (events, stop, cancel, auto LID pre-roll, backpressure, permission).
9. `EngineCoordinator` lifecycle (`prepare`, language switch pack eviction, close during session, typed errors).
10. Android `MediaCodecDecoder`, `MicCapture` (instrumentation).
11. Sample app: ViewModel state tests → pure Compose screen tests → instrumented UI flows.
12. Native ABI builds + ELF verification + emulator runtime inference.

## 3. Detailed test cases

### 3.1 Catalog / languages
- Catalog parses: 38 packs, 100 entries, 94 distinct codes, 73 bases, 79 LID classes, 74
  supported mappings, unsupported `{ca, ne, sw, tl}`, defaults `{en→en-ru-uk, fa→fa, bn→bn}`.
- Every language row has non-blank display/native name, valid script, pack exists, code appears
  in pack language list.
- Resolution: exact codes; case-insensitive (`FA`), underscore/dash (`sr_latn`/`sr-latn`),
  base codes (`uz→uz-Latn`, `ku→ku-Kurmanji`, `no→no-Bokmål`, `hi→hi`, `zh→zh-Hans`);
  pack override; unknown/blank/invalid → `null` / `TinyAsrException.UnsupportedLanguage`.
- Shared code pack choice (`en`, `fa`, `bn`).
- LID mapping: all 78 LID languages covered; special mappings; unsupported detection.
- Native catalog JSON validation test: parse via Kotlin parser equals expected counts.

### 3.2 Model manager / downloader / installer
- Local `HttpServer` serving small fake asset payloads (constructed valid gzip of small files):
  - fresh download success → progress callbacks monotonic, final file bytes decompressed
    match, `.meta` written, `.part` removed, atomic.
  - resume: pre-existing `.part` → Range header sent, server 206, final verified.
  - server ignores Range (200) → restart cleanly.
  - SHA mismatch → `TinyAsrException.CorruptAsset`, no final file, part removed; existing valid file
    untouched.
  - raw SHA mismatch (valid gzip wrong content) → `TinyAsrException.CorruptAsset`.
  - truncated download/size mismatch → `TinyAsrException.ModelDownload`; IO error; HTTP 404/500;
    timeout (short test server delay).
  - cancellation mid-download → `CancellationException`, temp cleaned/kept per policy, no partial
    install.
  - concurrent `ensure` × 8 → one HTTP request (server counter), all callers get result/progress.
  - insufficient storage: fake space provider returns small → `TinyAsrException.InsufficientStorage`.
  - offline/networkAllowed=false: installed → ok; missing → `TinyAsrException.ModelMissing`.
  - corrupt installed file (wrong sha/meta) → re-download heals.
  - installFromStream/File/Assets: valid/invalid sha; wrong asset id → `TinyAsrException.InvalidInput`.
  - delete/clearAll/cacheSize accounting.
- Real HF download smoke (manual/instrumented, not default unit test): fetch `tinypar` (0.7 MB)
  from pinned URL, verify SHA, install.

### 3.3 Rust unit
- `event.rs`: all event types, escaping (`"`, `\`, control, UTF-8/emoji, Persian), float
  rounding/negative/non-finite, empty list, join flag.
- `resample.rs`: passthrough; up/down ratios (8k, 11.025k, 22.05k, 44.1k, 48k, 96k); sine
  amplitude; alias suppression; chunk boundary equivalence; eof tail; invalid rate.
- `engine.rs`: null/invalid handle safety (no crash, error); resampler invalid rates; lid error
  path on bogus file; `catch_unwind` wrapper unit test.

### 3.4 JNI integration (host, real native + real model fixtures)
Fixtures: models and FLEURS clips are cached under `~/.cache/tinyasr-android` (override with
`TINYASR_TEST_ASSETS`) by `tools/fetch_test_assets.py` (HF pinned + FLEURS partial extraction).
Required smoke assets (`fa`, `en-ru-uk`, `vad`, `tinylid`, `tinypar`, `en`/`fa` samples) are
asserted by the default tests; extra languages are run by `MultilingualHostTest` when present.
`native/tests/engine_models.rs` early-returns (passes) if its cached models are absent.
- `nativeVersion() == 10`; `nativePin...` returns ≥0 without crash; resampler native vs Rust
  expectations.
- Load models: valid file → handle; missing file → error string; corrupted bytes → error;
  wrong model magic → `ModelIncompatible`.
- Model languages list matches catalog for loaded pack; chunk ms matches.
- File transcription: Persian FLEURS clip (fa) → non-empty text containing expected keyword(s)
  from ground truth (case/diacritic tolerant threshold), words have monotonic-ish timestamps,
  `join` flags for zh; English clip (en) → expected words; detect language via LID on each clip
  → correct fa/en; Japanese/Chinese/German/Arabic/Hindi clips → pack loads and yields non-empty
  output with script-appropriate characters (validating all key language families).
- LID: English/Persian clips detected; silence/noise → `null` (no speech); unsupported LID
  language simulation (Catalan clip) → detected `ca` → typed error at pipeline level.
- Session streaming: push clip in chunks of 320/640 samples; collect events; at least one
  Partial with text; finish → Commit; final text matches file transcription loosely; eou events
  produced; push after finish ignored.
- Paragraphing: set para model; long audio (>300 chars? use repeated clip? at least verify para
  loads and finish path with replace when applicable using synthetic/padded audio or trust
  upstream; test `set_para` invalid bytes → error).
- Context hints: set title/phrases does not crash and returns text.
- Cancellation/free: free models after session freed; double free guarded in Kotlin.
- Real `File`/`InputStream` pipelines with WAV clips (16k mono): correct result; 44.1k/48k stereo
  WAV resampled and decoded; auto LID path downloads/loads pack (using pre-installed test store);
  progress monotonic; cancellation mid-way frees native (no leak; subsequent transcribe works).
- Long audio bounded memory: generate 10-minute synthetic/file (small wav on disk) with speech
  loops or quiet; run file pipeline; assert peak RSS delta bounded (< ~250 MB) and result completes;
  verifies streaming window.

### 3.5 Android instrumentation (emulator x86_64 API 34)
- Native: `System.loadLibrary("tinyasr")` works from test APK/AAR; version 10; real model copy
  pushed to app files → load, transcribe a pushed WAV; LID detect.
- MediaCodecDecoder: decode fixtures generated with host ffmpeg (16-bit WAV, AAC `.m4a`, MP3,
  OGG/Opus, FLAC) → PCM checks (duration, sample rate, amplitude tone) and an ASR smoke on
  AAC English clip → expected word. Unsupported/corrupt file → `TinyAsrException.AudioDecode`.
- MicCapture: permission handling (missing → `PermissionRequired`); AudioRecord init/read on
  emulator (may deliver silence) → chunks produced, stop releases; pipeline test with injected
  `AudioCapture` fake reading a WAV clip → partial/final events with real inference.
- ModelManager on device: install from assets/stream, download from local server (10.0.2.2),
  storage paths under filesDir, delete/clear.
- Sample UI tests (see SAMPLE_APP_DESIGN §10): initial state, language sheet/search/select,
  settings, permission error, preparing/download states (simulated via state holder), live
  screen transitions, file progress/result/error states, RTL/Persian rendering, dark theme,
  long transcript scroll. Plus real integration: sample ViewModel with real library transcribing
  pushed fixture (or state-driven tests + library integration separately).

### 3.6 Concurrency, lifecycle, edge cases
- `prepare()` twice idempotent; `prepare()` after close → `EngineClosed`.
- `transcribe` before prepare? Auto-prepares (documented) or requires prepare — design: suspend
  `transcribe` auto-prepares if needed (convenience) but `prepare` allows explicit warm-up;
  tests cover both.
- Language switch evicts previous pack after active session done; model reload works.
- `close()` during live session → session cancelled, no crash, subsequent ops throw
  `EngineClosed`; `close()` twice safe.
- Multiple live sessions concurrently → `TinyAsrException.Busy`; startListening while file transcribing
  allowed (queued on worker) — test.
- Large input guard: InputStream copy limit; empty audio file → `InvalidInput`/`NoSpeechDetected`
  (file with 0 frames → `TinyAsrException.InvalidInput("empty audio")`); silent audio file → transcription
  finishes with empty text (upstream returns no words) — verify no crash.
- Corrupt WAV headers, truncated data, unsupported codec → typed errors.
- Boundary values: beam 0/1/8/negative; threads 0/1/999; chunk sizes; samplerate invalid.

### 3.7 Real speech fixtures (multilingual)
- Source: Google FLEURS (CC BY 4.0) via `tools/fetch_test_assets.py`: downloads first megabytes
  of `test.tar.gz` for a language (HTTP Range), extracts 1–2 WAVs, matches TSV transcript, trims
  to ≤12 s 16 kHz mono, writes fixture + `.txt` ground truth; committed smoke fixtures for
  en, fa (small, gzip); other languages fetched on demand.
- Validation matrix (representative): en (Zipformer en-ru-uk), fa (Zapformer TZF7), de (fr-de
  TZF5), zh-Hans (TZF6 char units), ja (Zapformer, 3 variants), ar (dialect + special VAD
  thresholds), hi (TZF6), uz-Cyrl (TZF3 variant), ko (char units), yue (Cantonese), plus
  `tools/validate_all_packs.py` to run all 38 packs using FLEURS mapping when run manually/CI
  nightly (downloads packs one at a time to bound disk).
- Assertions: output non-empty, script matches expected Unicode range, at least one ground-truth
  word (normalized) present for each tested clip; report WER/CER sample? Not required to score,
  but log transcript and ground truth for evidence.

## 4. Non-mock policy

- Native behavior is never mocked: JVM tests load the real host `.so` and real model files;
  Android tests load the real packaged `.so` on the emulator.
- Seams exist only where hardware/framework is unavailable on JVM: `HttpURLConnection` uses a
  real local HTTP server; `AudioCapture` has a test implementation feeding real PCM through the
  real pipeline; `AudioDecoder` has real WAV parser and (on Android) real MediaCodec.

## 5. CI test orchestration

`tools/fetch_test_assets.py --smoke` fetches pinned model fixtures + FLEURS clips
(checksum/size verified); CI caches them. Jobs:
1. `catalog-check`
2. `rust-tests` + Rust coverage
3. `jvm-tests` (native host build) + Kotlin coverage + coverage gate
4. `instrumented-tests` (emulator, fixtures pushed) + coverage merge
5. `aar-verification` (ELF, zip contents, consumer build)
6. `multilingual-nightly` (manual dispatch: all packs driver)

## 6. Test environment notes

- Emulator: `emulator-5554` API 34 x86_64, 1080×2400, KVM available. Not ARM — ARM runtime tests
  remain outside this environment.
- Disk on host is constrained (~6 GB free); model fixtures and build outputs are stored under
  `/tmp` or `~/.cache`; only small WAV fixtures (<300 KB) committed.
- Network access works (Hugging Face, Maven Central, Google Maven, Gradle Plugin Portal,
  crates.io static/index).
