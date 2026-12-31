# Manual Build Instructions

Every command below was executed on the development host (Linux x86_64,
2026-12-31). Paths are relative to the repository root (`tiny-asr-lib`).

## 1. Required tools

| Tool | Verified version | Notes |
| --- | --- | --- |
| Linux x86_64 host | — | Build host only; consumers don't need it |
| Rust (rustup) | rustup toolchain `stable-x86_64-unknown-linux-gnu` = rustc/cargo **1.101.0** | `~/.cargo/bin` must come before `/usr/bin` (distro `/usr/bin/rustc` is 1.97.1 with host-only std) |
| Rust targets | `aarch64-linux-android`, `armv7-linux-androideabi`, `x86_64-linux-android`, host `x86_64-unknown-linux-gnu` | `rustup target list --installed` |
| cargo-ndk | 4.1.2 in `~/.cargo/bin` | `cargo ndk --version` via cargo |
| JDK | OpenJDK 21.0.13.1 | `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64` |
| Android SDK | `$HOME/Archive/Other/AndroidSDK` | `ANDROID_HOME`/`ANDROID_SDK_ROOT`; platforms 26–37.1; build-tools 34–37 |
| Android NDK | **28.2.13676358 (r28c)** | `ANDROID_NDK_HOME=$ANDROID_HOME/ndk/28.2.13676358` |
| Gradle | 9.9.4 wrapper (bundled `gradle/wrapper`) | `./gradlew --version` |
| Python | 3.14 (3.8+ works) | catalog + fixture + helper scripts |
| ffmpeg | any with aac/libmp3lame/libopus/flac | only for codec test fixtures |
| adb + emulator | API 34 x86_64 image | instrumentation tests |

### PATH fix (important)

`cargo ndk` invokes the `rustc` found on `PATH`. If `/usr/bin` precedes
`~/.cargo/bin`, the distro cargo/rustc is used and Android builds fail with
`error[E0463]: can't find crate for std`. All scripts therefore prepend the
cargo directory to `PATH`:

```bash
export PATH="$HOME/.cargo/bin:$PATH"
which cargo  # ~/.cargo/bin/cargo
```

## 2. Install prerequisites (once)

```bash
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
rustup component add llvm-tools-preview        # optional: Rust coverage
cargo install cargo-ndk --version 4.1.2 --locked  # if not already installed
```

## 3. Repository layout reminder

- `native/` — Rust wrapper (`tinyasr-jni`, lib name `tinyasr`) + vendored
  upstream at `native/third_party/tinyasr/` (commit `c2e03f2…`).
- `library/` — Android library AAR (`com.tinyasr.android`).
- `library/src/main/jniLibs/<abi>/libtinyasr.so` — **committed** prebuilt native
  libraries packaged into the AAR (JitPack needs no Rust/NDK).
- `sample/` — Compose sample app.
- `consumer-test/` — independent Gradle consumer project.
- `catalog/tinyasr-catalog.json` — generated model registry.
- `tools/` — build, verification, asset, coverage scripts.

## 4. Upstream engine vs. JNI shared library

Upstream `Cargo.toml` declares `crate-type = ["rlib", "staticlib"]`; `rlib` is
what our wrapper links, `staticlib` is for C consumers. It has **no** `cdylib`
and its C API (`c-api` feature) is JSON-only and copies model bytes. This
project therefore uses its own wrapper crate (`native/Cargo.toml`) with
`crate-type = ["cdylib", "rlib"]`, producing `libtinyasr.so`, and links the
`rlib` of the vendored engine by path (`tinyasr_engine = { package = "tinyasr",
path = "third_party/tinyasr" }`). The wrapper exposes 29 JNI functions under
`com.tinyasr.android.internal.JniNativeBridge`.

## 5. Build the native library

### 5.1 Host build (for JVM unit/integration tests)

```bash
tools/build-host-native.sh
# -> native/target/release/libtinyasr.so (~1.9 MB)
```

### 5.2 One Android ABI

