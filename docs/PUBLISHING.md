# Publishing and Distribution

## 1. Artifact

- Coordinates: `com.github.abbasnaqdi:tinyasr-android:<version>` (group
  `com.github.abbasnaqdi`, artifact `tinyasr-android`, packaging `aar`).
- Version: `1.1.0` (override with `-PVERSION_NAME=...`); tags `1.1.0` and `v1.1.0` (older `1.0.0` tags remain).
- Runtime dependencies in the POM: `kotlinx-coroutines-core:1.11.0`,
  `kotlin-stdlib:2.5.0` (public API exposes `Flow`, `suspend`, `Closeable`).
- Release AAR (2.53 MB; see `docs/ARTIFACT_SIZES.md` for all variants and native sizes):
  `jni/arm64-v8a/libtinyasr.so` (1.38 MB stripped), `jni/armeabi-v7a/libtinyasr.so` (0.95 MB),
  `jni/x86_64/libtinyasr.so` (1.85 MB), `classes.jar` (public + internal +
  `com/tinyasr/android/tinyasr-catalog.json`), `AndroidManifest.xml`, ProGuard consumer rules
  (empty).
- Native libraries are prebuilt and committed under `library/src/main/jniLibs/` so consumers
  need neither Rust nor the Android NDK. AGP strips debug symbols when packaging the AAR, so the
  `.so` files inside the AAR are smaller, byte-different stripped copies with identical ELF
  layout, 16 KB LOAD alignment, NEEDED libs and exported JNI symbols.
- Dependency/toolchain versions are the latest stable releases verified on **2026-12-31**:
  Gradle 9.9.4, AGP 9.5.3, Kotlin 2.5.0, coroutines 1.11.0, Compose BOM 2026.12.00, core-ktx
  1.20.0, activity-compose 1.13.1, lifecycle 2.11.1, Kover 0.9.11, JaCoCo 0.8.16, Rust 1.101.0,
  `jni` 0.22.5, NDK 28.2.13676358 (r28c); upstream TinyASR `c2e03f2` (latest upstream commit).

## 2. Local Maven (verified)

```bash
./gradlew :library:publishToMavenLocal -PVERSION_NAME=1.1.0
ls ~/.m2/repository/com/github/abbasnaqdi/tinyasr-android/1.1.0/
# tinyasr-android-1.1.0.aar, .pom, .module, -sources.jar
tools/verify-aar.sh
```

Verified on 2026-12-30/31: publication succeeded, AAR contains all three ABIs and the catalog
resource, and the independent `consumer-test` project resolves it from `mavenLocal()` and passes
its instrumented tests on the Android 14 x86_64 emulator (real native load + Persian
transcription).

### Consumer Kotlin metadata note

The library is compiled with Kotlin 2.5.0 (AGP 9 built-in Kotlin reads the version from the plugin
classpath). With AGP 9.5.3's default built-in Kotlin, a consumer must add
`org.jetbrains.kotlin.android` 2.5.0 (or newer) on its build classpath (as
`consumer-test/build.gradle.kts` does). Older Kotlin compilers reject the 2.5 metadata.

## 3. JitPack (still blocked — not verified)

- `jitpack.yml` builds `:library:publishToMavenLocal` with JDK 21 and Android SDK 37.1.
- The GitHub repository `abbasnaqdi/tiny-asr-android-lib` is now **public** (`github.com/...`
  returns HTTP 200 and anonymous HTTPS `git ls-remote` works), but
  `https://jitpack.io/com/github/abbasnaqdi/tiny-asr-android-lib/1.1.0/build.log` and the JitPack
  API still return **HTTP 401 "Repo not found or no token provided"** (even cache-busted).
  No JitPack build ran; no JitPack claim is made. This may require a JitPack sign-in/lookup or
  depend on JitPack's handling of SHA-256 Git repositories.
- Until JitPack works, use the direct repo artifacts (`releases/`) or local Maven publication.

## 4. Distribute without GitHub Actions (no cost, no billing)

GitHub Actions were **removed** from the repository (`.github/workflows/` deleted) because the
account is billing-locked and no financial information is available; automatic triggers produced
failure-email spam (`The job was not started because your account is locked due to a billing
issue.`). Nothing in the build or release path needs Actions.

### 4.1 Direct downloads committed in the repo (available now)

