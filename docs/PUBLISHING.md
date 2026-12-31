# Publishing and Distribution

## 1. Artifact

- Coordinates: `com.github.abbasnaqdi:tinyasr-android:<version>` (group
  `com.github.abbasnaqdi`, artifact `tinyasr-android`, packaging `aar`).
- Version: `1.0.0` (override with `-PVERSION_NAME=...`); tag `1.0.0`.
- Runtime dependencies in the POM: `kotlinx-coroutines-core:1.11.0`,
  `kotlin-stdlib:2.5.0` (public API exposes `Flow`, `suspend`, `Closeable`).
- Release AAR (2.34 MB; see `docs/ARTIFACT_SIZES.md` for all variants and native sizes): `jni/arm64-v8a/libtinyasr.so` (1.2 MB),
  `jni/armeabi-v7a/libtinyasr.so` (844 KB), `jni/x86_64/libtinyasr.so` (1.7 MB),
  `classes.jar` (public + internal + `com/tinyasr/android/tinyasr-catalog.json`),
  `AndroidManifest.xml`, ProGuard consumer rules (empty).
- Native libraries are prebuilt and committed under
  `library/src/main/jniLibs/` so consumers and JitPack need neither Rust nor the
  Android NDK. AGP strips debug symbols when packaging the AAR, so the `.so` files
  inside the AAR are smaller, byte-different stripped copies with identical ELF
  layout, 16 KB LOAD alignment, NEEDED libs and exported JNI symbols.

## 2. Local Maven (verified)

```bash
./gradlew :library:publishToMavenLocal -PVERSION_NAME=1.0.0
ls ~/.m2/repository/com/github/abbasnaqdi/tiny-asr-android-lib/1.0.0/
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

JitPack builds from the **public** GitHub repository `abbasnaqdi/tiny-asr-android-lib`
at a tag. Requirements and configuration:

- `jitpack.yml` at repository root:
  ```yaml
  jdk: [openjdk21]
  before_install:
    - echo "sdk.dir=$ANDROID_HOME" > local.properties || true
    - (yes | sdkmanager "platforms;android-37.1" "build-tools;37.0.0" >/dev/null 2>&1 || true)
  install:
    - ./gradlew :library:publishToMavenLocal -x test -PVERSION_NAME="${VERSION:-1.0.0}" --console=plain
  ```
  Only `:library` is built/published; tests, sample, consumer and Rust builds
  are skipped. Native `.so` files are already committed. `openjdk21` is
  requested for Gradle 9.9.4/AGP 9.5.3; JitPack's Android SDK is used for
  `compileSdk 37.1` (if the image lacks that platform, `sdkmanager` can install
  it in `before_install`; see Troubleshooting below).
- Release process: commit, push `main`, create tag `1.0.0`, make the repository public, then request
  `https://jitpack.io/com/github/abbasnaqdi/tiny-asr-android-lib/1.0.0/build.log` (or use the JitPack
  Look Up UI). JitPack publishes multi-module builds as
  `com.github.abbasnaqdi.tiny-asr-android-lib:<module>:<tag>` (aggregate `com.github.abbasnaqdi:tiny-asr-android-lib:<tag>`);
  our custom `install` publishes `com.github.abbasnaqdi:tinyasr-android:<version>` to Maven local, so confirm
  the artifact coordinates JitPack reports in its build output/UI after the first build.
- Consumers:
  ```kotlin
  repositories { maven { url = uri("https://jitpack.io") } }
  dependencies { implementation("com.github.abbasnaqdi:tinyasr-android:1.0.0") }
  // or the JitPack module coordinate reported by JitPack after the first build, e.g.
  // implementation("com.github.abbasnaqdi.tiny-asr-android-lib:library:1.0.0")
  ```
- **Verification status**: **NOT verified** — see §7. Local Maven resolution and
  the external consumer project are verified; JitPack cannot be built until the
  public repository exists.

## 4. GitHub Actions CI (`.github/workflows/ci.yml`) and Release (`.github/workflows/release.yml`)

Jobs configured (updated 2026-12-31 to latest action majors, latest stable toolchain):

1. **verify** (push/PR/manual): catalog check against the pinned HF revision, smoke
   assets, `cargo test --release --locked` (unit + real-model), host native build,
   JVM unit tests (real host JNI + models), release AAR + sample APK,
   `tools/verify-aar.sh`, local Maven publish + `consumer-test` assemble, artifact
   upload.
2. **instrumented** (`workflow_dispatch` only, to protect GitHub Free minutes and
   avoid noisy failures on every push): API 34 x86_64 emulator with KVM, fixture
   push via `tools/run-instrumented-tests.sh`, library + sample connected tests,
   merged JaCoCo reports, regression gate, consumer connected tests.

