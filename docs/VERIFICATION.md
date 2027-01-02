# Verification Record (v1.6.0, 2027-01-01)

Environment: Linux x86_64, JDK 21.0.13.1, Android SDK 37.1 / build-tools 37.0.0, NDK 28.2.13676358 (r28c),
rustup 1.101.0, Gradle 9.9.4, AGP 9.5.3, Kotlin 2.5.0, Compose BOM 2026.12.00, JaCoCo 0.8.16, Kover 0.9.11,
jni 0.22.5, API 34 x86_64 emulator (`sdk_gphone64_x86_64`, Android 14).

## Current status (v1.6.0)

- Full-codebase council review (four specialists) completed and findings fixed — see the v1.6.0 section below.
- Final tests: library **68** JVM + **11** instrumented, sample **100** JVM + **60** instrumented, Rust **21**
  unit (+ real-model/JNI merged coverage). All passing locally.
- Merged coverage: library **89.23% line / 67.97% branch / 87.28% method / 80.56% instruction**; sample
  **93.98% line / 71.60% branch / 87.01% method / 90.49% instruction**; Rust **91.10% line / 90.16% function /
  86.46% region**. Coverage gate OK with updated floors (`tools/coverage-policy.json`); **100% target not met**
  (honestly documented in `docs/TESTING.md`).
- Current artifacts/release notes: `releases/README.md`; catalog/native checks below are refreshed in the v1.6.0
  section.

## Catalog and native (historical v1.2 baseline; current values in v1.6.0 section)

- `python3 tools/build_catalog.py --check-upstream catalog/tinyasr-catalog.json` → `UPSTREAM CHECK: OK`.
  38 packs, 100 pack-language entries, 94 canonical codes, 73 base languages, 79 LID classes; pinned upstream
  `c2e03f26442ab2e4b9e14c3919a85eede2f86d84`, HF revision `0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239`.
- `tools/build-all-abis.sh` + `tools/verify-native.sh` → 35 JNI exports (29 at v1.2), NEEDED only libc/libdl/libm,
  16 KB LOAD alignment for arm64-v8a, armeabi-v7a (+NEON), x86_64.
- Upstream `libtinyasr.a`: 22.2–27.3 MB; our `libtinyasr.so` 1.27–2.14 MB unstripped (0.86–1.70 stripped).
- AAR verification (`tools/verify-aar.sh`) passes for all current artifacts (3 ABIs, `TinyAsr`, `JniNativeBridge`,
  catalog resource); current AAR is `releases/tinyasr-android-1.6.0.aar`.

## Tests and coverage (historical v1.2.0 run; superseded by current v1.6.0 numbers above)

- Library JVM: 45 passed (`EngineFileTest`, `LivePipelineTest`, `MultilingualHostTest`, `EngineApiCoverageTest`,
  `NativeBridgeTest`, catalog/JSON/LID/WAV/event tests).
- Library instrumentation: 7 passed (native load, explicit/AUTO transcription, options, codecs, URIs, mic capture,
  live cancel, typed errors).
- Sample JVM: 43 passed (`DefaultModelRepositoryTest` 15, `MainControllerTest` 11, `VoiceImeControllerTest` 8,
  `DomainTest` 7, `JsonTest` 2).
- Sample instrumentation: 35 passed (Compose UI, MainActivity/ViewModel end-to-end, settings/keyboard section,
  Persian/English switch, AndroidUiStrings/AndroidImeStrings, VoiceImeView, IME registration `ime list -a -s`).
- Rust: 15 unit + 4 real-model tests passed.
- Merged coverage: library **89.24% line / 68.63% branch / 85.76% method / 80.81% instruction**; sample
  **91.86% line / 74.28% branch / 87.10% method / 90.77% instruction**; Rust **91.64% line / 91.78% function /
  86.82% region**. Regression gate passes; 100% target not met (gaps in `docs/TESTING.md`).

## Architecture refactor verified

- **Model downloads/storage removed from library**: no HTTP/downloader/store classes remain in `library/`;
  app implements `ModelSource`, returns local `ModelFiles`; sample `DefaultModelRepository` owns resolution,
  resumable download, dual SHA-256 verification, atomic install, bundled assets and storage (`filesDir/models`).
  The sample successfully downloaded the English model from Hugging Face in-app (progress shown in UI) during the
  keyboard test, then reused local files.
- **Voice keyboard manually verified on emulator**: `adb shell ime enable/set com.tinyasr.sample/.ime.VoiceImeService`
  accepted; keyboard appears in Settings search field with warm compact UI; language cycle, Copy/Clear keys, mic
  start/stop work; status went `Downloading Language model · 0 B / 31.9 MB` → `Listening…` without crashes.
- **Sample UI**: warm Claude-inspired palette, smaller/less rounded shapes, clean crescent moon icon, new adaptive
  launcher icon (cream wave bars on terracotta), copy/share while recording, no loading on setting toggles,
  settings info dialogs and keyboard enable/pick buttons.

## Release 1.2.0 artifacts