`releases/` holds only the four release files: the universal AAR, the classes/catalog JAR, the
installable sample APK and `SHA256SUMS`. Raw base URL:
`https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/`

- `tinyasr-sample-1.1.0.apk` (13.9 MB; debug-signed, directly installable, model-free)
- `tinyasr-android-1.1.0.aar` (2.53 MB universal)
- `tinyasr-android-1.1.0.jar` (classes + catalog resource, 446 KB)
- `SHA256SUMS`; see `releases/README.md` for details.

`tools/stage_release_assets.sh` does not compile anything — it copies these four files from
already-built outputs (`dist/1.1.0/` + the sample APK), extracts the JAR and writes checksums.
`tools/publish_github_release.sh` also only uploads staged files. Building is separate:
`./build.sh` builds native/tests/AAR + `dist/` variants (per-ABI and bundled model AARs remain
local), and `./gradlew :sample:assembleRelease` builds the sample APK.

Rebuild and re-stage locally (no CI):

```bash
./build.sh --version 1.1.0                 # native (unless --skip-native), tests, AARs, dist/
./gradlew :sample:assembleRelease          # sample APK
tools/stage_release_assets.sh 1.1.0        # copies into releases/ + extracts JAR + SHA256SUMS
git add releases && git commit -m "Update 1.1.0 release files" && git push
```

### 4.2 GitHub Release object (optional, free)

Creating a GitHub Release (with the same files attached as Release assets) needs authentication
once — GitHub Actions are not involved:

1. **Manual via web UI (no token, no payment):** open
   `https://github.com/abbasnaqdi/tiny-asr-android-lib/releases/new?tag=v1.1.0`, title
   `TinyASR Android 1.1.0`, drag & drop `releases/tinyasr-*` + `releases/SHA256SUMS`, publish.
2. **Script with a free fine-grained Personal Access Token** (GitHub → Settings → Developer
   settings → Fine-grained tokens; repo access: only this repo; permission: Contents = Read and
   write):
   ```bash
   GH_TOKEN=github_pat_xxx tools/publish_github_release.sh 1.1.0 v1.1.0
   # without a token it prints the manual instructions and exits 0
   ```
   The script creates (or reuses) the release for tag `v1.1.0` and uploads every staged file via
   the GitHub REST API; no Actions, no billing, no repository secrets.

## 5. Reproducibility checklist

- Upstream vendored at `c2e03f2…` (`native/third_party/tinyasr/UPSTREAM_REVISION`).
- `native/Cargo.lock` committed; all scripts build with `--locked`.
- Gradle wrapper 9.9.4 + `gradle/libs.versions.toml` pins AGP 9.5.3, Kotlin 2.5.0, Compose BOM
  2026.12.00, coroutines 1.11.0, core-ktx 1.20.0, activity-compose 1.13.1, lifecycle 2.11.1,
  Kover 0.9.11, JaCoCo 0.8.16, `jni` 0.22.5; Rust 1.101.0.
- Catalog pins the HF revision and every asset SHA-256.
- NDK r28c, API 26, 16 KB page alignment, `+neon` for armv7 documented in
  `tools/build-native.sh`; committed `.so` verified by `tools/verify-native.sh`.
- Model downloads verified twice (gzip + raw SHA-256).

## 6. Release checklist

- [x] All JVM, Rust, instrumentation, sample and consumer tests pass locally.
- [x] Native ELF verification for all 3 ABIs.
- [x] AAR verification (ABIs + catalog resource + classes).
- [x] Local Maven publication + clean external consumer build/tests.
- [x] Screenshots visually inspected (light/dark, fa RTL, en LTR, recording, language sheet,
      settings).
- [x] Catalog matches pinned HF revision.
- [x] LICENSE / NOTICE / attribution / dependency licenses.
- [x] README, BUILDING, HOW_IT_WORKS, API, LANGUAGES, MODELS, TESTING.
- [x] Direct release files staged in `releases/` (APK, universal AAR, JAR, SHA256SUMS) and verified.
- [x] GitHub Actions removed (no billing/no Actions dependency).
- [ ] 100% first-party coverage target (measured gaps documented in TESTING.md).
- [ ] ARM hardware runtime verification (no ARM device available).
- [ ] JitPack remote build + consumer resolution — **blocked** (HTTP 401 despite public repo).
- [ ] GitHub Release object / attached assets — **pending authentication** (manual web UI or
      fine-grained token script; direct downloads already available in `releases/`).