```bash
tools/build-native.sh x86_64        # or arm64-v8a / armeabi-v7a
```

What the script does:

1. Prepends `~/.cargo/bin` to `PATH`.
2. Selects NDK `28.2.13676358` (falls back to the newest installed NDK).
3. Runs from `native/`:
   ```bash
   RUSTFLAGS=" -C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-Wl,-z,common-page-size=16384 [-C target-feature=+neon for armeabi-v7a]" \
     cargo ndk -t <abi> -P 26 -o ../library/src/main/jniLibs build --release --locked
   ```
   `-P 26` = minSdk 26; `+neon` is required for `armeabi-v7a` because upstream's
   ARM kernels use NEON and the Rust `armv7-linux-androideabi` target does not
   enable NEON by default; the 16 KB page-size flags satisfy Android 15+
   requirements for 64-bit ABIs.
4. Copies `libtinyasr.so` into `library/src/main/jniLibs/<abi>/`.

### 5.3 All ABIs + verification

```bash
tools/build-all-abis.sh
```

This builds `arm64-v8a` (1.2 MB), `armeabi-v7a` (844 KB), `x86_64` (1.7 MB)
and runs `tools/verify-native.sh`, which checks for each `.so`:

- ELF machine (`AArch64`, `ARM`, `Advanced Micro Devices X86-64`) and class.
- `DT_NEEDED` contains only `libc.so`, `libm.so`, `libdl.so`.
- 29 exported `Java_com_tinyasr_android_internal_JniNativeBridge_*` symbols
  match the list in `native/src/jni_api.rs`; no undefined `Java_*` symbols in
  the wrapper.
- 64-bit LOAD segments are 16 KB aligned (`0x4000`).
- Prints sizes; exits non-zero on any failure.

Manual inspection commands:

```bash
readelf -h library/src/main/jniLibs/arm64-v8a/libtinyasr.so
readelf -d library/src/main/jniLibs/arm64-v8a/libtinyasr.so | grep NEEDED
llvm-nm -D --defined-only library/src/main/jniLibs/x86_64/libtinyasr.so | grep Java_com_tinyasr
llvm-readelf -l library/src/main/jniLibs/x86_64/libtinyasr.so | grep LOAD
```

## 5.4 One-command build + distribution (`./build.sh`)

```bash
./build.sh                          # full: catalog check, native builds+verify, tests, release AAR, dist variants
./build.sh --skip-tests             # skip JVM/Rust tests
./build.sh --skip-native            # reuse existing .so files
./build.sh --skip-bundled           # model-free + per-ABI AARs only
./build.sh --version 1.0.1          # version / dist/<version>
```

Outputs in `dist/<version>/`: universal model-free AAR, one AAR per ABI (`-arm64-v8a`,
`-armeabi-v7a`, `-x86_64`), universal bundled AARs (`-fa`, `-en`, `-auto-en-fa` with official
`.gz` assets under `assets/models/`), `SHA256SUMS`; regenerates `docs/ARTIFACT_SIZES.md`
(upstream staticlib sizes via `tools/measure-upstream.sh`, wrapper `.so` sizes unstripped/AAR,
all AAR sizes). Bundled offline behavior was verified on the emulator with a fresh model directory:
the `-fa` AAR installed its bundled assets offline and transcribed Persian (see
`docs/VERIFICATION.md`).

## 6. Test assets (needed for real inference tests)

```bash
python3 tools/fetch_test_assets.py smoke
# -> ~/.cache/tinyasr-android/models/{fa,en-ru-uk}.tzf, silero_vad.onnx,
#    tinylid.bin, tinypar.tpar ; samples/{en,fa}/*.wav + txt + json
# Optional extra languages (representative multilingual suite):
python3 tools/fetch_test_assets.py models zh ja fr-de ar hi-mr-ur
python3 tools/fetch_test_assets.py samples zh ja de ar hi
```