- `releases/tinyasr-sample-1.2.0.apk` 14.0 MB (versionCode 3, versionName 1.2.0); installed and launched on
  emulator; `ime list -a -s` shows `com.tinyasr.sample/.ime.VoiceImeService`.
- `releases/tinyasr-android-1.2.0.aar` 2.44 MB; `releases/tinyasr-android-1.2.0.jar` 356 KB (contains
  `TinyAsr`, `ModelSource`, `JniNativeBridge`, catalog); `releases/SHA256SUMS` verifies cleanly.
- Gradle wrapper/test config: `consumer-test` project removed; obsolete design-history docs pruned; `build.sh`
  builds local `dist/1.2.0/` variants (per-ABI + bundled AARs remain local; `releases/` keeps only 4 files).


## v1.3.0 — neo-minimal UI + full Compose voice keyboard (2026-12-31)

- **UI redesign:** sample app moved from Material 3 Expressive chrome to a neo-minimal Compose design using
  Claude/Anthropic warm paper/ink/terracotta colors, hairline separators, ghost actions, modest radii and
  Vazirmatn typography. All screens/sheets/dialogs and the keyboard are Jetpack Compose. Screenshots 01–13
  regenerated on the API 34 emulator.
- **Keyboard rewritten (fully Compose):** `VoiceImePanel` inside `VoiceImeService` (`AbstractComposeView` with
  lifecycle/saved-state/ViewModelStore owners): full English QWERTY + Shift, Persian layout, numbers and symbols
  pages, Backspace/Space/Enter/Hide, mic key, voice-language picker for all 94 catalog languages + Auto (persisted
  via `AppPreferences.keyboardLanguage`), compact status/Copy/Clear strip. Removed brand text and removed the
  duplicated transcript preview — text is committed only into the focused input field through `InputConnection`
  composing/commit; manual emulator check confirmed typing `q` into Settings search and mic reaching
  `Listening…` with no duplicate preview and no crash (all models preinstalled with `.meta` receipts).
- **Tests:** sample JVM 44 passed (`VoiceImeControllerTest` now 9 incl. language persistence/manual typing),
  sample instrumentation 37 passed (new `VoiceImePanelTest`: no brand/no preview, QWERTY/Shift/Persian/numbers/
  symbols pages, mic/copy/clear/hide/open-app callbacks, language picker search/select, default actions; service
  binding test with Compose hosting; MainScreen/MainActivity tests pass with neo-minimal layout). Library 45 JVM /
  7 instrumentation and Rust 15+4 remain green.
- **Coverage:** library 89.24% line / 68.63% branch / 85.76% method / 80.81% instruction; sample 91.80% line /
  72.66% branch / 86.63% method / 90.27% instruction; Rust 91.64% line / 91.78% function / 86.82% region.
  Regression gate OK; 100% target still not met (generated Compose/Android glue and hardware codec/IME edge
  paths remain).
- **Translation:** intentionally skipped per request (would require additional translation models).
- **Release 1.3.0:** versionCode 4 / versionName 1.3.0; APK/AAR/JAR staged in `releases/`, installed/launched and
  `ime list -a -s` shows `com.tinyasr.sample/.ime.VoiceImeService`; old 1.2.0 files removed.

## v1.4.0 — optional TinyTranslate translation + Gboard-style Compose keyboard/UI rewrite (2026-12-31)

### Research / upstream verification
- **TinyTranslate** (`https://github.com/dkaraush/tinytranslate`): Apache-2.0, Rust, zero external dependencies,
  modular `TTPACK03` packs. Pinned source commit `7a5531ca12c0712394664dd7dc9f94d888c9a6c5`; vendored at
  `native/third_party/tinytranslate` with `UPSTREAM_REVISION` and LICENSE. Upstream `models.json` SHA-256
  `dfd81010a7cd50f313a804b4db97b180924e8bbb1fa12b8d19492a5358c55f4e`.
- **Hugging Face check:** no TinyTranslate HF repository exists (HF API search only returns an unrelated TTS LoRA;
  direct `dkaraush/tinytranslate` HF lookup → 401). Models live in the upstream GitHub repo at the pinned commit;
  all **82 languages / 247 assets** were downloaded once, gunzipped and hashed to generate
  `catalog/tinytranslate-catalog.json` (raw gz sizes + gzip/raw SHA-256 + names/aliases).
- **Actual sizes:** core 25,417,297 gz / 28,372,828 raw; per language ~3.38M + 7.0M + 7.4M gz. `fa→en` =
  44.50 MiB gz (5 assets); `en→fa` = 44.47 MiB; both directions cached ≈ 59 MiB. Host real translation check:
  loads in ~50 ms, ~113–221 ms per sentence with beam 4 on x86_64 4 threads, peak RSS ~65 MB; quality matched
  upstream benchmark (COMET fa-en ~87, FLORES MetricX ~2.74).
