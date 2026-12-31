# Build and Distribution Design

Status: Phase 3; commands are verified and recorded in `docs/BUILDING.md`.

## 1. Toolchain (verified on this host)

| Tool | Version/path |
| --- | --- |
| Rust (rustup) | active toolchain `stable-x86_64-unknown-linux-gnu` = rustc/cargo **1.101.0** (distro `/usr/bin` is 1.97.1 without Android std); `~/.cargo/bin` **must precede `/usr/bin` on PATH** |
| Targets | `aarch64-linux-android`, `armv7-linux-androideabi`, `x86_64-linux-android`, host `x86_64-unknown-linux-gnu` |
| cargo-ndk | 4.1.2 at `~/.cargo/bin/cargo-ndk` |
| Android SDK | `$HOME/Archive/Other/AndroidSDK` (`ANDROID_HOME`, `ANDROID_SDK_ROOT`) |
| Android NDK | 28.2.13676358 (r28c) at `$ANDROID_HOME/ndk/28.2.13676358` |
| Platforms/build-tools | android-26..37.1; build-tools 34–37 |
| JDK | OpenJDK 21.0.13.1 (`JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64`) |
| Gradle | 9.9.4 wrapper (current stable) |
| AGP / Kotlin / JaCoCo / Kover | 9.5.3 / 2.5.0 built-in Kotlin / JaCoCo 0.8.16 / Kover 0.9.11 | (AGP 9 DSL: `compileSdk { version = release(37) { minorApiLevel = 1 } }`) |
| AndroidX / Compose (sample) | core-ktx 1.20.0, activity-compose 1.13.1, lifecycle 2.11.1, coroutines 1.11.0, Compose BOM 2026.12.00 |
| Emulator | API 34 x86_64 `emulator-5554` (Android 14) |

### 1.1 Cargo/PATH invariant

`/usr/bin/cargo` is a distro cargo with host-only std. All scripts and Gradle tasks use
`CARGO="${CARGO:-$HOME/.cargo/bin/cargo}"` and prepend `$(dirname "$CARGO")` to `PATH` for
`cargo-ndk`/`rustc` resolution. This fixes `error[E0463]: can't find crate for std` (root cause in
RESEARCH.md §9).

## 2. Repository layout

```
tinyasr-android/
├── settings.gradle.kts, build.gradle.kts, gradle.properties, gradle/libs.versions.toml
├── gradlew, gradlew.bat, gradle/wrapper/
├── library/                       Android library AAR (com.tinyasr.android)
│   ├── build.gradle.kts
│   └── src/main/kotlin, src/main/resources (catalog copy), src/main/jniLibs/<abi>/
│       src/test (JVM unit tests), src/androidTest (instrumentation)
├── sample/                        Sample Compose app (depends on :library project)
├── consumer-test/                 Independent Gradle project consuming local/JitPack AAR
├── native/                        Rust workspace (wrapper crate + vendored upstream)
│   ├── Cargo.toml, Cargo.lock, src/
│   └── third_party/tinyasr/       vendored upstream @ c2e03f2
├── catalog/tinyasr-catalog.json   generated registry (single source of truth)
├── tools/                         build scripts, catalog builder/checker, sample fetcher, coverage
├── docs/                          design + final technical docs
├── .github/workflows/             CI: validation, coverage, release
├── LICENSE, NOTICE, README.md
```

## 3. Native build

### 3.1 Host (JVM tests)

`tools/build-host-native.sh`:
```bash
PATH="$HOME/.cargo/bin:$PATH" cargo build --release --locked --manifest-path native/Cargo.toml
# -> native/target/release/libtinyasr.so
```
Gradle `:library:test` depends on this script (incremental up-to-date check on sources) and sets
`java.library.path` + `tinyasr.native.path` system property. On CI with rust installed, same.

### 3.2 Android ABIs

`tools/build-native.sh <abi>`:
```bash
PATH="$HOME/.cargo/bin:$PATH" cargo ndk -t "$abi" -P 26 -o library/src/main/jniLibs \
  --manifest-path native/Cargo.toml build --release --locked
```
Cargo-ndk maps: `arm64-v8a` → `aarch64-linux-android`, `armeabi-v7a` →
`armv7-linux-androideabi`, `x86_64` → `x86_64-linux-android`.
`tools/build-all-abis.sh` loops the 3 ABIs and then runs `tools/verify-native.sh`.