Actions used (latest tags verified via GitHub API): `actions/checkout@v7`,
`actions/setup-java@v6`, `actions/setup-python@v7`, `gradle/actions/setup-gradle@v6`,
`android-actions/setup-android@v4` (installs `platforms;android-37.1`,
`build-tools;37.0.0`, `platform-tools` declaratively), `actions/upload-artifact@v7`,
`dtolnay/rust-toolchain@stable`, `reactivecircus/android-emulator-runner@v2.38.0`.
All workflows pass `actionlint` and the commands were replayed from a clean clone
locally.

- `release.yml` (`workflow_dispatch` only while billing-locked; originally tag
  `v*`/`1.*`) builds the debug-signed, directly-installable sample APK
  (`:sample:assembleRelease`) and library AAR, and creates/updates a GitHub
  Release attaching `tinyasr-sample-<tag>.apk`, `tinyasr-android-<tag>.aar` and
  `SHA256SUMS` using the runner's automatic `GITHUB_TOKEN`
  (`permissions: contents: write`). No repository secrets are required.
- `ci.yml` is also `workflow_dispatch` only right now (push/PR triggers removed
  to stop automatic failure emails caused by the GitHub account billing lock —
  see §9). The `verify` job covers catalog check, Rust tests, host-native JVM
  tests, release AAR/APK build, AAR verification and local-Maven consumer build.
  The `instrumented` job is manual-only.
- **GitHub Free account notes** (verified against GitHub docs, 2026): GitHub
  Releases (including uploaded release assets, 2 GiB per file) are available on
  both public and private repositories on the Free plan. Actions on public
  repositories use standard hosted runners without a minute cap; private
  repositories get 2,000 free minutes/month. Creating a release with
  `GITHUB_TOKEN` inside a workflow works on Free. **Private-repo release assets
  require a logged-in collaborator to download**, so the repo must be public
  for a direct public APK download. No release has been created remotely yet
  because this repository is private and no valid GitHub API token is available
  locally (see §7); pushing a tag once the repo is public triggers the workflow.

These workflow files were written and YAML-checked locally but have not been
executed by GitHub Actions in this environment (no remote runner). Their first
remote run should be treated as verification, not assumed.

## 5. Reproducibility checklist

- Upstream vendored at `c2e03f2…` (`native/third_party/tinyasr/UPSTREAM_REVISION`).
- `native/Cargo.lock` committed; all scripts build with `--locked`.
- Gradle wrapper 9.9.4 + `gradle/libs.versions.toml` pins AGP 9.5.3, Kotlin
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
- [ ] GitHub Actions remote run (workflow updated to latest actions and clean-clone-tested; remote run not verifiable from this host).
- [ ] JitPack remote build + consumer resolution — **blocked** (public GitHub
      repository could not be created; see §7).

## 7. Publication verification log (updated 2026-12-31)

- **Local Maven — verified.** `./gradlew :library:publishToMavenLocal -PVERSION_NAME=1.0.0`
  wrote `~/.m2/repository/com/github/abbasnaqdi/tinyasr-android/1.0.0/{aar,pom,module,-sources.jar}`;
  `tools/verify-aar.sh` passed (3 ABIs, `TinyAsr`/`JniNativeBridge`, catalog resource);
  `consumer-test` resolved the AAR from `mavenLocal()` and its 2 instrumented tests passed on the
  API 34 x86_64 emulator (real native load + Persian transcription).
- **GitHub repository — pushed (history author email rewritten).** The account created `git@github.com:abbasnaqdi/tiny-asr-android-lib.git`
  using Git's **SHA-256 object format**. The local SHA-1 history was converted with
  `git fast-export | git fast-import` into a SHA-256 repository (same commits/trees/messages; hashes
  differ) and pushed: `main` and tags `1.0.0`/`v1.0.0` (SHA-256). On 2026-12-31 all commits were
  rewritten (same trees/messages/timestamps) so author and committer are
  `Abbas Naqdi <naqdi.ab@gmail.com>` (previously `a.naghdi@mahsan.co`), then force-pushed with
  tags `1.0.0`/`v1.0.0` pointing at the rewritten HEAD (SHA-256 hashes changed; see `git log`).
  `git config --local user.email` in this repo is now `naqdi.ab@gmail.com`. Note: an earlier attempt
  to create `abbasnaqdi/tiny-asr-android-lib` failed because `GITHUB_TOKEN` returns HTTP 401 Bad
  credentials and SSH cannot create repositories; that is no longer relevant for pushing.
- **JitPack — blocked (repository is private).** Unauthenticated GitHub API
  `GET /repos/abbasnaqdi/tiny-asr-android-lib` returns 404 (not in the public repo list), and
  `https://jitpack.io/com/github/abbasnaqdi/tiny-asr-android-lib/1.0.0/build.log` plus the JitPack build API
  return **HTTP 401 "Repo not found or no token provided"**. No JitPack build ran; no JitPack claim is made.