- **Lightweight text-correction research (delegated review, not shipped):** no permissive Persian
  spelling/grammar model ≤40 MB was found. Closest permissive English-only option:
  `rabden/t5-tiny-gec-hone` (MIT, 34.84 MB q8 ONNX total; returns empty strings on Persian; needs ONNX Runtime
  + tokenizer and adds ~59 MB runtime unless mobile build). Persian alternatives are 650–674 MB, unclear/no
  license, or punctuation-only (`kheradafrouz/Bozorgmehr-puncfixer-v0.1` 46.8 MB fp32, punctuation only).
  Recommended future path: deterministic Persian normalization/ZWNJ + optional colloquial→formal rules
  (Rishe/Apache/MIT) or train an ~11–15M edit tagger; kept out of this release by scope.

### Library changes
- Added engine-only `TinyTranslate` API (`TinyTranslate`, `TranslateConfig`, `TranslateOptions`, `TranslateFiles`,
  `TranslateModelSource`, `TinyTranslateCatalog`, `TranslateLanguageInfo`, `TranslatePair`, `loadTinyTranslateCatalog`,
  `TinyTranslate.create`), `TranslateCoordinator` (serialized worker, cached core files per pair, validation,
  typed errors, beam 4 default), `TranslateCatalogParser`, `JniTranslateBridge` + Rust `translate.rs` /
  `translate_jni.rs` (6 new JNI exports; total 35). Native lib rebuilt for all 3 ABIs; ELF/NEON/exports/16 KB
  page alignment verified. **Engine-only maintained:** no HTTP/storage in `library/`.
- Catalog asset ids are namespaced (`core`, `tt_<lang>`, `tt_<lang>_in`, `tt_<lang>_out`); a collision found
  during real end-to-end testing (ASR pack id `fa` vs translator asset id `fa`) was fixed and locked with tests.

### Sample app changes
- **Repository:** `DefaultModelRepository` now handles both catalogs via a shared `ModelStore` with per-catalog
  revision receipts, per-asset base URL (HF speech vs pinned TinyTranslate GitHub), namespaced translation
  assets, `translateFiles()` (downloads/verifies 5 packs on demand), pair installed/size queries, cache/clear
  include translation packs. `RepositoryModelSource` implements `ModelSource` + `TranslateModelSource`.
- **Optional translation in main app:** Settings → Translate transcripts (default off) + target language sheet
  over all 82 languages with search; finished live/file transcripts are translated (beam 4) into a translation
  card with its own Copy button; errors/target changes/disable/clear/cancel handled; progress fraction shown.
