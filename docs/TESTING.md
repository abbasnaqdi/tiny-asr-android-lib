# Testing and Coverage

## Test suites (runnable offline after fetching test assets)

```bash
python3 tools/fetch_test_assets.py smoke            # models + en/fa/ca samples
python3 tools/fetch_test_assets.py translate fa en
# optional extra multilingual samples: python3 tools/fetch_test_assets.py samples ja zh de ar hi
```

| Suite | Location | Count | Notes |
| --- | --- | --- | --- |
| Library JVM tests | `library/src/test` | **68** | Real host `libtinyasr.so` (TinyASR + TinyTranslate): `TranslateTest` (catalog/config/coordinator with fake bridge; whitespace blank input; cancel/close during native load frees handles exactly once; failed pair switch keeps previous pair; `NativeWorker` run/close), `TranslateIntegrationTest` (real fa→en/en→fa, beam 1/4, HTML, switchPair, unload, native errors), `LivePipelineTest` (explicit/AUTO live, leading-silence/overflow/paragraphing override, stop/cancel, `awaitLiveSessionClosed` + unload/restart, close-during-live teardown), `NativeBridgeTest` (real model session/file/LID/resampler + invalid `filePush`/`fileFinish`/slices + real speech pieces), `EngineFileTest`, `MultilingualHostTest`, `EngineApiCoverageTest`, `LidMappingTest` (incl. `FloatBuffer` append/drop-oldest), catalog/JSON/WAV/event tests. |
| Library instrumentation | `library/src/androidTest` | **11** | Real packaged `.so` on API 34 x86_64 emulator: explicit/AUTO transcription, options, codecs (M4A/MP3/OGG/FLAC), URIs, mic capture + live cancel/`awaitLiveSessionClosed`, typed errors; `AndroidTranslateIntegrationTest` verifies embedded translation catalog + real Persian↔English translation, pair switching, validation and corrupt/missing packs through `TinyTranslate.create(context, …)`. |
| Sample JVM tests | `sample/src/test` | **116** | `DefaultModelRepositoryTest` (15) + `TranslateModelRepositoryTest` (5) cover downloads/verification/revisions/cache/delete/offline/insecure URLs and canonical pack preference; `ModelUpdateRepositoryTest` (15) covers manifest provisioning/update, all-or-nothing batch rollback on failure + mid-batch cancellation, old-model usability offline, legacy receipt hash verification, active journal rollback + committed-marker cleanup, startup backup recovery, stale second repository mid-batch, stale-repository anti-rollback against persisted manifest, deleted-asset/duplicate/stale plans, rollback/same-version mutation rejection, clear during download, stale part hash; `ModelUpdateManifestTest` (parser caps/duplicates + `HttpManifestFetcher` redirects/bounds/deadline/errors); JSON duplicate keys; `MainControllerTest` (29: auto/manual updates incl. unmetered gate, deferral while busy, clear during apply + transcript preservation, prep-failure dismiss/retry, generation invalidation, retranslation after update, auto opposite translation target + resolved target state, persisted recognition language, translation auto/errors); `VoiceImeControllerTest` (21: Gboard controller, backspace/space/enter during dictation, editor-action Enter tracking, translation flow, cancel/hide-during-prepare safety incl. non-cooperative prepare, stop→start session isolation, typing-layout persistence, permission refresh, Clear deletes only adjacent inserted field text, generation invalidation, persisted language/number row/translate/target); `DomainDefaultsTest` (interface default methods/adapters). |
| Sample instrumentation | `sample/src/androidTest` | **70** | Compose UI tests (Gboard/Google theme, copy/share icons, translation card resolved target, auto target sheet + target picker, settings translation/number-row/model-update controls + busy-disabled actions + clear confirmation + banner dismiss/auto-hide, FastSheet surface/scrim taps + no-results text, language/info dialogs), `MainActivity`/`MainViewModel` end-to-end with real TinyASR + real TinyTranslate, real ViewModel model-update manual/auto UpToDate check + saved manifest + persistence, `AndroidUiStrings`/`AndroidImeStrings` (all error types + refresh locale), `VoiceImePanel` (Gboard layouts/Shift/Caps dot/all 32 Persian letters incl ژ/Persian digits + localized symbols + ZWNJ, auto-cap + double-space period, editor-action Enter labels/icons, RTL-locale LTR key order, compact toolbar, number row, options panel + switch-keyboard, browse/search-mode language & target pickers with 3-row search keypad/empty state/clear, source-language target filtering, no brand/no preview, overlay closes when preparing), real `InputConnection` helper tests (code-point backspace, selection deletion, suffix-only clear, editor action) and EditorInfo mappings, IME registration and Compose service binding; plus suggestions/emoji/clipboard-paste/long-press language/alternates/swipe-backspace/spacebar-drag, per-asset delete & channel selector UI, WorkManager scheduling constraints, and 3 golden screenshot regression tests (`ScreenshotRegressionTest`, goldens in `sample/src/androidTest/assets/goldens/`), and `ImeRealTranslationTest` (real TinyTranslate + real `EditText`/InputConnection two-session dictation without duplication). |
| Rust | `native` | **21** unit (`cargo test --locked --lib`) | Engine wrapper, resampler, event, affinity, JNI handle/helper formatting, TinyTranslate wrapper (beam/length-penalty/thread normalization, missing/invalid pack errors). Real-model speech + translation integration runs in the library JVM/Android suites; `tools/rust-coverage.sh` merges Rust unit + real-model integration + Kotlin JNI tests for llvm-cov. |

