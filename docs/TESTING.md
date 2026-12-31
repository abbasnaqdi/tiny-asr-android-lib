# Testing and Coverage

## Test suites (all runnable offline after fetching smoke + translation assets)

```bash
python3 tools/fetch_test_assets.py smoke
python3 tools/fetch_test_assets.py translate fa en
```

| Suite | Location | Count | Notes |
| --- | --- | --- | --- |
| Library JVM tests | `library/src/test` | **59** | Real host `libtinyasr.so` (TinyASR + TinyTranslate): `TranslateTest` (catalog/config/coordinator with fake bridge), `TranslateIntegrationTest` (real fa→en/en→fa, beam 1/4, HTML, switchPair, unload, native errors), plus `NativeBridgeTest`, `EngineFileTest`, `LivePipelineTest`, `MultilingualHostTest`, `EngineApiCoverageTest`, catalog/JSON/LID/WAV. |
| Library instrumentation | `library/src/androidTest` | **11** | Real packaged `.so` on API 34 x86_64 emulator: explicit/AUTO transcription, options, codecs (M4A/MP3/OGG/FLAC), URIs, mic capture + live cancel, typed errors; `AndroidTranslateIntegrationTest` verifies embedded translation catalog + real Persian↔English translation, pair switching, validation and corrupt/missing packs through `TinyTranslate.create(context, …)`. |
| Sample JVM tests | `sample/src/test` | **56** | Pure logic: `RecognitionSettings`, `Transcript`, `DefaultModelRepository` + `TranslateModelRepositoryTest` (downloads from per-asset base URL, namespaced `tt_*` assets, 5-pack pair install, verification, revisions, cache/delete/offline/insecure URL), JSON parser, `MainController` (persistence, optional translation, target changes, errors, progress/cancel), `VoiceImeController` (Gboard keyboard, backspace during dictation, translation fa↔en/auto/errors, persisted prefs/refresh). |
| Sample instrumentation | `sample/src/androidTest` | **45** | Compose UI tests (Gboard/Google theme, copy/share icons, translation card, translate target sheet, settings translation/number-row switches, language/info dialogs), `MainActivity`/`MainViewModel` end-to-end with real TinyASR + real TinyTranslate (`translationEndToEndAndSettingsPersistAcrossVmRecreation`), `AndroidUiStrings`/`AndroidImeStrings`, `VoiceImePanel` (Gboard layouts/Shift/Caps/Persian/numbers/symbols, number row, options panel, all-language voice + translate target pickers, no brand/no preview), IME registration and Compose service binding. |
| Rust | `native` | **21** unit (`cargo test --locked --lib`) | Engine wrapper, resampler, event, affinity, JNI migration, TinyTranslate wrapper (beam/length-penalty/thread normalization, missing/invalid pack errors). Real-model speech + translation integration runs in the library JVM/Android suites. |

`tools/run-instrumented-tests.sh` pushes speech + translation fixtures to `/data/local/tmp/tinyasr` and runs connected tests.

## Measured coverage (merged unit + instrumentation, JaCoCo 0.8.16; Rust llvm-cov)

- Kotlin library: **90.27% line / 70.77% branch / 88.10% method / 82.57% instruction** (1995/2210 lines, 1007/1423 branches, 644/731 methods, 16397/19859 instructions).
- Sample app: **92.92% line / 72.11% branch / 85.33% method / 91.16% instruction** (4119/4433 lines, 1585/2198 branches, 942/1104 methods, 39181/42981 instructions).
- Rust wrapper (`native/src`, llvm-cov; vendored third-party engines excluded by regex): **90.88% line / 90.16% function / 86.03% region** (997/1097 lines, 165/183 functions, 1102/1281 regions).

Regression floors live in `tools/coverage-policy.json` and are enforced by `python3 tools/coverage_summary.py --gate --modules library,sample`:

| Module | Line floor | Branch floor | Method floor | Instruction floor |
| --- | --- | --- | --- | --- |
| library | 90.0% | 70.5% | 87.8% | 82.2% |
| sample | 92.5% | 71.5% | 85.0% | 90.8% |
| rust (llvm-cov) | 90.5% | — | 90.0% (functions) | 85.8% (regions) |

**The 100% target is not yet met**; this is reported honestly. Remaining gaps are primarily generated
Compose/Android glue (synthetic UI lambdas, `MainActivity`, `VoiceImeService` callbacks), Kotlin interface
`DefaultImpls` methods, `MediaCodec`/`MicCapture` hardware paths and untranslated native error branches; no files
are excluded from Kotlin reports. Every new pure logic layer (translation catalog/coordinator, repository asset
mapping, Gboard keyboard controller/panel actions, persistence) has focused tests including TDD-style edge cases.

## Architecture testing rules

- Business logic belongs in pure controllers/domain; Android-only code stays thin (ViewModel/Activity/Service/strings/Compose stateless panels).
- Translation tests are layered: catalog parsing/config validation (JVM), coordinator with fake bridge (JVM),
  real host native fa↔en/en↔fa (JVM), real Android `TinyTranslate.create` (instrumented), repository downloads with
  a local HTTP server (JVM), real main-app + keyboard flows with fakes (JVM) and real end-to-end (instrumented).
- No artificial coverage exclusions in Kotlin. Rust wrapper coverage excludes only vendored `third_party/` code.
- Run `tools/mutation_check.sh` (targeted mutations: language resolver, installer hash check, Rust event rounding, resampler passthrough).
