# Verification Artifacts and Captured Command Outputs

Date: 2026-12-30. Host: Linux x86_64, 20 logical CPUs, JDK 21.0.13.1, rustup
toolchain 1.101.0 (`~/.cargo/bin` first in PATH), cargo-ndk 4.1.2, Android NDK
28.2.13676358 (r28c), Android SDK platforms 26–37.1; emulator API 34 x86_64
(`sdk_gphone64_x86_64`, Android 14, 1080×2400 @420 dpi), adb root.
Repository HEAD at verification: local `main` (2 commits at time of capture),
tag `1.0.0`. Working tree clean apart from final doc/tooling edits.

## 1. Catalog verification

```
$ python3 tools/build_catalog.py --check-upstream catalog/tinyasr-catalog.json
UPSTREAM CHECK: OK
```
Counts (tests + JSON): 38 packs, 100 pack-language entries, 94 distinct codes,
73 base languages, 79 TinyLID classes (78 languages + `other`), 74 LID→ASR
supported, LID-only `['ca', 'ne', 'sw', 'tl']`, defaults `en→en-ru-uk`,
`fa→fa`, `bn→bn`; pinned upstream `c2e03f26442ab2e4b9e14c3919a85eede2f86d84`,
HF `0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239`. Pack totals: 1,354,486,382
bytes gzip, 1,557,228,979 bytes raw.

## 2. Native builds and ELF verification

```
$ tools/build-all-abis.sh
arm64-v8a: libtinyasr.so 1.6M | Machine: AArch64 | NEEDED: libc.so libdl.so libm.so | JNI exports: 29 | LOAD align: 0x4000
armeabi-v7a: libtinyasr.so 1.1M | Machine: ARM | NEEDED: libc.so libdl.so libm.so | JNI exports: 29
x86_64: libtinyasr.so 1.9M | Machine: Advanced Micro Devices X86-64 | NEEDED: libc.so libdl.so libm.so | JNI exports: 29 | LOAD align: 0x4000
NATIVE VERIFICATION OK for arm64-v8a, armeabi-v7a, x86_64
```
(Committed files show `.symtab`; packaged AAR copies are stripped by AGP:
1,233,352 / 862,212 / 1,694,744 bytes, same ELF layout, alignment, NEEDED and
dynamic JNI exports.)

## 3. Test execution counts (final runs)

| Suite | Result |
| --- | --- |
| Library JVM (`:library:testDebugUnitTest`) | **76 tests, 0 failed** |
| Sample JVM (`:sample:testDebugUnitTest`) | **3 tests, 0 failed** |
| Rust unit (`cargo test --locked`) | **15 tests, 0 failed** |
| Rust real-model (`engine_models`, release) | **4 tests, 0 failed** (session 10 s fa, file en, LID, resample) |
| Library instrumentation (`:library:connectedDebugAndroidTest`) | **6 tests, 0 failed** |
| Sample instrumentation (`:sample:connectedDebugAndroidTest`) | **21 tests, 0 failed** (17 UI + 3 activity + 1 VM end-to-end) |
| Consumer instrumentation (`consumer-test`, committed) | **2 tests, 0 failed** |
| Bundled/direct-DSL consumer check (temp consumer copy with `tinyasr-android-1.0.0-fa.aar`) | **4 tests, 0 failed** (bundled offline fa in fresh dir; direct `modelFiles` DSL; base tests) |

Emulator connected test durations from XML: library
`publicApiExplicitPersianAndAutoEnglish` 1.806 s,
`mediaCodecDecodesAacMp3OpusFlacAndTranscribes` 4.705 s,
`micPermissionCaptureAndLiveInference` 0.526 s; sample
`explicitPersianFileThenAutoEnglishFileAndSettings` 2.764 s.

## 4. Multilingual real-inference output (host, FLEURS clips)