## 7. Publication verification log (updated 2026-12-31)

- **Local Maven — verified.** `./gradlew :library:publishToMavenLocal -PVERSION_NAME=1.0.0`
  wrote `~/.m2/repository/com/github/abbasnaqdi/tinyasr-android/1.0.0/{aar,pom,module,-sources.jar}`;
  `tools/verify-aar.sh` passed (3 ABIs, `TinyAsr`/`JniNativeBridge`, catalog resource);
  `consumer-test` resolved the AAR from `mavenLocal()` and its 2 instrumented tests passed on the
  API 34 x86_64 emulator.
- **GitHub repository — public, pushed.** `github.com/abbasnaqdi/tiny-asr-android-lib` returns
  HTTP 200 and anonymous HTTPS git works. History uses Git's **SHA-256 object format**. On
  2026-12-31 all commits were rewritten (same trees/messages/timestamps) so author and committer
  are `Abbas Naqdi <naqdi.ab@gmail.com>` (Gmail; previously `a.naghdi@mahsan.co`), and
  force-pushed with tags `1.0.0`/`v1.0.0`.
- **Release files — available directly.** `releases/` contains the 13.9 MB sample APK, universal
  AAR, classes/catalog JAR and `SHA256SUMS`; `sha256sum -c SHA256SUMS` passes
  and the raw APK URL returns HTTP 200 (`content-length: 13792547`).
- **GitHub Actions — removed.** Root cause of the failure emails was confirmed from the public
  Actions page (`CI` run 8 / `Release` run 4): *“The job was not started because your account is
  locked due to a billing issue.”* GitHub refused to start any job; it was not a workflow/code
  bug. Since the owner has no billing/financial info, all workflows were deleted so no automatic
  runs or failure emails can occur. Release without Actions is documented in §4.
- **GitHub Release object — pending.** Requires authentication once: either create it manually
  in the GitHub web UI (drag & drop files from `releases/`) or run
  `GH_TOKEN=... tools/publish_github_release.sh` with a free fine-grained token. Neither
  requires Actions or payment. Local `GITHUB_TOKEN`/`GH_TOKEN` return HTTP 401 Bad credentials, so
  this could not be completed from this environment.
- **JitPack — blocked.** See §3: public repo, but JitPack returns HTTP 401 "Repo not found or no
  token provided". No JitPack build or claim is made.

- **Release 1.1.0 — sample UI redesign.** Sample app 1.1.0 (versionCode 2) rebuilt with the
  Material 3 Expressive UI/localization changes; `releases/` now holds only the four direct files
  for 1.1.0 (`tinyasr-sample-1.1.0.apk` 13.9 MB, `tinyasr-android-1.1.0.aar` 2.53 MB,
  `tinyasr-android-1.1.0.jar` 446 KB, `SHA256SUMS`); `sha256sum -c` passes. Release APK installed
  and verified end-to-end on the API 34 x86_64 emulator (default English, theme toggle, Persian
  file transcription, Copy → “Copied!”, no crashes). Tags `1.1.0`/`v1.1.0` pushed; no GitHub
  Actions used.

## 8. Troubleshooting JitPack

| Symptom | Fix |
| --- | --- |
| `Could not find com.github.abbasnaqdi:tinyasr-android` | tag `1.1.0`/`v1.1.0` must exist and JitPack lookup must succeed; check `build.log` |
| JitPack 401 on a public repo | confirm repo visibility/public access, trigger via JitPack Look Up UI / sign-in; SHA-256 repos may not be supported |
| Android SDK platform missing on JitPack image | ensure the `sdkmanager` line in `jitpack.yml` runs and licenses are accepted |
| Wrong published version on future tags | pass `-PVERSION_NAME="${VERSION:-1.1.0}"` |
| Old build cached after re-tag | use JitPack "Rebuild" / bump the tag |

## 9. GitHub Actions failure emails — root cause (2026-12-31)

The public Actions run pages showed the exact annotation:

> `The job was not started because your account is locked due to a billing issue.`

This was an account-level GitHub billing lock, not a workflow or code failure. Actions are not
required for anything in this project: `.github/workflows/` was removed, local build + test
commands are in `docs/BUILDING.md`, release files live in `releases/`, and a GitHub Release can be
created manually or with the token script in §4.2.