- **UI rewrite from neo-minimal to Gboard/Google Material:** clean white/neutral surfaces + Google blue
  (#1A73E8 light / #8AB4F8 dark), 48dp circular icon buttons with 24dp icons, pill actions, larger copy/share/
  clear icons, 8dp–28dp radii, larger typography. Replaced Material `ModalBottomSheet` with a lightweight
  `FastSheet` (170 ms slide/fade) to remove slow/sluggish sheet animation and improve render performance.
  Screenshots 01–17 regenerated on API 34 emulator.
- **Settings persistence:** `AppPrefs` now persists all recognition settings (paragraphing, low CPU, beam,
  threads, recognition mode), translation settings (enabled, target), keyboard language/translate toggle/target
  and number row; `MainController` loads on creation and saves on every change; keyboard `refreshPreferences()`
  reloads prefs on `onStartInputView`. Verified by JVM + instrumented tests across controller/ViewModel recreation.
- **Auto language detection improvements:** faster/more permissive TinyLID live milestones
  (`0.5s@0.72, 1s@0.65, 2s@0.60, 5s@0.55`, unconditional detect at capture end); keyboard now records detected
  language, shows `Auto · فارسی`, and auto-selects Persian/English layout. Manual emulator end-to-end check:
  Auto + fa sample → `Detected · فارسی` → translated English card.
- **Voice keyboard Gboard overhaul (fully Compose):** large 50dp keys with 5dp gaps, top 1–0 number row
  (default on, toggleable in keyboard options/app settings), EN QWERTY + single-shift/caps-lock, full Persian
  layout, numbers/symbols pages, spacebar language label, blue mic/enter keys, hold-to-delete backspace,
  toolbar (hidden when idle status, Copy/Clear with 22dp icons, all-94-language voice picker, translate toggle +
  Auto/target chip, options panel, hide), translate target picker (82 languages + Auto with search), icon sizes
  22–25dp. **Backspace bug fixed:** previously it did not cancel active dictation; now backspace/space/enter/
  manual keys cancel dictation, finish composing and edit/delete immediately (hold-to-delete repeats after
  450 ms). Race fixed: cancelled/replaced session `finally` no longer clears the new session's listening state.
  No brand text and no duplicate transcript preview; translated text replaces composing span in the field only.

### Test, coverage & manual verification (all green)
- Tests: library JVM **59**, library instrumented **11**, sample JVM **56**, sample instrumented **45**, Rust
  wrapper **21** unit tests. Host + emulator suites include real TinyTranslate `fa→en` and `en→fa`, real
  `TinyTranslate.create` on Android, repository HTTP download tests, keyboard panel/language/target/options
  Compose tests, main-app real end-to-end Auto+translation+persistence test.
- Coverage (merged JaCoCo 0.8.16): library **90.27% line / 70.77% branch / 88.10% method / 82.57% instruction**;
  sample **92.92% line / 72.11% branch / 85.33% method / 91.16% instruction**; Rust wrapper **90.88% line /
  90.16% function / 86.03% region**. Regression gate OK; **100% target still not met** (gaps: Compose/Android
  glue, interface defaults, hardware codec/IME paths; documented in `docs/TESTING.md`).
- Manual emulator checks (API 34 x86_64, debug + release APK): Auto language detection on fa sample; real
  translation card showing `This document is based on this information leak…`; keyboard screenshots with clean
  toolbar, number row, translate toggle/target chip, options panel, Persian layout; target sheet search; Persian
  RTL UI/settings; no crash/FATAL EXCEPTION in logcat. Debug-key signed release APK built and verified; ARM ABIs
  compiled + ELF-verified only.
- Release **1.4.0** (versionCode 5, versionName 1.4.0): APK (16.02 MB), universal AAR (3.51 MB, 3 ABIs +
  both catalogs), JAR (437 KB), SHA256SUMS staged in `releases/`; checksums verified; AAR/native verified
  (35 JNI exports); 1.3.0 files removed. The **release APK** was installed fresh on the API 34 emulator
  (`versionCode=5`, `versionName=1.4.0`, `ime list -a -s` shows VoiceImeService), models + translator packs
  were installed, and an end-to-end file transcription confirmed Auto → `Detected · فارسی` → translated English
  card with zero FATAL EXCEPTION log entries.


## v1.5.0 — model updates (auto/manual) + critical review council fixes (2026-12-31)

### Feature: automatic & manual model updates
- Added committed HTTPS update manifest `catalog/model-update-manifest.json` (schema 1, catalogEpoch 1, manifestVersion 1):
  41 speech assets (VAD/TinyLID/tinypar + 38 packs) + 247 TinyTranslate assets, generated/verified by
  `tools/build_update_manifest.py` (`--check` wired into `build.sh`; version must increase on regeneration).
- Sample repository: `HttpManifestFetcher` (HTTPS/localhost, redirect re-validation, 2 MB cap, connect/read/total
  timeouts, cancellation), strict `ModelUpdateManifestParser` (duplicate JSON keys rejected, safe tokens, unique
  ids *and* file/download names, namespace/epoch/completeness/anti-rollback/same-version hash checks),
  `checkModelUpdates()` (updates only installed assets, persists accepted manifest + `rawSize` receipts, refreshes
  unchanged receipts), `applyModelUpdates()` (stale/deleted/duplicate plan rejection, target-hash part stamps,
  double SHA-256 verification, per-asset raw+meta backups, **all-or-nothing batch commit/rollback** on failure or
  cancellation, crash recovery with `recoverBackups()` at startup, read-back metadata verification, storage epoch
  checks preventing resurrection after clear/delete, shared per-directory/asset locks + atomic `StoreState`).
  Legacy receipts without `rawSize` are SHA-verified before fallback; old models stay resolvable/usable offline
  while an update is pending/failed. Saved manifest persists overrides for future uninstalled downloads;
  `refreshModelMetadata()` reloads it for long-lived keyboard repositories.
- UI/controller: Settings → Model updates with persisted **Automatic model updates** toggle (default on) and
  **Check & update models** button + progress/status (localized errors/plurals/live region), plus main-screen
  update banner. Auto-check runs on launch when models exist, defers while recording/transcribing/preparing,
  manual check reports localized busy state instead of cancelling work; during Updating Record/Open-file/language/
  translation controls are disabled/guarded; Clear cancels in-flight apply without recreating/preparing; updates
  recreate engine, re-prepare when needed, retranslate existing results; keyboard invalidates translator without
  closing an active ASR session and closes ASR at next session boundary. Cache count now counts all installed
  model files (speech+translation) and Clear enables accordingly.

### Critical review council (3 specialist subagents) — findings fixed
- **Security/correctness reviewer:** identified manifest-before-apply making old models unusable on failure
  (fixed with usable fallback + rawSize/legacy hash verification + batch rollback/backups/crash recovery);
  stale second repository downgrade risk (fixed with `refreshModelMetadata` + generation split + shared
  directory/asset locks + atomic store state); check/clear/install cancellation races (added cancellation checks
  through fetch/hash/decompress/final commit, storage epoch, NonCancellable rollback, controller cancelled-finally
  guard); post-move meta failure losing old model (raw+meta backups + read-back verification); unescaped
  revisions/duplicate JSON keys (token regex + strict JSON parser + read-back); weak stale-plan validation
  (manifest version/old+new raw/gz hashes/sizes/translation flag/receipt match/not-deleted); manifest rollback and
  same-version mutation (accepted version+hash enforcement + generator version bump rule); duplicate file/download
  names and stale `.part` reuse (unique names + target-hash sidecar stamp); unbounded total fetch deadline (total
  timeout + cancellation checks).
- **Flow/UI/testing reviewer:** fixed update during `Preparing` leaving stuck state (pre-checks defer updates while
  busy; preparation always reset before recreate/re-prepare); disabled actions/guarded controller during Updating;
  main-screen update indicator; clear-during-apply cleanup; external generation invalidation in MainController;
  retranslation after update; localized update errors/plurals/InvalidInput no raw English; cache/clear counting for
  translation-only installs; auto-off cancels in-flight check; progress includes byte counts; main-screen banner
  and busy disables; added tests for all above.
- **Product/architecture reviewer:** fixed corrupted/legacy receipt acceptance (rawSize + hash verification); fixed
  keyboard hide-during-prepare starting mic in background; fixed keyboard Clear leaving committed field text
  (tracked inserted span + cursor-adjacent suffix check + `deleteSurroundingTextInCodePoints`, surrogate-safe
  backspace); applied paragraphing to live dictation via `ListeningOptions.paragraphing` (file already used
  `TranscribeOptions`) and corrected tinypar download wording; hardened auto-LID against leading silence
  (per-second retries, silent pre-roll trim, overflow sliding window with confidence floor) + test; main-app
  translation target defaults to Automatic/opposite (fa↔en) with localized same-language error and target picker
  auto row; keyboard repository metadata refresh; locale/theme refresh on keyboard show; added missing Persian
  letter «ژ» and Persian number-row digits (all 32 letters tested); FastSheet consumes surface taps without hiding
  semantics + tests; responsive compact keyboard toolbar; stale translation cancellation on record/file; atomic
  batch update rollback; minor localization/RTL/no-results/copy fixes.

### Tests, coverage, verification (all green)
- Tests: library JVM **61**, library instrumented **11**, sample JVM **83**, sample instrumented **51**, Rust
  wrapper **21** unit. New suites cover manifest/parser/fetcher safety, HTTP update/rollback/cancellation/clear
  races/recovery/stale-repo, controller auto/manual/busy/deferral/generation flows, keyboard hide-clear-refresh
  flows, panel Persian letters/digits/compact toolbar, FastSheet surface/scrim, settings/banner, real ViewModel
  manifest auto/manual persistence on Android.
- Coverage (merged JaCoCo 0.8.16): library **89.90% line / 70.15% branch / 87.76% method / 82.60% instruction**;
  sample **93.15% line / 71.41% branch / 85.17% method / 90.45% instruction**; Rust wrapper **90.88% line /
  90.16% function / 86.03% region**. Regression gate OK with updated floors; **100% target still not met** (gaps
  documented in `docs/TESTING.md`).
- Emulator (API 34 x86_64): debug keyboard screenshots regenerated (clean compact toolbar, translate target
  chip, options panel, complete Persian layout with ژ and Persian digits); new screenshot 18 shows Settings →
  Model updates + file-based model storage count. Release 1.5.0 built, staged and verified (AAR/JAR/APK checksums,
  AAR verification, 35 JNI exports); release APK installed/launched on emulator with live HTTPS manifest check
  verified against raw GitHub main.


## v1.6.0 — full-codebase council review, security/lifecycle hardening, Gboard parity + UX fixes (2027-01-01)

### Council review (4 specialized subagents) and fixes
- **Gboard/IME specialist** — fixed: non-cooperative prepare cancel/hide no longer starts capture (active-session
  token + coroutine checks + remove synchronous live slot clear); stop→quick-start race isolates stale session
  events; EditorInfo actions/input kinds wired (Search/Send/Go/Next/Done/Previous performEditorAction; numeric/
  phone default numbers page; email/URI quick key); InputConnection selection deletion + collapsed-cursor suffix
  check; Persian-localized ?123/symbols with Persian digits, ؟؛،«»٪ and ZWNJ key; typing layout independent from
  auto detection + persisted; caps dot/haptics/pressed backspace; full-height options/picker panels replacing the
  toolbar, browse/search modes with 3-row in-keyboard search keypad; RTL system locales force LTR key order;
  editor action Enter icons/descriptions; status live region; toggleable semantics; preparing counts as mic busy;
  localized errors/no-length/results; options switch-keyboard row; searchable target picker filtering source
  language; selected semantics/RTL alignment in pickers. Additional Gboard extras not implemented (word
  suggestions/autocorrect, emoji/clipboard picker, long-press alternates, spacebar cursor drag, swipe-backspace)
  are listed as remaining gaps.
- **Security/correctness specialist** — fixed High/Medium findings: native model/session lifetime ordering
  (`EngineCoordinator.awaitLiveSessionClosed`, live slot cleared only on job completion, unload under loadLock,
  close joins all active jobs without timeout before freeing models/worker; sample callers await teardown);
  LivePipeline switch-before-AUTO-lock sets locked/flushes pre-roll and new session frees previous handle;
  engine state commits only on successful switch/load, canonical language/files keys; persisted-manifest
  anti-rollback rechecked under shared directory lock; batch journal + atomic committed marker + tracked rollback
  + generation-before-commit + directory-wide batch lock; TranslateCoordinator NonCancellable load/cancel handle
  guard, load-before-swap keeping old pair on failure, atomic close (no double free, background lock wait);
  JNI void `filePush`/`fileFinish` error checks + LAST_ERROR clear-on-read; storage epoch for `installFromUrl`;
  bundled stream close-on-cancel; meta backup ordering; main-controller startJob cancellation/collectLive guard;
  external `file://` URI restriction; cache free-space/temp sweep; Long arithmetic; option validation; unused
  FileProvider removed + backup disabled; auto-update unmetered gate including toggle-on. Remaining noted items:
  main-thread disk metadata stats in a few paths, FilePipeline LID confidence heuristic (overflow-preserving fix
  added; speech-seconds threshold added), main download cancel affordance.
- **QA/coverage specialist** — fixed/added: real `InputConnection` helper tests (selection/edit/EditorInfo),
  real AppPrefs keyboard/layout round-trip, batch-journal/committed-marker/anti-rollback tests,
  TranslateCoordinator whitespace/cancel/close/failed-switch tests, FloatBuffer overflow tests, NativeWorker
  tests, real speech file pieces assertion, main language persistence, prep-failure retry, clear-confirm/preserve
  transcript, unmetered gate tests, default-interface smoke tests; strengthened weak assertions and docs counts;
  `run-instrumented-tests.sh` now defaults to both test modules and restores animation scales; `fetch_test_assets.py
  smoke` now includes the `ca` sample; coverage floors updated honestly after new hardening branches.
- **Product/UI specialist** — fixed: RTL system locale mirrored keys; prep-failure dismiss/retry; clear confirmation
  + preserved transcript + surfaced failure; main recognition language + keyboard typing layout persistence;
  EditorInfo actions; switch-keyboard option + IME subtitle `fa_IR`/`en_US`; ZWNJ; live download progress emitted
  before resolve; localized errors + canonical ambiguous pack resolution; dark-theme status/nav bar icon contrast;
  resolved auto translation target card label; transcription Share shares transcript; model-update busy hint/switch
  disable/Updated banner dismiss+auto-hide/unmetered auto; transcript auto-scroll; Persian paragraphing copy fixed;
  localized Persian language-name search (Locale display names in language sheets and IME pickers); keyboard
  settings gear opens Settings via `KeyboardSettingsActivity`; larger switch/segmented touch targets; screenshots
  regenerated (01/04/12/13/14/15/17/18/19) including real in-keyboard language search.

### Final tests, coverage, verification
- Tests: library JVM **68**, library instrumented **11**, sample JVM **100**, sample instrumented **60**, Rust
  unit **21** — all green.
- Coverage (merged JaCoCo 0.8.16): library **89.23% line / 67.97% branch / 87.28% method / 80.56% instruction**
  (2105/2359, 1078/1586, 659/755, 17100/21226); sample **93.98% line / 71.60% branch / 87.01% method / 90.49%
  instruction** (6000/6384, 2660/3715, 1319/1516, 54674/60420); Rust wrapper llvm-cov **91.10% line / 90.16%
  function / 86.46% region** (1003/1101, 165/183, 1111/1285). `coverage_summary.py --gate --modules
  library,sample,rust` → **GATE OK**. 100% target not met; gaps documented in `docs/TESTING.md`.
- Native: host + Android ABIs rebuilt (`tools/build-host-native.sh`, `tools/build-all-abis.sh`), `tools/verify-native.sh`
  → **NATIVE VERIFICATION OK** for arm64-v8a / armeabi-v7a / x86_64 (35 JNI exports, 16 KB aligned), JNI
  LAST_ERROR clearing + void error propagation added and covered by `NativeBridgeTest`.
- Emulator API 34 x86_64: debug + release UI verified live — TinyASR IME active, English/Persian layouts,
  in-keyboard language search typing “ger” filtering to Arabic (Algerian)/Deutsch, full-height options panel with
  Switch keyboard (no clipping), search-action Enter key, top number row, model updates status “All installed
  models are up to date.” against the published HTTPS manifest, and screenshots 01/04/12/13/14/15/17/18/19
  regenerated from the final debug build.
- Docs synchronized: README, TESTING, MODEL_UPDATES, API, ARCHITECTURE, BUILDING, PUBLISHING, USAGE_FA, releases/
  README, screenshots, test counts/floors/coverage. Release 1.6.0 (versionCode 7, versionName 1.6.0) built/staged/verified and pushed under `releases/` with
  SHA256SUMS: APK **16.14 MB**, universal AAR **3.54 MB**, JAR **460 KB**; release APK installed on the API 34
  emulator, live auto model-update check showed “All installed models are up to date.” against the published
  HTTPS manifest, TinyASR IME bound/enabled and keyboard shown, no FATAL exceptions. JitPack still 401; ARM ABIs
  compile/ELF-verified only (no ARM device here).


## v1.7.0 — Gboard suggestions/gestures, WorkManager updates/channels/per-model deletion, quality gate (2027-01-01)

- **Keyboard (section 1):** suggestion strip + `SuggestionEngine` with user dictionary persistence and EN/FA
  auto-correct; emoji page (48 emoji); clipboard paste from options; long-press alternate-character popup; swipe
  Backspace word delete; spacebar horizontal drag cursor movement; long-press language cycling. Tested via
  `SuggestionEngineTest` (2), controller suggestion/autocorrect/paste/deleteWord/moveCursor/cycle tests, and
  `VoiceImePanelTest` (chips, emoji, options paste, long-press language, alternate popup, swipe-backspace,
  spacebar drag).
- **Updates (section 3):** WorkManager 2.12 periodic background updates (unmetered + charging + battery-not-low,
  backoff, unique work) with notifications + POST_NOTIFICATIONS request; Stable/Beta channels with checked beta
  manifest (`catalog/model-update-manifest-beta.json`); per-asset installed-model list + delete confirmation
  preserving transcript and recreating warm engines. Tested via `ModelUpdateWorkerTest` (4), `MainControllerTest`
  (channel persistence/URL switch, delete asset/error/cache), `MainScreenTest` (channel selector, per-asset delete
  dialog), `MainViewModelInstrumentedTest` (WorkManager constraints/unique periodic), repository installFromUrl/
  clear-race/resolve tests and `ModelInstallerSafetyTest`.
- **Quality (section 5):** `tools/release_gate.sh --quick|--full` + `.githooks/pre-push`; golden screenshot
  regression tests (3 baselines in `sample/src/androidTest/assets/goldens/`); expanded critical-path tests.
  Deferred/documented: Macrobenchmark baseline profile, Rust handle-table registry (long-term), word-prediction
  neural/autocorrect engine (lightweight dictionary used instead), delta model updates.
- **Verification:** final tests — library 68 JVM / 11 instrumented, sample 116 JVM / 67 instrumented, Rust 21; all
  green. Coverage — library **89.23% line / 67.91% branch / 87.28% method / 80.56% instruction**; sample **93.41%
  line / 70.59% branch / 85.17% method / 90.54% instruction**; Rust **91.10% line / 90.16% function / 86.46%
  region**; gate OK with updated sample floors; 100% target not met (gaps documented). Release **1.7.0** (versionCode
  8) staged in `releases/` with APK/AAR/JAR/SHA256SUMS; AAR verification OK; release APK verified on API 34
  emulator (versionName 1.7.0, IME bound/shown, installed-model list/update controls render, no FATAL; live HTTPS
  model-update check verified on 1.6 release with the same manifest URL); raw URLs verified HTTP 200 after push,
  1.6 files removed/404. JitPack still 401; ARM ABIs compile/ELF-verified only.


## v1.8.0 — Nava rebrand, Gboard redesign, dictation/translation reliability, privacy-clean screenshots (2027-01-02)

- **Privacy/screenshots:** deleted the accidentally captured launcher screenshot (which exposed local apps such as
  Resan Debug) and removed the status/notification bar from every documentation screenshot (no third-party
  notification icons or app names remain); removed stale pre-rebrand screenshots and regenerated the remaining 8
  from the final debug build. Old commits still retain historical blobs unless history is explicitly rewritten.
- **Brand:** product renamed to **Nava** (app label, IME label/subtype, permission/about text, README/docs) with a
  new gradient adaptive launcher icon (wave-V mark); package/artifact identifiers remain `tinyasr` for library
  compatibility.
- **Gboard redesign:** top strip combines suggestions/status and copy/clear/translate/target/settings plus the mic
  button at top-right; bottom row has globe layout key, ?123, comma, emoji, space, period, editor-aware Enter;
  bottom gutter has hide chevron and globe voice-language button; keys have 10dp radius, subtle shadow, 5dp gaps,
  8dp row spacing and press-preview bubbles; Persian layout matches Gboard (`ضصثقفغعهخحج` /
  `شسیبلاتنمکگ` / `ظطژزرذدپوچ` with چ adjacent to backspace).
- **Voice/translation reliability:** replaced fragile `setComposingText` usage with verified
  `replaceBeforeCursor` span updates for partial/final/translated dictation, fixed stale-word replacement on real
  `EditableInputConnection`, kept AUTO as the active session language after detection, reset suggestion state on
  dictation, and verified real end-to-end keyboard translation (Persian speech → English) plus two consecutive real
  EditText dictation sessions without duplication (`ImeRealTranslationTest`). Keyboard theme now follows the system
  light/dark configuration rather than the app's manual theme.
- **Verification:** tests — library 68 JVM / 11 instrumented, sample 116 JVM / 70 instrumented, Rust 21; all green.
  Coverage — library **89.23% line / 67.95% branch / 87.28% method / 80.57% instruction**; sample **93.52% line /
  70.92% branch / 85.13% method / 90.68% instruction**; Rust **91.10% line / 90.16% function / 86.46% region**;
  gate OK (updated floors); **100% target still not met** (documented gaps). Release 1.8.0 (versionCode 9) staged
  under `releases/` with checksums; AAR verify OK; release APK tested on API 34 emulator; raw URLs verified HTTP 200
  after push and old 1.7 files removed/404. JitPack still 401; ARM ABIs compile/ELF-verified only.


## v1.9.0 — Nava brand, rounded iconography, cleaner Gboard toolbar/globe, final test pass (2027-01-02)

- **Brand:** renamed the product to **Nava** (wave) across app label, IME service/subtype labels, permission and
  about strings, launcher icon comment, README/docs; technical package/artifact IDs stay `tinyasr` for
  compatibility. Adaptive icon is the rounded gradient voice-wave mark.
- **UI/UX fixes from feedback:** translation icon and language chip no longer touch — all toolbar actions use
  40dp circular touch targets with 4dp spacing, target chip is a separate pill between translate and gear;
  replaced menu-like sliders with a rounded filled gear and thin line icons with consistent rounded
  Material-style translate/mic/copy/close/check/emoji/backspace/shift/search/globe icons; removed the duplicate
  bottom-row globe and mismatched icon sizing by using one 22dp globe in the 36dp gutter button (tap toggles
  English↔Persian typing layout, long-press opens voice-language picker; Options also exposes voice language).
  Bottom row is `?123 · comma · emoji · space · period · editor-aware Enter`. Persian key order and top mic
  preserved; screenshot captures now crop both status and navigation bars.
- **Tests & coverage:** library 68 JVM / 11 instrumented, sample 116 JVM / 70 instrumented, Rust 21 — all green;
  goldens regenerated for the new toolbar/bottom row (`ime_english_light`, `ime_persian_light`, `main_empty_light`).
  Coverage: library **89.23% line / 67.95% branch / 87.28% method / 80.57% instruction**; sample **93.62% line /
  70.85% branch / 85.05% method / 90.78% instruction**; Rust **91.10% line / 90.16% function / 86.46% region**;
  `COVERAGE GATE OK` (100% target still not met). Release 1.9.0 (versionCode 10) built/staged/checksummed/verified
  on API 34 emulator; raw release URLs verified HTTP 200, old 1.8.0 artifacts removed/404.


## v1.10.0 — Nava brand, Gboard layout polish, downloadable mirrors, translation retry/prefetch, smarter suggestions (2027-01-02)

- **Nava brand:** all visible product strings (app label, IME labels, permissions/about), icon comment, README/docs
  and release artifact names moved to **Nava** (نوا); technical package/class/coordinate IDs stay `tinyasr` for
  compatibility. Version 1.10.0, versionCode 11.
- **Keyboard UI/UX:** globe language key moved into the Gboard bottom row (filled Material globe icon, tap toggles
  layout, long-press opens language picker); bottom row `?۱۲۳/123 · comma · emoji · globe · pill space · period ·
  pill Enter`; gutter has hide chevron + keyboard-switch icon; keys 53dp tall, 4dp gaps, 6dp row spacing, 12dp
  corners; `?123` text reduced to 15sp; toolbar actions spaced with separated globe target pill; option rows have
  rounded globe/translate/keyboard/copy icons + chevron; IME window navigation-bar color and icon appearance follow
  the keyboard palette/system theme (verified on emulator screenshot; no black bottom mismatch); Persian status text
  uses `TextDirection.Rtl` and suggestions use RTL row order.
- **Suggestions & emoji:** expanded vocabularies, context bigrams, imported system personal dictionary + persisted
  learning (Gboard private data unavailable by platform design); categorized 8-tab emoji grid (~400 emoji).
- **Downloads & translation:** essential speech/translation assets mirrored byte-identically under `mirrors/`
  (SHA-256 matches catalogs; `mirrors/SHA256SUMS`); `DownloadMirrors` adds official → repo mirror → ghproxy/gh-proxy/
  raw.githack/jsDelivr → hf.co/hf-mirror candidates with SHA-256 verification and 30-min resumable timeout;
  translation prefetch on toggle with toolbar progress; failed translator pair is closed/null so retry works;
  simultaneous toggle during listening covered. Real-network probe on API 34 emulator downloaded the fa→en
  translation pair and ran real TinyTranslate (`سلام، حال شما چطور است؟` → English containing "Hello") in ~18s.
  Real `EditText` two-dictation no-duplication and real TinyTranslate keyboard translation tests still pass.
- **Final verification:** library 68 JVM / 11 instrumented; sample 120 JVM / 70 instrumented; Rust 21 — all green.
  Coverage: library **89.23% line / 67.95% branch / 87.28% method / 80.57% instruction**; sample **93.80% line /
  70.61% branch / 85.23% method / 91.79% instruction**; Rust **91.10% line / 90.16% function / 86.46% region**;
  `COVERAGE GATE OK` (100% target still not met). Screenshots regenerated clean (top status + bottom nav cropped),
  goldens regenerated; release 1.10.0 staged/checksummed/AAR-verified/installed on API 34 emulator and raw URLs
  verified after push.