`tools/run-instrumented-tests.sh` pushes speech + translation fixtures to `/data/local/tmp/tinyasr`, disables
animations temporarily (restoring them on exit), and by default runs both `:library:connectedDebugAndroidTest`
and `:sample:connectedDebugAndroidTest` (override with `TASKS=...`).

## Measured coverage (merged unit + instrumentation, JaCoCo 0.8.16; Rust llvm-cov)

- Kotlin library: **89.23% line / 67.95% branch / 87.28% method / 80.57% instruction** (2105/2359 lines, 1079/1588 branches, 659/755 methods, 17106/21232 instructions).
- Sample app: **93.52% line / 70.92% branch / 85.13% method / 90.68% instruction** (6875/7351 lines, 3007/4240 branches, 1448/1701 methods, 63202/69701 instructions).
- Rust wrapper (`native/src`, llvm-cov; vendored third-party engines excluded by regex): **91.10% line / 90.16% function / 86.46% region** (1003/1101 lines, 165/183 functions, 1111/1285 regions). Includes refreshed JNI export coverage from Kotlin JNI tests.

Regression floors live in `tools/coverage-policy.json` and are enforced by
`python3 tools/coverage_summary.py --gate --modules library,sample,rust` (run after `:library:jacocoMergedReport
:sample:jacocoMergedReport` and `tools/rust-coverage.sh` so reports are fresh):

| Module | Line floor | Branch floor | Method floor | Instruction floor |
| --- | --- | --- | --- | --- |
| library | 88.8% | 67.5% | 86.8% | 80.0% |
| sample | 93.3% | 70.4% | 85.0% | 90.4% |
| rust (llvm-cov) | 90.5% | — | 90.0% (functions) | 85.8% (regions) |

**The 100% target is not yet met**; this is reported honestly. Remaining gaps are primarily Android
hardware/UI glue (`MediaCodecDecodedAudio`, `MicCapture`, `AndroidAudioDecoder`, `MainActivity`,
`VoiceImeService`, generated Compose lambdas, synthetic `DefaultImpls` bridges not exercised by real
implementations), uncovered error branches in `FilePipeline`/`LivePipeline`/`EngineCoordinator` (codec errors,
overflow switch races, cleanup paths), `Downloader`/`ModelInstaller`/`DefaultModelRepository` network error
branches, and frequent UI style branches. No Kotlin files are excluded from JaCoCo; Rust coverage excludes only
vendored `third_party/` code.

## Architecture testing rules

- Business logic belongs in pure controllers/domain; Android-only code stays thin (ViewModel/Activity/Service/strings/Compose stateless panels).
- Model-update tests are layered: parser/fetcher safety (JVM + local HTTP), repository update/rollback/recovery/journal/anti-rollback/cancellation with a real HTTP server (JVM), controller auto/manual/busy/deferral/clear/generation invalidation (JVM fakes), Compose Settings/banner/sheet UI and real ViewModel auto/manual manifest persistence (instrumented).
- Keyboard tests cover pure controller/session safety (JVM) plus Compose panel semantics, real `InputConnection` behavior and EditorInfo mappings (instrumented).
- No artificial coverage exclusions in Kotlin. Rust wrapper coverage excludes only vendored `third_party/` code.
- `tools/release_gate.sh --quick|--full` runs manifest/catalog checks, Rust + Kotlin unit tests, checksums (quick) and connected tests + merged/Rust coverage gate + native/AAR verification (full); enable the optional hook with `git config core.hooksPath .githooks`.
- Run `tools/mutation_check.sh` (targeted mutations: language resolver, installer hash check, Rust event rounding, resampler passthrough). Note: script currently has no automatic restore trap; inspect working tree after an interrupted run.
