# TinyASR Android 1.9.0 — direct downloads

These four files are committed to the public repository so they can be downloaded directly
**without GitHub Actions, billing, tokens or a GitHub Release object**. Raw base URL:

`https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/`

| File | Size | What it is |
| --- | --- | --- |
| [`tinyasr-sample-1.9.0.apk`](https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/tinyasr-sample-1.9.0.apk) | 16.6 MB | Installable Compose sample app (debug-key signed; `adb install -r`). Speech + optional translation models download on first use from their pinned revisions. |
| [`tinyasr-android-1.9.0.aar`](https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/tinyasr-android-1.9.0.aar) | 3.54 MB | Universal library AAR with prebuilt `.so` for `arm64-v8a`, `armeabi-v7a`, `x86_64`, manifest, consumer rules and speech + translation catalogs. |
| [`tinyasr-android-1.9.0.jar`](https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/tinyasr-android-1.9.0.jar) | 460 KB | Classes + catalogs extracted from the AAR (`classes.jar`). For compilation/tooling; no `.so`, manifest or Android resources — use the AAR on Android. |
| [`SHA256SUMS`](https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/SHA256SUMS) | — | SHA-256 checksums of the three files above. |

```bash
cd releases && sha256sum -c SHA256SUMS
```

## Install / integrate

- **APK**: `adb install -r tinyasr-sample-1.9.0.apk` (min Android 8.0 / API 26).
- **AAR**: copy `tinyasr-android-1.9.0.aar` into your app's `libs/` and add
  `implementation(files("libs/tinyasr-android-1.9.0.aar"))` (plus `kotlinx-coroutines-core`
  1.11.0 via the AAR's POM; on AGP 9.5's built-in Kotlin add `org.jetbrains.kotlin.android`
  2.5.0 or newer to the build classpath). See `docs/API.md` and `README.md`.
- Other build outputs (per-ABI AARs, bundled speech-model `-fa`/`-en`/`-auto-en-fa` AARs) are
  created locally by `./build.sh` in `dist/1.9.0/` but are intentionally not committed here; models
  are downloaded at runtime by the app repository.

## Scripts

- `tools/stage_release_assets.sh 1.9.0` — copies these four files from `dist/` + the built sample
  APK into `releases/`, extracts the JAR and writes `SHA256SUMS`. **It does not build anything.**
- `tools/publish_github_release.sh 1.9.0 v1.9.0` — uploads these staged files to a GitHub Release
  using a free fine-grained token (`GH_TOKEN=...`, Contents: Read and write); without a token it
  prints manual drag-and-drop steps. **It does not build anything and needs no GitHub Actions.**

## Creating a GitHub Release later (optional, still no Actions)

- **Manual (free, no token/payment)**: open
  `https://github.com/abbasnaqdi/tiny-asr-android-lib/releases/new?tag=v1.9.0`, title
  `TinyASR Android 1.9.0`, drag & drop `tinyasr-sample-1.9.0.apk`, `tinyasr-android-1.9.0.aar`,
  `tinyasr-android-1.9.0.jar` and `SHA256SUMS`, publish.
- **Token script (free fine-grained PAT)**: `GH_TOKEN=github_pat_xxx tools/publish_github_release.sh 1.9.0 v1.9.0`.
