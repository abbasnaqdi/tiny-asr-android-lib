# Verification Record (v1.3.0, 2026-12-31)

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
