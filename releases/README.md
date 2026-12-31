# TinyASR Android 1.0.0 — direct downloads

These files are committed to the public repository so they can be downloaded directly **without
GitHub Actions, billing, tokens or a GitHub Release object**. Raw base URL:

`https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/`

| File | Size | What it is |
| --- | --- | --- |
| [`tinyasr-sample-1.0.0.apk`](tinyasr-sample-1.0.0.apk) | 13.8 MB | Installable Compose sample app (debug-key signed; `adb install -r`). Model-free: downloads models from the pinned Hugging Face revision on first use. |
| [`tinyasr-android-1.0.0.aar`](tinyasr-android-1.0.0.aar) | 2.53 MB | Universal library AAR with prebuilt `.so` for `arm64-v8a`, `armeabi-v7a`, `x86_64`, manifest, consumer rules and catalog resource. |
| [`tinyasr-android-1.0.0-arm64-v8a.aar`](tinyasr-android-1.0.0-arm64-v8a.aar) | 1.12 MB | ABI-specific AAR (`arm64-v8a`). |
| [`tinyasr-android-1.0.0-armeabi-v7a.aar`](tinyasr-android-1.0.0-armeabi-v7a.aar) | 1.01 MB | ABI-specific AAR (`armeabi-v7a`). |
| [`tinyasr-android-1.0.0-x86_64.aar`](tinyasr-android-1.0.0-x86_64.aar) | 1.26 MB | ABI-specific AAR (`x86_64`). |
| [`tinyasr-android-1.0.0.jar`](tinyasr-android-1.0.0.jar) | 446 KB | Classes + catalog resource extracted from the AAR (`classes.jar`). For compilation/tooling; it has no `.so`, manifest or Android resources — use the AAR on Android. |
| [`SHA256SUMS`](SHA256SUMS) | — | SHA-256 checksums of all files above. |

```bash
cd releases && sha256sum -c SHA256SUMS
```

## Install / integrate

- **APK**: `adb install -r tinyasr-sample-1.0.0.apk` (min Android 8.0 / API 26).
- **AAR**: copy `tinyasr-android-1.0.0.aar` into your app's `libs/` and add
  `implementation(files("libs/tinyasr-android-1.0.0.aar"))` (plus `kotlinx-coroutines-core`
  1.11.0 via the AAR's POM; on AGP 9.5's built-in Kotlin add `org.jetbrains.kotlin.android`
  2.5.0 or newer to the build classpath). See `docs/API.md` and `README.md`.
- Bundled-model AARs (`-fa`, `-en`, `-auto-en-fa`) can be built locally with `./build.sh`
  (outputs in `dist/1.0.0/`); they were not committed here because of their size.

## Creating a GitHub Release later (optional, still no Actions)

GitHub Actions are intentionally removed (the account is billing-locked and no financial info is
available). Creating a Release object needs authentication once:

- **Manual (free, no token/payment)**: open
  `https://github.com/abbasnaqdi/tiny-asr-android-lib/releases/new?tag=v1.0.0`, title
  `TinyASR Android 1.0.0`, drag & drop the files above + `SHA256SUMS`, publish.
- **Token script (free fine-grained PAT, Contents: Read and write on this repo)**:
  `GH_TOKEN=github_pat_xxx tools/publish_github_release.sh 1.0.0 v1.0.0`
  (interactive dry-run without token prints the manual steps).

Rebuild/stage future versions locally with:
`./build.sh --version 1.0.1 && ./gradlew :sample:assembleRelease && tools/stage_release_assets.sh 1.0.1`.