```
LANG fa (fa): این سند بر اساس این درز اطلاعاتی است و به اختلاف مرزی مربوط می‌شود که در آن فلسطین خواستار
LANG en (en-ru-uk): However, due to the slow communication channels. Styles in the West could lag behind by 25 to 30 years.
LANG zh-Hans (zh): 这并不是告别，这是一个篇章的结束，也是新篇章的开始。
LANG ja (ja): インターネットで敵対的環境構成について検索すると、おそらく現地企業の住所が出てくるでしょう。
LANG de (fr-de): Für die besten Aussichten auf Hongkong sollten sie die Insel verlassen und zugegeben werden.
LANG ar (ar): تشكلت في المحيط الأطلسي ليوم عاشر عاصفة مسماة لموسم الأعاصير الأطلسية، العاصفة شبه الاستوائية جيري.
LANG hi (hi-mr-ur): कुछ अणुओं में अस्थिर केंद्रक होता है जिसका मतलब यह है कि उनमें थोड़े या बिना किसी झटके से टूटने की प्रवृत्ति होती है.
VARIANT zh-Hans: 这并不是告别，这是一个篇章的结束，也是新篇章的开始。
VARIANT zh-Hant: 這並不是告別，這是一個篇章的結束，也是新篇章的開始。
LID en -> en 0.9294
LID fa -> fa 0.9759
LID ja -> ja 0.9836
LID de -> de 0.5951
LID ar -> ar 0.9343
LID hi -> hi 0.9602
LID zh -> zh 0.9699
```
(German FLEURS clip was trimmed to 10 s; tail differs from the full sentence.
Tests assert script + keyword sets, not exact strings.)

## 5. Host performance and memory

```
$ /usr/bin/time -v java -Xmx2g Test   # /tmp/jnitest harness, host libtinyasr.so, 4 threads
version=10
bigCores=20
loadModels=... ms=173.44    # fa.tzf + silero_vad.onnx + tinypar.tpar, threads=4
transcribe ms=195.41 pos=10.0 dur=10.0   # 10 s fa FLEURS file, beam default
fa detect=fa	0.9759
en detect=en	0.9294
resampled len=1600
Elapsed (wall clock) time: 0:00.56
Maximum resident set size (kbytes): 133124
```

## 6. Emulator memory (sample app after Persian inference)

```
$ adb shell dumpsys meminfo com.tinyasr.sample
  Native Heap    75146    75124        0       50    76136    86388    78441    2249
  Java Heap:      9992                          26580
  TOTAL PSS:   143573     TOTAL RSS:  233548    TOTAL SWAP PSS: 371
```

## 7. Coverage (final)

```
$ python3 tools/coverage_summary.py --gate
| library | instruction | 82.31% | 17367/21099 |
| library | line        | 90.49% | 2113/2335   |
| library | branch      | 73.23% | 1075/1468   |
| library | method      | 83.17% | 687/826     |
| sample  | instruction | 86.96% | 11273/12964 |
| sample  | line        | 86.36% | 969/1122    |
| sample  | branch      | 61.47% | 327/532     |
| sample  | method      | 86.25% | 232/269     |
| rust    | line        | 91.64% | 811/885     |
| rust    | function    | 91.78% | 134/146     |
| rust    | region      | 86.82% | 935/1077   |
COVERAGE GATE OK (regression floors; 100% target not yet met where noted)
```
Rust per-file lines: `resample.rs` 98.11%, `engine.rs` 93.85%, `jni_api.rs`
91.56%, `affinity.rs` 91.67%, `event.rs` 75.47%. Reports are in
`build/reports/coverage/` and module `build/reports/jacoco/merged/`.

## 8. Mutation check (targeted)

```
$ tools/mutation_check.sh
KILLED:   Kotlin resolver _/- equivalence (tests failed as expected)
KILLED:   Kotlin installer raw SHA check inverted (tests failed as expected)
KILLED:   Rust event rounding (tests failed as expected)
KILLED:   Rust resampler 16k passthrough (tests failed as expected)
MUTATION CHECK OK (all mutants killed)
```
(Note: the installer SHA line moved slightly after this run due to a metadata
error-handling edit; the same raw SHA comparison is still mutated and covered by
`ModelManagerTest`.)

## 9. AAR and consumer

```
$ tools/verify-aar.sh
AAR: .../library/src/main/... library-release.aar (2.2M)
jni/arm64-v8a/libtinyasr.so: 1.2M ELF 64-bit LSB shared object, ARM aarch64
jni/armeabi-v7a/libtinyasr.so: 844K ELF 32-bit LSB shared object, ARM, EABI5
jni/x86_64/libtinyasr.so: 1.7M ELF 64-bit LSB shared object, x86-64
AAR VERIFICATION OK
```
POM: `com.github.abbasnaqdi:tinyasr-android:1.0.0` (aar), dependencies
`kotlinx-coroutines-core:1.11.0`, `kotlin-stdlib:2.5.0`. Consumer resolved the
AAR from `mavenLocal()` and passed its 2 instrumented tests on the emulator.

## 10. Publication status

Local Maven publication and consumer resolution: verified. GitHub push: **done** to
`git@github.com:abbasnaqdi/tiny-asr-android-lib.git` (`main` + tag `1.0.0`; the repo uses
Git SHA-256 object format, local history was converted via fast-export/fast-import). JitPack
build: **blocked** — the GitHub repository is private (unauthenticated GitHub API 404; JitPack
returns HTTP 401 "Repo not found or no token provided"). Make the repository public (or configure
a JitPack token) to let JitPack build the committed `jitpack.yml`. See `docs/PUBLISHING.md` §7.