armv7 NEON: verified at build; if the Rust target does not enable NEON by default for upstream's
cfg-gated NEON kernels, pass `RUSTFLAGS="-C target-feature=+neon"` for that target only (only
armv7; documented in BUILDING.md after verification).

### 3.3 Verification (`tools/verify-native.sh`)

For each `.so` in jniLibs (and host):
- `readelf -h`: `Machine` matches ABI (`AArch64`, `ARM`, `Advanced Micro Devices X86-64`), class.
- `readelf -d`: no unexpected `NEEDED` (Android: `libc.so`, `libm.so`, `libdl.so` only).
- `llvm-readelf -A`/`--notes`: Android ABI tag/API level present; minimum API ≤ 26.
- exported JNI symbols: `nm -D --defined-only | grep Java_com_tinyasr_android_` includes all
  NativeBridge natives; no undefined Java symbols.
- size report.
Also verifies ELF alignment (16 KB page size? Android 15+ requires 16 KB page alignment for
native libs — NDK r28 default is 16 KB aligned with `-Wl,-z,max-page-size=16384`; cargo-ndk/NDK
r28 sets this by default? We will verify `readelf -l` LOAD align == 0x4000 for arm64/x86_64 and
pass flags if needed via `RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384"` in build script.)

### 3.4 Packaging

`library/src/main/jniLibs/<abi>/libtinyasr.so` are committed (built from pinned source). Gradle's
`mergeReleaseJniLibFolders` packages them into the AAR (`jni/<abi>/libtinyasr.so`). No
`externalNativeBuild`, no CMake/NDK requirement at Gradle build time. AAR verification command:
`unzip -l library/build/outputs/aar/library-release.aar` + `readelf` on extracted libs.

## 4. Gradle build

### 4.1 Modules