Downloaded from the pinned Hugging Face revision with SHA-256 verification;
FLEURS clips via HTTP Range partial extraction. Override the cache with
`--dest DIR`, then set `TINYASR_TEST_ASSETS=DIR` for host tests, or pass
`--out build/device-assets` for device fixtures (see §8).

## 7. Build and test the Kotlin library

```bash
./gradlew :library:testDebugUnitTest        # 58 JVM tests incl. real host JNI + models
./gradlew :library:assembleRelease          # library/build/outputs/aar/library-release.aar
tools/verify-aar.sh                         # 3 ABIs + classes + catalog resource
```

`testDebugUnitTest` depends on the Gradle `buildHostNative` task (runs
`cargo build --release --locked` on `native/`); its tests receive
`java.library.path=native/target/release` and
`tinyasr.test.assets=~/.cache/tinyasr-android`.

### Publish locally and inspect

```bash
./gradlew :library:publishToMavenLocal -PVERSION_NAME=1.0.0
# ~/.m2/repository/com/github/abbasnaqdi/tinyasr-android/1.0.0/
#   tinyasr-android-1.0.0.aar, .pom, .module, -sources.jar
```

`tools/verify-aar.sh` checks: `jni/<abi>/libtinyasr.so` for all 3 ABIs,
`classes.jar` containing `TinyAsr` and `JniNativeBridge`, and the catalog
resource `com/tinyasr/android/tinyasr-catalog.json`.

## 8. Instrumented tests (emulator/device)

Prerequisites: emulator connected (`adb devices` shows a device; `adb root`
optional) and KVM for emulator speed.

```bash
tools/run-instrumented-tests.sh
# defaults to TASKS=":library:connectedDebugAndroidTest"
# Run sample + library:
TASKS=":library:connectedDebugAndroidTest :sample:connectedDebugAndroidTest" tools/run-instrumented-tests.sh
```

The script:
1. runs `tools/prepare_device_assets.py --out build/device-assets` (models +
   `.meta` receipts, `tinypar.tpar.gz`, FLEURS wavs, ffmpeg-generated
   m4a/mp3/ogg/flac fixtures);
2. `adb push build/device-assets/. /data/local/tmp/tinyasr/` and
   `chmod -R a+rX` (tests read from this shared folder; `adb root` is enabled
   on the emulator so files are readable);
3. disables animations and revokes `RECORD_AUDIO` for the library test package
   so its permission-denied test starts from a clean state;
4. runs the Gradle connected task(s).

### Release APK (installable sample)

```bash
./gradlew :sample:assembleRelease
# sample/build/outputs/apk/release/sample-release.apk (13 MB, debug-key signed so it installs directly)
adb install -r sample/build/outputs/apk/release/sample-release.apk
```

The GitHub Release workflow was removed (account billing lock; no Actions/payment used). Stage
release files for direct download with:
```bash
tools/stage_release_assets.sh 1.0.0      # copies APK/AARs into releases/, extracts JAR, writes SHA256SUMS
GH_TOKEN=... tools/publish_github_release.sh 1.0.0 v1.0.0   # optional GitHub Release attachment
```
Without a token, create the GitHub Release manually in the web UI and drag & drop the files from
`releases/` (free, no Actions).

## 9. Build and run the sample app

```bash
./gradlew :sample:installDebug
adb shell am start -n com.tinyasr.sample/.MainActivity
# Browse the catalog/settings sheets in the UI; pick a language to download and
# transcribe. To open a local file via intent (after pushing models to app files):
adb shell "mkdir -p /data/user/0/com.tinyasr.sample/files/models && cp /data/local/tmp/tinyasr/models/* /data/user/0/com.tinyasr.sample/files/models/"
adb push ~/.cache/tinyasr-android/samples/fa/fa_0.wav /data/user/0/com.tinyasr.sample/cache/fa_0.wav
adb shell "am start -a android.intent.action.VIEW -t audio/wav -d 'content://com.tinyasr.sample.fileprovider/cache/fa_0.wav' -n com.tinyasr.sample/.MainActivity"
```

## 10. External consumer project