- **To finish publication**: make the GitHub repository public (or add a JitPack access token in the
  JitPack UI), then:
  ```bash
  curl -sS https://jitpack.io/com/github/abbasnaqdi/tiny-asr-android-lib/1.0.0/build.log
  # confirm the published coordinate in the JitPack Look Up UI, switch consumer-test/settings.gradle.kts
  # from mavenLocal() to maven("https://jitpack.io"), then:
  (cd consumer-test && ./gradlew :app:assembleDebug :app:connectedDebugAndroidTest)
  ```
- **GitHub Actions — failure emails investigated (2026-12-31).** The user reported repeated
  Actions failure emails. Actions logs/API are unreachable from this host (repository is private
  and local `GITHUB_TOKEN` returns 401), so the exact failing run log could not be read. Likely
  causes were addressed: outdated action majors (including pre-SHA-256 checkout) replaced with
  current majors, declarative `setup-android@v4` `packages` instead of raw `sdkmanager`,
  unnecessary Android Rust targets removed, block-style YAML, job timeouts, and emulator jobs made
  manual-only. Workflow YAML passes `actionlint` 1.7.12 and the CI/build commands were replayed
  from a clean clone locally. If failure emails continue, inspect the failing run log in the GitHub
  Actions tab (or check account Actions billing/minutes for the private repo) — the workflow may
  still be blocked by GitHub-side account/Actions settings that are not visible from here.
- **GitHub Actions — not remotely verified** (no remote runner / repository is private and
  `GITHUB_TOKEN` returns 401); workflow YAML is committed and mirrors the locally verified commands.
- **GitHub Release (sample APK) — prepared, blocked on visibility/token.** Locally
  `./gradlew :sample:assembleRelease` produces a 13.8 MB debug-signed `sample-release.apk` that
  installs and launches on the API 34 x86_64 emulator (verified via `adb install` + UI dump).
  `.github/workflows/release.yml` attaches it to a GitHub Release on tag push. The repository is
  still private (unauthenticated GitHub API 404, JitPack 401) and no valid `GITHUB_TOKEN` is
  available locally, so the release object/assets cannot be created from this environment yet.
  Once the repo is public, pushing a tag (e.g. `v1.0.0`) triggers the release workflow and the APK
  is directly downloadable from the Releases page.

## 8. Troubleshooting JitPack

| Symptom | Fix |
| --- | --- |
| `Could not find com.github.abbasnaqdi:tinyasr-android` | tag `1.0.0` must exist and JitPack build must have succeeded; check `build.log` |
| Android SDK platform missing on JitPack image | ensure the `sdkmanager` line in `jitpack.yml` runs and licenses are accepted |
| Wrong published version on future tags | pass `-PVERSION_NAME="${VERSION:-1.0.0}"` (JitPack sets `VERSION` from the tag) |
| Old build cached after re-tag | use JitPack "Rebuild" / bump the tag |



## 9. GitHub Actions failure emails — root cause and fix (2026-12-31)

The GitHub Actions page for the latest runs (`CI` run 8 / `Release` run 4, commit
`43069fb`, repository now public) shows the exact annotation:

> `The job was not started because your account is locked due to a billing issue.`

So the failure emails were **not workflow/code failures** — GitHub refuses to
start any job on the account until the billing issue is resolved. Fix steps for
the account owner:

1. Open GitHub → Settings → Billing and plans, clear the failed payment /
   spending limit / locked state (a private-repo Actions minute limit or failed
   card can lock the account).
2. Once unlocked, run the workflows manually from the Actions tab
   (`workflow_dispatch`) — both workflows are manual-only right now so pushes do
   not produce failure-email spam.
3. Optionally re-add automatic triggers in `.github/workflows/ci.yml`
   (`push: branches: [main]`, `pull_request`) and
   `.github/workflows/release.yml` (`push: tags: ['v*', '1.*']`).

Because Actions cannot run and no valid `GITHUB_TOKEN` is available locally, a
GitHub Release object could not be created from this environment. The built,
installable sample APK is therefore committed directly for immediate download:
`releases/tinyasr-sample-1.0.0.apk` (13.8 MB) with `releases/SHA256SUMS`; raw URL
`https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/tinyasr-sample-1.0.0.apk`.
Once billing is fixed, running the Release workflow (or pushing a tag after
re-enabling triggers) creates the proper GitHub Release with the same APK + AAR +
checksums.

JitPack status after the repository became public: the GitHub web page and
anonymous HTTPS `git ls-remote` return 200, but
`https://jitpack.io/com/github/abbasnaqdi/tiny-asr-android-lib/1.0.0/build.log`
still returns **HTTP 401 "Repo not found or no token provided"** (cache-busted).
No JitPack build/claim is made; this may require a JitPack sign-in/lookup or
depend on JitPack's handling of SHA-256 repositories.
