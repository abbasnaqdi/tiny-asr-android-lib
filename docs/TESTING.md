# Testing and Coverage

## Test suites (all runnable offline after fetching smoke + translation assets)

```bash
python3 tools/fetch_test_assets.py smoke
python3 tools/fetch_test_assets.py translate fa en
```

| Suite | Location | Count | Notes |
| --- | --- | --- | --- |
| Library JVM tests | `library/src/test` | **61** | Real host `libtinyasr.so` (TinyASR + TinyTranslate): `TranslateTest` (catalog/config/coordinator with fake bridge; whitespace blank input), `TranslateIntegrationTest` (real fa→en/en→fa, beam 1/4, HTML, switchPair, unload, native errors), `LivePipelineTest` (incl. leading-silence AUTO detection and per-call paragraphing override), plus `NativeBridgeTest`, `EngineFileTest`, `MultilingualHostTest`, `EngineApiCoverageTest`, catalog/JSON/LID/WAV. |
| Library instrumentation | `library/src/androidTest` | **11** | Real packaged `.so` on API 34 x86_64 emulator: explicit/AUTO transcription, options, codecs (M4A/MP3/OGG/FLAC), URIs, mic capture + live cancel, typed errors; `AndroidTranslateIntegrationTest` verifies embedded translation catalog + real Persian↔English translation, pair switching, validation and corrupt/missing packs through `TinyTranslate.create(context, …)`. |
| Sample JVM tests | `sample/src/test` | **83** | `DefaultModelRepositoryTest` + `TranslateModelRepositoryTest` (per-asset base URL, namespaced `tt_*` assets, 5-pack install, revisions, cache/delete/offline/insecure URL); `ModelUpdateRepositoryTest` (11 tests: manifest/provision/download/update, all-or-nothing batch rollback on failure + mid-batch cancellation, old-model usability offline, legacy receipt hash verification, startup backup recovery, deleted-asset stale plan, duplicate plan, rollback/same-version mutation rejection, insecure/unsafe/missing/renamed manifest rejection, clear during download, stale second repository refresh, stale part hash); `ModelUpdateManifestTest` (parser safety + `HttpManifestFetcher` redirects/bounds/deadline/errors); JSON (duplicate keys rejected); `MainController` (auto/manual updates, deferral while preparing/busy, clear during apply, generation invalidation, retranslation after update, auto opposite translation target EN→FA, persisted settings, errors); `VoiceImeController` (Gboard keyboard, backspace/space/enter during dictation, translation flow, hide-during-prepare safety, Clear deletes inserted field text only when suffix matches, generation invalidation, refresh prefs, persisted language/number row/translate/target). |
| Sample instrumentation | `sample/src/androidTest` | **51** | Compose UI tests (Gboard/Google theme, copy/share icons, translation card, auto target sheet + target picker, settings translation/number-row/model-update controls + banner + busy-disabled actions, FastSheet surface/scrim taps + no-results text, language/info dialogs), `MainActivity`/`MainViewModel` end-to-end with real TinyASR + real TinyTranslate (`translationEndToEndAndSettingsPersistAcrossVmRecreation`), real ViewModel model-update manual/auto UpToDate check + saved manifest + persistence (`modelUpdatesCheckAutoToggleSavedManifestAndPersistence`), `AndroidUiStrings`/`AndroidImeStrings` (incl. refresh locale + new update errors), `VoiceImePanel` (Gboard layouts/Shift/Caps/all 32 Persian letters incl ژ/Persian digits/numbers/symbols, compact toolbar with all controls, number row, options panel, all-language voice + translate target pickers, no brand/no preview, overlay closes when preparing), IME registration and Compose service binding. |
| Rust | `native` | **21** unit (`cargo test --locked --lib`) | Engine wrapper, resampler, event, affinity, JNI migration, TinyTranslate wrapper (beam/length-penalty/thread normalization, missing/invalid pack errors). Real-model speech + translation integration runs in the library JVM/Android suites. |

`tools/run-instrumented-tests.sh` pushes speech + translation fixtures to `/data/local/tmp/tinyasr` and runs connected tests.

## Measured coverage (merged unit + instrumentation, JaCoCo 0.8.16; Rust llvm-cov)

- Kotlin library: **89.90% line / 70.15% branch / 87.76% method / 82.60% instruction** (2003/2228 lines, 1015/1447 branches, 645/735 methods, 16451/19917 instructions).
- Sample app: **93.15% line / 71.41% branch / 85.17% method / 90.45% instruction** (5155/5534 lines, 2186/3061 branches, 1143/1342 methods, 47460/52470 instructions).
- Rust wrapper (`native/src`, llvm-cov; vendored third-party engines excluded by regex): **90.88% line / 90.16% function / 86.03% region** (997/1097 lines, 165/183 functions, 1102/1281 regions).

Regression floors live in `tools/coverage-policy.json` and are enforced by `python3 tools/coverage_summary.py --gate --modules library,sample`:

| Module | Line floor | Branch floor | Method floor | Instruction floor |
| --- | --- | --- | --- | --- |
| library | 89.5% | 69.8% | 87.5% | 82.3% |
| sample | 93.0% | 71.0% | 85.0% | 90.2% |
| rust (llvm-cov) | 90.5% | — | 90.0% (functions) | 85.8% (regions) |

**The 100% target is not yet met**; this is reported honestly. Remaining gaps are primarily generated
Compose/Android glue (synthetic UI lambdas, `MainActivity`, `VoiceImeService` callbacks), Kotlin interface
`DefaultImpls` methods, `MediaCodec`/`MicCapture` hardware paths, some `LivePipeline` auto-LID overflow branches
and untranslated native error branches; no files are excluded from Kotlin reports. Every new pure logic layer
(model-update manifest/fetcher/batch rollback, translation catalog/coordinator, repository asset mapping, Gboard
keyboard controller/panel actions, persistence, live paragraphing/LID) has focused tests including TDD-style edge
cases.

## Architecture testing rules

- Business logic belongs in pure controllers/domain; Android-only code stays thin (ViewModel/Activity/Service/strings/Compose stateless panels).
- Model-update tests are layered: parser/fetcher safety (JVM + local HTTP), repository update/rollback/recovery/cancellation with a real HTTP server (JVM), controller auto/manual/busy/deferral/clear/generation invalidation (JVM fakes), Compose Settings/banner/sheet UI and real ViewModel auto/manual manifest persistence (instrumented).
- No artificial coverage exclusions in Kotlin. Rust wrapper coverage excludes only vendored `third_party/` code.
- Run `tools/mutation_check.sh` (targeted mutations: language resolver, installer hash check, Rust event rounding, resampler passthrough).