`consumer-test/` is an independent Gradle project resolving
`com.github.abbasnaqdi:tinyasr-android:1.0.0` from `mavenLocal()` (switch to
`https://jitpack.io` in `consumer-test/settings.gradle.kts` to consume the
JitPack build). It has its own wrapper (`consumer-test/gradlew`).

```bash
./gradlew :library:publishToMavenLocal -PVERSION_NAME=1.0.0
cd consumer-test
./gradlew :app:assembleDebug
./gradlew :app:connectedDebugAndroidTest   # requires device assets pushed (§8)
```

Verified result: both consumer instrumented tests pass on the emulator
(`catalogAndErrorsViaPublicApi`, `publicApiTranscribesPersianWithPackagedNativeLibrary`)
— the consumer needs neither Rust nor the NDK. Note: with AGP 9.5's built-in
Kotlin (2.2.0 by default), the consumer adds
`org.jetbrains.kotlin.android` 2.5.0 on its build classpath to read Kotlin 2.5
metadata produced by the library.

## 11. Catalog maintenance

```bash
python3 tools/build_catalog.py --upstream /path/to/tinyasr --check catalog/tinyasr-catalog.json
python3 tools/build_catalog.py --check-upstream catalog/tinyasr-catalog.json
```

The first compares the committed catalog against regeneration from a local
upstream checkout; the second compares gzip size/SHA-256 against the pinned
Hugging Face revision (`0b8ad96c…`). CI runs the upstream check.

## 12. Coverage reports

```bash
./gradlew :library:testDebugUnitTest :sample:testDebugUnitTest
TASKS=":library:connectedDebugAndroidTest :sample:connectedDebugAndroidTest" tools/run-instrumented-tests.sh
./gradlew :library:jacocoMergedReport :sample:jacocoMergedReport
# library/build/reports/jacoco/merged/{report.xml,report.csv,html/}
# sample/build/reports/jacoco/merged/...
python3 tools/coverage_summary.py            # console + build/reports/coverage/summary.md/json
```

Rust wrapper coverage (toolchain llvm-tools):

```bash
tools/rust-coverage.sh
```

Builds instrumented test binaries + instrumented cdylib, runs `cargo test`
(including real-model integration tests), runs the JVM JNI tests against the
instrumented library, merges `.profraw` profiles, and prints `llvm-cov report`
for `native/src` (excluding vendored upstream). See `docs/TESTING.md` for the
measured numbers.

## 13. Troubleshooting

| Symptom | Cause | Fix |
| --- | --- | --- |
| `error[E0463]: can't find crate for std` | `/usr/bin/cargo` used instead of rustup | `export PATH="$HOME/.cargo/bin:$PATH"` or use scripts |
| `invalid instruction` / NEON errors for armv7 | target lacks NEON feature | build script adds `-C target-feature=+neon`; use the script |
| `failed to find tool aarch64-linux-android26-clang` | `ANDROID_NDK_HOME` not set | `export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/28.2.13676358"` (scripts do this) |
| `can't find crate` after switching NDK | old artifacts | `cargo clean` in `native/` |
| Device tests fail: `Missing device assets` | fixtures not pushed | `tools/run-instrumented-tests.sh` |
| Instrumented test process killed after `pm revoke` | revoking permission kills the app | revoke before install (script does); use a Context wrapper to test denial |
| Consumer: `Module was compiled with an incompatible version of Kotlin` | library built with Kotlin 2.5 | add `org.jetbrains.kotlin.android` 2.5.0 (or newer) to consumer build classpath |
| Gradle cannot find Android SDK | `local.properties` missing | create `local.properties` with `sdk.dir=...` or set `ANDROID_HOME` |
| Emulator `AudioRecord.read` blocked | no audio source/permission | grant `RECORD_AUDIO`; `MicCapture.close()` unblocks read |
| `ld: error: ... relocation R_AARCH64_ADR_PREL_PG_HI21` | mixed NDK/toolchain artifacts | clean `native/target/<target>` and rebuild |
