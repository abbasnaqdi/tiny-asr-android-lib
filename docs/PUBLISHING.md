# Publishing and Distribution

## 1. Artifacts

- Maven coordinates (for local publishing/JitPack): `com.github.abbasnaqdi:tinyasr-android:<version>`.
- Current version: **1.10.0** (tags `1.10.0` / `v1.10.0`).
- Direct downloads (committed in `releases/`, no GitHub Actions needed):
  `https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/`
  - `nava-sample-1.10.0.apk` — installable sample (debug-key signed, model-free; downloads models in-app)
  - `nava-android-1.10.0.aar` — universal AAR (prebuilt arm64-v8a, armeabi-v7a, x86_64 `.so` with TinyASR + TinyTranslate JNI; metadata catalogs)
  - `nava-android-1.10.0.jar` — classes + catalog resources extracted from the AAR (no `.so`/manifest; use the AAR on Android)
  - `SHA256SUMS` — checksums of the three files

Only these four files are kept in `releases/`; per-ABI and bundled-model AARs are built locally into `dist/1.10.0/` by `./build.sh` and are not committed.

## 2. Local Maven

```bash
./gradlew :library:publishToMavenLocal -PVERSION_NAME=1.10.0
ls ~/.m2/repository/com/github/abbasnaqdi/tinyasr-android/1.10.0/
tools/verify-aar.sh
```

Kotlin metadata note: compiled with Kotlin 2.5.0; with AGP 9.5 built-in Kotlin add `org.jetbrains.kotlin.android` 2.5.0+ on the consumer build classpath.

## 3. GitHub Release without Actions

GitHub Actions are intentionally removed (the account is billing-locked and no financial info is available; automatic runs failed with *“The job was not started because your account is locked due to a billing issue.”*). Creating a Release object needs authentication once and costs nothing:

1. **Manual:** open `https://github.com/abbasnaqdi/tiny-asr-android-lib/releases/new?tag=v1.10.0`, drag & drop the files from `releases/`, publish.
2. **Free fine-grained PAT:** `GH_TOKEN=github_pat_xxx tools/publish_github_release.sh 1.10.0 v1.10.0` (Contents: Read and write on the repo). Without a token the script prints manual steps.

`tools/stage_release_assets.sh 1.10.0` copies already-built files from `dist/1.10.0/` and the built sample APK into `releases/`, extracts the JAR and writes `SHA256SUMS`; it does **not** compile anything. `tools/publish_github_release.sh` only uploads staged files.

## 4. JitPack (not verified)

The GitHub repo is public, but `https://jitpack.io/com/github/abbasnaqdi/tiny-asr-android-lib/1.10.0/build.log` returned HTTP 401 "Repo not found or no token provided" (also for 1.0.0); this may require JitPack sign-in/lookup or depend on SHA-256 Git repository support. No JitPack claim is made; use the direct AAR/JAR or local Maven.

## 5. Release checklist

- [x] Library/sample/Rust tests pass locally; connected tests pass on API 34 emulator.
- [x] ELF/AAR verification; direct release files staged and `sha256sum -c` passes.
- [x] Release APK installed and verified on emulator (main UI + voice keyboard enabled/selected/listening).
- [ ] 100% coverage target (measured gaps documented in `docs/TESTING.md`).
- [ ] ARM hardware runtime verification (compiled/ELF-verified only).
- [ ] JitPack lookup (401 above).