## 11. Distribution artifacts (`./build.sh`, version 1.0.0)

Full table in `docs/ARTIFACT_SIZES.md`. Summary:
- Upstream `libtinyasr.a` (`--features c-api`): host 26.58 MB; Android arm64-v8a 26.55 MB,
  armeabi-v7a 22.21 MB, x86_64 27.30 MB.
- Our `libtinyasr.so`: arm64-v8a 1.57 MB unstripped / 1.23 MB stripped in AAR; armeabi-v7a
  1.27 / 0.95 MB; x86_64 2.14 / 1.85 MB; all 3 combined 5.23 MB → 4.18 MB; host 2.11 MB (after Rust 1.101.0 + jni 0.22.5 upgrade).
- AARs (final build after adaptive-switching additions): universal model-free 2.38 MB; per-ABI
  1.12 / 1.01 / 1.26 MB; bundled `-fa` 41.00 MB, `-en` 38.58 MB, `-auto-en-fa` 78.28 MB;
  `SHA256SUMS` in `dist/1.0.0/`.


## Release APK and GitHub Release workflow (2026-12-31)

- `./gradlew :sample:assembleRelease` builds `sample/build/outputs/apk/release/sample-release.apk`
  (13.8 MB, debug-key signed via the sample module's `signingConfig = debug`; `isMinifyEnabled = false`).
- Verified on the API 34 x86_64 emulator:
  - `adb install -r sample-release.apk` → `Success`;
  - `adb shell am start -n com.tinyasr.sample/.MainActivity` → PID alive, UI dump contains
    `TinyASR`, `Auto`, `Detects the spoken language`, `Speak.`, `Open file`, `Record`;
  - no `FATAL EXCEPTION` in logcat.
- `.github/workflows/release.yml` triggers on tags `v*`/`1.*` (and manual dispatch), builds the
  sample release APK + library AAR, and creates a GitHub Release with both assets + `SHA256SUMS`
  using `GITHUB_TOKEN` (`permissions: contents: write`). It was pushed with tag `v1.0.0`.
- GitHub Free check (docs, 2026): Releases and release assets (up to 2 GiB/file) work on public and
  private repos; Actions hosted runners are unlimited for public repos and 2,000 minutes/month for
  private repos. **Private-repo release downloads require a logged-in collaborator**, so the
  repository must be made public for anonymous APK download. Locally `GITHUB_TOKEN` is invalid (401)
  and the repo is private, so the remote release could not be verified from this environment.


## 9. Latest verification after dependency/toolchain upgrade (2026-12-31)

- **Latest stable versions checked online and applied:** Gradle wrapper 9.9.4 (was 9.9.3),
  core-ktx 1.20.0, activity-compose 1.13.1, lifecycle 2.11.1, JaCoCo 0.8.16; AGP 9.5.3,
  Kotlin 2.5.0, coroutines 1.11.0, Compose BOM 2026.12.00, Kover 0.9.11, JUnit 4.13.2,
  androidx test 1.3.0 / espresso 3.7.0 / uiautomator 2.4.1 were already the latest stable;
  `jni` crate 0.21 → **0.22.5** (JNI exports migrated to `EnvUnowned` + `Env`/`with_env`);
  rustup stable 1.96.0 → **1.101.0**; native libraries rebuilt for host + 3 Android ABIs and
  ELF-verified (29 exports, NEEDED libc/libm/libdl, 0x4000 alignment). Upstream TinyASR pinned
  revision `c2e03f2` is the latest upstream commit.
- **Tests re-run after upgrades:** 76 library JVM tests, 3 sample JVM tests, Rust 15 unit + 4
  real-model tests, 6 library instrumented, 21 sample instrumented, 2 consumer instrumented —
  all passing. `tools/rust-coverage.sh` fixed for Cargo 1.101 artifact layout + disabled LTO for
  accurate mapping: Rust line 91.64% / function 91.78% / region 86.82%; Kotlin library merged
  line 90.48% / branch 73.00% (instruction 82.87%, method 85.58%); sample 86.30% / 61.38%.
- **API simplification:** removed the mutable `TinyAsrConfigBuilder` DSL and shorthand fields;
  configuration is now only the immutable `TinyAsrConfig` data class with named arguments and
  defaults (`TinyAsr.create(context, config)`), plus `TinyAsr.create(context, language)`
  shorthand and `modelFiles: Map<String, File>` for local model overrides. Sample app, tests,
  consumer-test and docs updated.
- **Artifacts:** universal AAR 2.53 MB; per-ABI 1.12 / 1.01 / 1.26 MB; bundled fa 41.00 MB,
  en 38.58 MB, auto-en-fa 78.28 MB; native `.so` 1.82/1.27/2.14 MB unstripped
  (1.38/0.95/1.85 MB stripped in AAR). Sample release APK 13.8 MB rebuilt, installed and launched
  on the API 34 x86_64 emulator (`TinyASR`, `Auto`, `Open file`, `Record` visible; no crash).
- **Git author email:** all commits rewritten to `Abbas Naqdi <naqdi.ab@gmail.com>` (Gmail)
  and force-pushed with tags `1.0.0`/`v1.0.0` (SHA-256 object format preserved; same trees).
- **GitHub Actions failure emails:** root cause confirmed from the now-public Actions pages:
  “The job was not started because your account is locked due to a billing issue.” It was not a
  workflow/code bug. Because the account has no financial info, `.github/workflows/` was removed
  entirely, so no automatic runs/failure emails can occur. Release no longer needs Actions:
  `releases/` now contains APK + universal AAR + JAR + `SHA256SUMS` (only these four) for direct download,
  `tools/stage_release_assets.sh` stages local builds, and `tools/publish_github_release.sh`
  (or manual GitHub web UI) creates a GitHub Release with a free token/no payment if desired.
- **Latest-version recheck (end of 2026-12-31):** AGP 9.5.3, Kotlin 2.5.0, coroutines 1.11.0,
  Compose BOM 2026.12.00, core-ktx 1.20.0, activity-compose 1.13.1, lifecycle 2.11.1,
  androidx test 1.3.0/espresso 3.7.0/uiautomator 2.4.1, JUnit 4.13.2, Kover 0.9.11,
  JaCoCo 0.8.16, Gradle 9.9.4, jni 0.22.5, Rust 1.101.0 are the latest stable releases;
  upstream TinyASR commit `c2e03f2` is latest. Direct files verified: `sha256sum -c` passes,
  raw APK URL HTTP 200 (13,792,547 bytes), JAR contains `TinyAsr.class`, `JniNativeBridge.class`
  and `tinyasr-catalog.json`.


## 10. Sample app redesign + 1.1.0 release (2026-12-31)

- **UI/UX (Material 3 Expressive):** Expressive theme/motion/shapes, animated sun/moon theme toggle
  beside Settings, fixed dark-theme menu icon contrast, grouped settings cards with info dialogs and
  recommendations, Accuracy mode setting, English/Persian pinned at top of language sheet, Copy
  (with “Copied!” feedback) + Share + Clear transcript actions, “Open audio” hint with formats,
  English (default) / فارسی app language with RTL and persisted prefs, author credit
  (“Sample app by Abbas Naqdi” + GitHub link).
- **Tests:** 27 sample instrumented tests pass (was 21; added pinned order, theme toggle, copy/share
  callbacks, copied state, settings info dialogs, new controls, Persian↔English activity switch,
  clearModels/retryPrepare); 3 sample JVM tests pass; library tests unchanged and green. Sample
  merged coverage: **90.31% line / 62.41% branch / 86.04% method / 88.20% instruction** (gate OK).
- **Release APK 1.1.0 verified on API 34 x86_64 emulator:** installed `releases/tinyasr-sample-1.1.0.apk`,
  package `versionName=1.1.0 versionCode=2`; default English UI; theme toggle switches and updates
  icon description; Persian FLEURS file transcribed via FileProvider intent; tapping Copy shows
  “Copied!”; no crashes in logcat.
- **Screenshots regenerated:** `docs/screenshots/01_empty_light.png`,
  `02_language_sheet_light.png`, `04_settings_light.png`, `05_empty_dark.png`,
  `06_persian_result_light.png`, `07_persian_result_dark.png`, `08_english_result_light.png`,
  `09_recording_light.png`, `10_persian_ui_light.png`, `11_persian_settings_light.png`.
- **Release 1.1.0 files staged in `releases/`:** `tinyasr-sample-1.1.0.apk` (13.9 MB),
  `tinyasr-android-1.1.0.aar` (2.53 MB), `tinyasr-android-1.1.0.jar` (446 KB), `SHA256SUMS`
  (`sha256sum -c` passes). Library version default and consumer-test coordinate bumped to 1.1.0;
  tags `1.1.0`/`v1.1.0` pushed; GitHub Actions remain removed.