- `:library` (`com.android.library`, namespace `com.tinyasr.android`):
  - `compileSdk = release(37) minor 1`, `minSdk = 26`, `targetSdk = 37`, Java/Kotlin 17
    (source/target 17 for widest consumer compatibility; JDK 21 runs Gradle).
  - `buildFeatures { buildConfig = false }`.
  - dependencies: `kotlinx-coroutines-core` (API? implementation; public API exposes Flow/suspend
    so it's `api`), `androidx.annotation` (optional; avoid if possible), test: JUnit4,
    `kotlinx-coroutines-test`, Kover/JaCoCo, instrumented: `androidx.test.ext:junit`,
    `androidx.test:runner`, Compose test not needed in library.
  - catalog resource: Gradle task `syncCatalogResource` copies `catalog/tinyasr-catalog.json`
    into `library/build/generated/tinyasrResources/...` wired into `sourceSets.main.resources`
    (so the JSON is packaged into the AAR and classpath, never duplicated manually).
  - `maven-publish` publication `tinyasr-android` with sources jar; group
    `com.github.abbasnaqdi` (JitPack convention) or configurable `GROUP` property; version from
    `VERSION_NAME` (default `1.0.0`).
- `:sample` (`com.android.application`, namespace `com.tinyasr.sample`):
  - depends on `project(":library")`; Compose enabled; applicationId `com.tinyasr.sample`;
    minSdk 26 target 37; debug/release; packaging jniLibs default.
- Root `build.gradle.kts`: plugin versions via `libs.versions.toml` (AGP 9.5.3, Kotlin compose
  plugin 2.5.0, Kover 0.9.x if compatible). Gradle configuration cache on; JVM args `-Xmx4g`.
- `consumer-test/` is independent (own settings/build/wrapper) with `mavenLocal()` and
  `com.github.abbasnaqdi:tinyasr-android:1.0.0`; in a second variant after release, switches
  repository to `https://jitpack.io` for verification.

### 4.2 Gradle tasks for native/tests

- `:library:buildHostNative` (Exec): runs `tools/build-host-native.sh`, inputs `native/src`,
  `native/Cargo.toml`, `native/Cargo.lock`, vendored upstream; outputs host `.so`. Wired as
  dependency of `testDebugUnitTest`; tests receive `java.library.path=.../native/target/release`
  and `tinyasr.native.path=<abs path>`.
- JVM tests use JUnit4 (`org.junit.Test`) — fastest/simplest on Android Gradle plugin; Kotlin
  coroutines tests via `runTest`.
- Instrumented tests: `connectedDebugAndroidTest` against `emulator-5554`; models pushed to
  `/data/local/tmp`? Instrumentation tests read from `InstrumentationRegistry` assets? Models
  30 MB are too big for test APK assets; tests copy from `/sdcard/tinyasr-test/` or
  `/data/local/tmp/` pushed via `adb push` by `tools/run-instrumented-tests.sh` (downloads if
  needed). Tests also can exercise download against the real HF or local host server (10.0.2.2).
  For reproducible offline instrumentation, push prepared model files to app external files dir
  before test; tests skip-with-message only if fixtures absent (CI provides them).

## 5. Publishing

### 5.1 Local Maven

`./gradlew :library:publishToMavenLocal -PVERSION_NAME=1.0.0` →
`~/.m2/repository/com/github/abbasnaqdi/tinyasr-android/1.0.0/` with `.aar`, `.pom`, `-sources.jar`.
Verify POM dependencies (coroutines only), AAR contents (3 `.so`, classes, catalog resource).

### 5.2 JitPack

- Create public GitHub repo `tinyasr-android` (authorized; credentials verified via SSH/token).
- Push `main`; tag release `v1.0.0` after validation. JitPack coordinates:
  `com.github.abbasnaqdi:tinyasr-android:1.0.0` (tag name `v1.0.0` or `1.0.0`; JitPack accepts
  either; use tag `1.0.0` to match version exactly).
- JitPack requirements: public repo, Gradle build works without `local.properties`/SDK env? JitPack
  provides Android SDK; our build has no custom downloads in Gradle configuration except
  dependencies (cached? JitPack fetches from Maven Central/Google — network available there).
  Prebuilt `.so` committed → no Rust/NDK needed. Root build must not require `ANDROID_HOME`
  configured in `local.properties`; standard env var expected on JitPack.
- `settings.gradle.kts` includes `:library` and `:sample`; JitPack builds the requested module
  with `./gradlew :library:assembleRelease`/`publishToMavenLocal` (maven-publish plugin present).
  The sample module being present is fine; JitPack ignores non-published modules. To reduce build
  risk, `sample` dependencies resolve normally.
- If JitPack build fails due to environment, record exact log and fall back to documenting
  local Maven verification; never claim verified JitPack resolution without a successful fetch.

## 6. CI (`.github/workflows/ci.yml`)

Jobs (Ubuntu, JDK 21, Android SDK preinstalled runner + NDK r28c, Rust stable + targets):

1. **catalog**: `python3 tools/build_catalog.py --check` (needs upstream models? In CI, no
   upstream models checkout! Solution: `--check-upstream` compares committed catalog with HF; a
   full regeneration check runs only where models exist. CI runs `--check-upstream` + a
   consistency test that the Kotlin parser accepts catalog and all invariants (38/100/73)).
2. **rust**: `cargo test --locked` in `native/` (host), `cargo build --release --locked`; native
   ELF verification of committed `.so`; optional rebuild for ABI reproducibility comparison
   (size/stripped) — rebuild requires NDK in CI (runner has NDK? Install via sdkmanager).
3. **android**: `./gradlew :library:testDebugUnitTest :library:lint :library:assembleRelease`
   (host native built via Gradle task) + coverage report + AAR inspection test.
4. **instrumented** (optional emulator job using reactivecircus/android-emulator-runner):
   push sample model fixtures (fetched by `tools/fetch_test_assets.py` from HF/FLEURS) and run
   `:library:connectedDebugAndroidTest :sample:connectedDebugAndroidTest`.
5. **coverage-gate**: parse Kover XML/HTML + cargo coverage; fail if below 100% thresholds
   configured per module (see COVERAGE_STRATEGY); publish reports as artifacts.
6. **sample-apk**: assemble debug APK artifact.

Release workflow: on tag, verify catalog, tests, build AAR, create GitHub release with AAR and
checksums.

## 7. Reproducibility checklist

- [x] Upstream vendored at pinned SHA (`UPSTREAM_REVISION`).
- [x] `Cargo.lock` committed; `--locked` in scripts and Gradle task.
- [x] Toolchain versions documented; NDK version pinned by path detection (fail if missing).
- [x] Catalog pinned to HF revision + SHA-256 of every asset.
- [x] `.so` committed and verified by `tools/verify-native.sh`.
- [x] Gradle wrapper + version catalog pinned.
