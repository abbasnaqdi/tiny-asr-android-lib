# Verification Record (v1.2.0, 2026-12-31)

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

- `releases/tinyasr-sample-1.2.0.apk` 13.9 MB (versionCode 3, versionName 1.2.0); installed and launched on
  emulator; `ime list -a -s` shows `com.tinyasr.sample/.ime.VoiceImeService`.
- `releases/tinyasr-android-1.2.0.aar` 2.44 MB; `releases/tinyasr-android-1.2.0.jar` 356 KB (contains
  `TinyAsr`, `ModelSource`, `JniNativeBridge`, catalog); `releases/SHA256SUMS` verifies cleanly.
- Gradle wrapper/test config: `consumer-test` project removed; obsolete design-history docs pruned; `build.sh`
  builds local `dist/1.2.0/` variants (per-ABI + bundled AARs remain local; `releases/` keeps only 4 files).
