# Verification Record (v1.5.0, 2026-12-31)

Environment: Linux x86_64, JDK 21.0.13.1, Android SDK 37.1 / build-tools 37.0.0, NDK 28.2.13676358 (r28c),
rustup 1.101.0, Gradle 9.9.4, AGP 9.5.3, Kotlin 2.5.0, Compose BOM 2026.12.00, JaCoCo 0.8.16, Kover 0.9.11,
jni 0.22.5, API 34 x86_64 emulator (`sdk_gphone64_x86_64`, Android 14).

## Catalog and native

- `python3 tools/build_catalog.py --check-upstream catalog/tinyasr-catalog.json` → `UPSTREAM CHECK: OK`.
  38 packs, 100 pack-language entries, 94 canonical codes, 73 base languages, 79 LID classes; pinned upstream
  `c2e03f26442ab2e4b9e14c3919a85eede2f86d84`, HF revision `0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239`.
- `tools/build-all-abis.sh` + `tools/verify-native.sh` → 29 JNI exports, NEEDED only libc/libdl/libm,
  16 KB LOAD alignment for arm64-v8a, armeabi-v7a (+NEON), x86_64.
- Upstream `libtinyasr.a`: 22.2–27.3 MB; our `libtinyasr.so` 1.27–2.14 MB unstripped (0.86–1.70 stripped).
- `tools/verify-aar.sh releases/tinyasr-android-1.2.0.aar` → AAR VERIFICATION OK (3 ABIs, `TinyAsr`,
  `JniNativeBridge`, catalog resource).

## Tests and coverage (final v1.2.0 run)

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
