# Publishing and Distribution

## 1. Artifact

- Coordinates: `com.github.abbasnaqdi:tinyasr-android:<version>` (group
  `com.github.abbasnaqdi`, artifact `tinyasr-android`, packaging `aar`).
- Version: `1.0.0` (override with `-PVERSION_NAME=...`); tag `1.0.0`.
- Runtime dependencies in the POM: `kotlinx-coroutines-core:1.11.0`,
  `kotlin-stdlib:2.5.0` (public API exposes `Flow`, `suspend`, `Closeable`).
- Release AAR (2.2 MB): `jni/arm64-v8a/libtinyasr.so` (1.2 MB),
  `jni/armeabi-v7a/libtinyasr.so` (844 KB), `jni/x86_64/libtinyasr.so` (1.7 MB),
  `classes.jar` (public + internal + `com/tinyasr/android/tinyasr-catalog.json`),
  `AndroidManifest.xml`, ProGuard consumer rules (empty).
- Native libraries are prebuilt and committed under
  `library/src/main/jniLibs/` so consumers and JitPack need neither Rust nor the
  Android NDK.

## 2. Local Maven (verified)

```bash
./gradlew :library:publishToMavenLocal -PVERSION_NAME=1.0.0
ls ~/.m2/repository/com/github/abbasnaqdi/tinyasr-android/1.0.0/
# tinyasr-android-1.0.0.aar, .pom, .module, -sources.jar
tools/verify-aar.sh
```

Verified on 2026-12-30: publication succeeded, AAR contains all three ABIs and
the catalog resource, and the independent `consumer-test` project resolves it
from `mavenLocal()` and passes its instrumented tests on the Android 14 x86_64
emulator (real native load + Persian transcription).

### Consumer Kotlin metadata note

The library is compiled with Kotlin 2.5.0 (AGP 9 built-in Kotlin reads the
version from the plugin classpath). With AGP 9.5.3's default built-in Kotlin
(2.2.0), a consumer must add `org.jetbrains.kotlin.android` 2.5.0 (or newer) on
its build classpath (as `consumer-test/build.gradle.kts` does). Older AGP 8.x
projects can consume the AAR with Kotlin 2.4+/2.5 toolchains as well; older
Kotlin compilers reject the 2.5 metadata.

## 3. JitPack

JitPack builds from the public GitHub repository `abbasnaqdi/tinyasr-android`
at a tag. Requirements and configuration:

- `jitpack.yml` at repository root:
  ```yaml
  jdk: [openjdk21]
  before_install:
    - echo "sdk.dir=$ANDROID_HOME" > local.properties || true
  install:
    - ./gradlew :library:publishToMavenLocal -x test -PVERSION_NAME=1.0.0 --console=plain
  ```
  Only `:library` is built/published; tests, sample, consumer and Rust builds
  are skipped. Native `.so` files are already committed. `openjdk21` is
  requested for Gradle 9.9.3/AGP 9.5.3; JitPack's Android SDK is used for
  `compileSdk 37.1` (if the image lacks that platform, `sdkmanager` can install
  it in `before_install`; see Troubleshooting below).
- Release process: commit, push `main`, create tag `1.0.0`, then request
  `https://jitpack.io/com/github/abbasnaqdi/tinyasr-android/1.0.0/tinyasr-android-1.0.0.pom`
  (or use the JitPack Look Up UI) which triggers the build. Build logs are at
  `https://jitpack.io/com/github/abbasnaqdi/tinyasr-android/1.0.0/build.log`.
- Consumers:
  ```kotlin
  repositories { maven { url = uri("https://jitpack.io") } }
  dependencies { implementation("com.github.abbasnaqdi:tinyasr-android:1.0.0") }
  ```
- **Verification status**: see the final section of this file (updated after
  the remote build attempt). Never assume JitPack resolution until the POM/AAR
  URL returns HTTP 200 and a clean consumer build resolves it.

## 4. GitHub Actions CI (`.github/workflows/ci.yml`)

Jobs configured:

1. **catalog** — `tools/build_catalog.py --check-upstream` against the pinned HF
   revision plus structural invariant assertions.
2. **rust** — `cargo test --locked`, host native build, `tools/verify-native.sh`
   on the committed Android `.so` files.
3. **android** — JDK 21 + Android SDK 37.1: smoke assets, JVM unit tests (real
   host JNI + models), release AAR + sample APK, `tools/verify-aar.sh`, local
   Maven publish + `consumer-test` assemble; uploads artifacts.
4. **instrumented** — API 34 x86_64 emulator with KVM: pushes fixtures via
   `tools/run-instrumented-tests.sh`, runs library + sample connected tests,
   generates merged JaCoCo reports, runs `tools/coverage_summary.py --gate`
   (regression floor; prints non-blocking notes for metrics below the 100%
   target), runs consumer connected tests; uploads coverage reports.
5. **rust-coverage** — `tools/rust-coverage.sh` (llvm-cov over `native/src`
   with unit + real-model + host JNI tests).

These workflow files were written and YAML-checked locally but have not been
executed by GitHub Actions in this environment (no remote runner). Their first
remote run should be treated as verification, not assumed.

## 5. Reproducibility checklist

- Upstream vendored at `c2e03f2…` (`native/third_party/tinyasr/UPSTREAM_REVISION`).
- `native/Cargo.lock` committed; all scripts build with `--locked`.
- Gradle wrapper 9.9.3 + `gradle/libs.versions.toml` pins AGP 9.5.3, Kotlin
  2.5.0, Compose BOM 2026.12.00, coroutines 1.11.0, Kover 0.9.11, test libs.
- Catalog pins the HF revision and every asset SHA-256.
- NDK r28c, API 26, 16 KB page alignment, `+neon` for armv7 documented in
  `tools/build-native.sh`; committed `.so` verified by `tools/verify-native.sh`.
- Model downloads verified twice (gzip + raw SHA-256).

## 6. Release checklist

- [x] All JVM, Rust, instrumentation, sample and consumer tests pass locally.
- [x] Native ELF verification for all 3 ABIs.
- [x] AAR verification (ABIs + catalog resource + classes).
- [x] Local Maven publication + clean external consumer build/tests.
- [x] Screenshots visually inspected (light/dark, fa RTL, en LTR, recording,
      language sheet, settings).
- [x] Catalog matches pinned HF revision.
- [x] LICENSE / NOTICE / attribution / dependency licenses.
- [x] README, BUILDING, HOW_IT_WORKS, API, LANGUAGES, MODELS, TESTING.
- [ ] 100% first-party coverage target (measured gaps documented in TESTING.md).
- [ ] ARM hardware runtime verification (no ARM device available).
- [ ] GitHub Actions remote run (workflow configured; not executed here).
- [ ] JitPack remote build + consumer resolution (attempted after push; status
      recorded below).

## 7. JitPack verification log

(Filled in after the repository push and JitPack build attempt.)
