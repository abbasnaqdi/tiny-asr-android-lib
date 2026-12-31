# TinyASR Android

On-device multilingual speech recognition for Android, built on the official
[TinyASR](https://github.com/dkaraush/tinyasr) engine (pinned at `c2e03f2`).
No Rust or NDK needed by the app, no cloud service, no audio or transcript ever
leaves the device.

- 100% on-device: streaming ASR, VAD, spoken language identification (TinyLID),
  paragraphing, resampling and audio decoding.
- 38 model packs covering **100 language/script variants (73 base languages)** —
  including all 12 Arabic variants, `zh-Hans`/`zh-Hant`, Japanese Kana/Hiragana,
  Serbian Cyrillic/Latin, Uzbek Latin/Cyrillic/mixed, Kurdish and Norwegian
  variants. Target languages are Persian and English; every other catalog
  language works the same way.
- Adaptive: switch language at runtime (even mid live session), smart model
  resolution (installed-first, ambiguity errors, download hints), battery-aware
  power modes.
- Small and fast: prebuilt `libtinyasr.so` for `arm64-v8a`, `armeabi-v7a`,
  `x86_64`; ~1.8 s for prepare + 10 s Persian + LID + 10 s English on the
  Android 14 x86_64 emulator.
- Minimum Android 8.0 (API 26), compiled/targeted at API 37.

| Empty | Persian result (RTL) | Language sheet | Settings |
| --- | --- | --- | --- |
| ![empty](docs/screenshots/01_empty_light.png) | ![fa](docs/screenshots/06_persian_result_light.png) | ![lang](docs/screenshots/02_language_sheet_light.png) | ![settings](docs/screenshots/04_settings_light.png) |
| ![dark](docs/screenshots/05_empty_dark.png) | ![fa ui](docs/screenshots/10_persian_ui_light.png) | ![fa settings](docs/screenshots/11_persian_settings_light.png) | ![recording](docs/screenshots/09_recording_light.png) |
| Dark theme + toggle | Persian interface (RTL) | Persian settings | Recording |

The sample app was rebuilt in **Material 3 Expressive** theme: round tonal controls, pressed/segmented
buttons, expressive loading indicator, light/dark/system toggle beside Settings (with visible icons in
both themes), English & Persian pinned at the top of the language sheet, one-tap Copy/Share on the
transcript, a clear “Open audio” hint with supported formats, English/Persian interface switch
(default English), and per-setting recommendations plus info dialogs (details in
[`docs/SAMPLE_APP_DESIGN.md`](docs/SAMPLE_APP_DESIGN.md)).

**Download the sample APK:** [`tinyasr-sample-1.1.0.apk`](https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/tinyasr-sample-1.1.0.apk) (13.9 MB;
installable on Android 8.0+). See [Direct downloads](#direct-downloads-no-github-actions-needed)
for the library AAR, JAR and checksums.

## Add it to your app

```kotlin
// settings.gradle.kts
repositories {
    google()
    mavenCentral()
    maven { url = uri("https://jitpack.io") }
}

// app/build.gradle.kts
dependencies {
    implementation("com.github.abbasnaqdi:tinyasr-android:1.1.0")
}
```

Manifest permissions (the library declares none): add `RECORD_AUDIO` for live
listening and `INTERNET` if models are downloaded at runtime. Request
`RECORD_AUDIO` from the app when the user starts recording;
`startListening()` throws `TinyAsrException.PermissionRequired` otherwise.

> **Publication status:** the repository
> `github.com/abbasnaqdi/tiny-asr-android-lib` is public (`main` + tags
> `1.1.0`/`v1.1.0` (plus older `1.0.0`); Git SHA-256 object format, commits authored as
> `naqdi.ab@gmail.com`). **GitHub Actions were removed** (the account is
> billing-locked and has no financial info); no Actions or billing are needed.
> Prebuilt files are committed under [`releases/`](releases/README.md) for direct
> download: sample APK, universal AAR, JAR and `SHA256SUMS` (only these four). A GitHub Release
> object can be created manually via the GitHub web UI or with
> `tools/publish_github_release.sh` using a free fine-grained token. JitPack
> still returns 401; local Maven publication and the independent `consumer-test`
> project are verified. See `docs/PUBLISHING.md` §4/§7. With AGP 9.5's built-in
> Kotlin, put `org.jetbrains.kotlin.android` 2.5.0 (or newer) on the consumer
> build classpath to read the library's Kotlin 2.5 metadata.

## Direct downloads (no GitHub Actions needed)

Only these four files are committed under `releases/`:

| Download | Size | Description |
| --- | --- | --- |
| [`tinyasr-sample-1.1.0.apk`](https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/tinyasr-sample-1.1.0.apk) | 13.9 MB | Installable Compose sample APK (debug-key signed; downloads models on first use) |
| [`tinyasr-android-1.1.0.aar`](https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/tinyasr-android-1.1.0.aar) | 2.53 MB | Universal library AAR (all 3 ABIs) |
| [`tinyasr-android-1.1.0.jar`](https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/tinyasr-android-1.1.0.jar) | 446 KB | Classes + catalog resource JAR (`classes.jar` from the AAR) |
| [`SHA256SUMS`](https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/SHA256SUMS) | — | SHA-256 checksums |

Verify with `cd releases && sha256sum -c SHA256SUMS`. To attach these files to a proper GitHub
Release later (still without Actions): drag & drop them at
`https://github.com/abbasnaqdi/tiny-asr-android-lib/releases/new?tag=v1.1.0`, or run
`GH_TOKEN=... tools/publish_github_release.sh 1.1.0 v1.1.0` with a free fine-grained token
(Contents: Read and write).

## Quick start

Transcribe a file with automatic language detection:

```kotlin
val asr = TinyAsr.create(context, Language.AUTO)
try {
    asr.prepare { progress -> /* Downloading / Loading / Ready */ }
    val result = asr.transcribe(audioUri)
    println("${result.language.displayName}: ${result.text}")
} finally {
    asr.close()
}
```

Explicit language (Persian, English, or any catalog code):

```kotlin
val config = TinyAsrConfig(
    language = Language.PERSIAN,
    beamWidth = 4,
    paragraphing = true,
    lowCpuMode = false,
    threads = Threading.Auto,
    powerMode = PowerMode.Automatic,
    recognitionMode = RecognitionMode.Balanced,
    ambiguityPolicy = AmbiguityPolicy.Error,
    modelDirectory = null,               // default: filesDir/models
    contextHints = ContextHints(title = "Family chat", phrases = listOf("TinyASR")),
)
val asr = TinyAsr.create(context, config)
asr.prepare()
val result = asr.transcribe(File("/sdcard/Download/note.wav"))
println(result.text)
```

Every `TinyAsrConfig` field has a default, so use named arguments only for what you need (or
`config.copy(...)`). `TinyAsr.create(context, Language.PERSIAN)` is the one-line shorthand.
Other languages are dynamic: `Language("uz-Cyrl")` or
`Language.catalog().first { it.baseCode == "zh" && it.script == "Hant" }`.

Live microphone:

```kotlin
val asr = TinyAsr.create(context, Language.AUTO)
val session = asr.startListening()
session.events.collect { event ->
    when (event) {
        is AsrEvent.Partial -> showPartial(event.text)
        is AsrEvent.Commit -> showCommitted(event.text)
        is AsrEvent.LanguageDetected -> showLanguage(event.language)
        is AsrEvent.LanguageChanged -> showLanguage(event.language)
        is AsrEvent.Completed -> showFinal(event.result.text)
        is AsrEvent.Error -> showError(event.error)
        else -> Unit
    }
}
// from another coroutine: session.stop()  (graceful, emits Completed)  or session.cancel()
```

Helpers: `session.awaitResult { partial -> }` collects a session and returns the
final `TranscriptionResult` (throws typed errors).

## Models, languages and resolution

**Sample app download:** [`tinyasr-sample-1.1.0.apk`](https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/tinyasr-sample-1.1.0.apk) — models are downloaded automatically from the pinned Hugging Face revision on first use.


- **Smart resolution**: installed/bundled/local models are used first even if
  that is not the catalog-default pack. If several installed packs match the
  language, the library throws `TinyAsrException.AmbiguousModel` listing them;
  choose with `packId` (config, `TranscribeOptions.packId`,
  `ListeningOptions.packId`, `switchLanguage(packId = …)`) or set
  `ambiguityPolicy = AmbiguityPolicy.PreferDefault`. If nothing is installed,
  the canonical default pack is downloaded (if online) or
  `ModelMissing` is thrown offline.
- **Preflight**: `asr.modelManager.resolve(language)` returns `Ready`, `Bundled`,
  `NeedsDownload(gzipBytes)`, `Ambiguous`, `Unsupported` or `Auto`. The chosen
  pack is visible as `result.language.packId`.
- **Model sources**:
  - automatic download from the pinned Hugging Face revision
    (`0b8ad96c…`, immutable, SHA-256 + raw SHA-256 verified);
  - bundled AAR flavors (`-fa`, `-en`, `-auto-en-fa`): `assets/models/*.gz`
    (or raw files after AAPT processing) are installed offline automatically;
  - explicit URL: `asr.modelManager.installFromUrl("fa", url) { progress -> }`;
  - local file/stream/assets: `installFromFile/installFromStream/installFromAssets`;
  - direct file overrides: `modelFiles = mapOf("fa" to File("…/fa.tzf"))` (raw or
    official `.gz`).
- **Languages**: `ModelManager.catalog.languages` / `Language.catalog()` has all
  94 canonical entries with native names, scripts and pack ids; `docs/LANGUAGES.md`
  has the full verified table.
- **AUTO**: TinyLID (78 languages + `other`, VAD-filtered) detects the spoken
  language; LID-only languages (`ca`, `ne`, `sw`, `tl`) and `other` produce an
  explicit `UnsupportedDetectedLanguage`. Script variants are chosen explicitly
  (`zh-Hans`, `zh-Hant`, `uz-Cyrl`, `sr_latn`, …).

## Adaptive switching, accuracy and battery

```kotlin
// change language at runtime (downloads/loads the pack if needed)
val info: LanguageInfo? = asr.switchLanguage(Language.ENGLISH) { progress -> }

// change language mid live session: current sentence is flushed, model swaps,
// capture continues and AsrEvent.LanguageChanged is emitted
val live = asr.startListening()
live.switchLanguage(Language.PERSIAN)

asr.unload()   // free native models between uses; next call reloads
```

TinyASR ships **one INT4 weight set per language pack** — there is no separate
“fast model” and “accurate model”. Speed/accuracy comes from decoding:

- `RecognitionMode.Fast`: greedy full-context beam (1) + low-CPU live decoding.
- `RecognitionMode.Balanced` (default): upstream default beam (4).
- `RecognitionMode.Accurate`: beam 8 full-context search (slower, most accurate).

An explicit `beamWidth` overrides the preset. `PowerMode.LowPower` uses one
worker thread, low-CPU live re-decoding and greedy default beam;
`PowerMode.Automatic` (default) switches to LowPower when Android battery saver
is active. There are no wake locks, timers or polling loops; idle threads block
on queues. `ListeningSession.switchLanguage(Language.AUTO)` is intentionally not
supported (start a new session for AUTO).

## Audio, errors and lifecycle

- **Audio**: WAV (PCM 8/16/24/32, float 32/64, extensible, 1–16 channels) via a
  pure Kotlin decoder; AAC/M4A, MP3, Opus/OGG, FLAC, Vorbis, AMR via the
  device's `MediaExtractor`/`MediaCodec`. Any 4–192 kHz input is resampled to
  16 kHz mono float by a native Kaiser-sinc streaming resampler. Long files use
  a bounded native sliding window (~2–3 MiB audio) and chunked decoding; result
  word/segment lists grow with transcript length.
- **Errors**: all typed subclasses of `TinyAsrException` with a stable `code`
  (`UnsupportedLanguage`, `AmbiguousModel`, `UnsupportedDetectedLanguage`,
  `NoSpeechDetected`, `ModelMissing`, `ModelDownload`, `CorruptAsset`,
  `ModelIncompatible`, `AudioDecode`, `InvalidInput`, `PermissionRequired`,
  `InsufficientStorage`, `Inference`, `EngineClosed`, `Busy`, `NativeLoad`,
  `UnsupportedAbi`). Cancellation is `CancellationException`.
- **Lifecycle**: `TinyAsr` is `Closeable`; one live session at a time; live and
  prepare/transcribe/startListening are mutually exclusive (`Busy`). `close()`
  is idempotent and cleans up native handles safely (off the caller thread when
  active jobs exist).

## Build & distribution (maintainers)

```bash
./build.sh                         # catalog check, native builds, tests, AAR + dist variants
./build.sh --skip-tests            # faster
./build.sh --version 1.0.1
```

`dist/<version>/` receives (sizes from the latest run; full table in
[`docs/ARTIFACT_SIZES.md`](docs/ARTIFACT_SIZES.md)):

| Artifact | ABIs | Bundled models | Size |
| --- | --- | --- | --- |
| `tinyasr-android-1.1.0.aar` (universal, model-free) | all 3 | — | 2.53 MB |
| `tinyasr-android-1.1.0-arm64-v8a.aar` | arm64-v8a | — | 1.12 MB |
| `tinyasr-android-1.1.0-armeabi-v7a.aar` | armeabi-v7a | — | 1.01 MB |
| `tinyasr-android-1.1.0-x86_64.aar` | x86_64 | — | 1.26 MB |
| `tinyasr-android-1.1.0-fa.aar` | all 3 | Persian (`fa`+VAD+tinypar) | 41.00 MB |
| `tinyasr-android-1.1.0-en.aar` | all 3 | English (`en-ru-uk`+VAD+tinypar) | 38.58 MB |
| `tinyasr-android-1.1.0-auto-en-fa.aar` | all 3 | Auto EN/FA (`fa`+`en-ru-uk`+TinyLID+VAD+tinypar) | 78.28 MB |

Upstream `libtinyasr.a`: 22.2–27.3 MB per target. Our `libtinyasr.so`: 1.27–2.14
MB per ABI unstripped (0.95–1.85 MB stripped inside the AAR; 5.23 → 4.18 MB
across the 3 ABIs). `dist/<version>/` also has `SHA256SUMS`.

Toolchain pinned to the latest stable releases verified on 2026-12-31: Gradle
9.9.4, AGP 9.5.3, Kotlin 2.5.0, Compose BOM 2026.12.00, core-ktx 1.20.0,
activity-compose 1.13.1, lifecycle 2.11.1, coroutines 1.11.0, Kover 0.9.11,
JaCoCo 0.8.16, Rust 1.101.0, `jni` 0.22.5, NDK r28c (API 37.1).

Sample APK and library files: direct downloads in [`releases/`](releases/README.md)
(only APK, universal AAR, JAR, `SHA256SUMS`). `./build.sh` builds native libs, tests, the release
AAR and `dist/` variants (per-ABI and bundled `-fa`/`-en`/`-auto-en-fa` stay local); the sample
APK is built with `./gradlew :sample:assembleRelease`. `tools/stage_release_assets.sh 1.1.0` only
copies/stages those four files (it does not compile); `tools/publish_github_release.sh` only
uploads them (free token or manual web UI, no GitHub Actions).

## Tests and coverage

- 76 library JVM tests (real host JNI + real models), 15 Rust unit + 4 Rust
  real-model tests, 6 library instrumented tests, 3 sample JVM tests, 27 sample
  instrumented (UI + ViewModel end-to-end), 2 external consumer tests — all passing.
- Measured coverage (unit + instrumented merged, JaCoCo): library **90.48% line
  / 73.00% branch** (82.87% instruction, 85.58% method), sample **90.31% line /
  62.41% branch** (88.20% instruction, 86.04% method), Rust wrapper **91.64% line / 91.78% function / 86.82%
  region**. The 100% target is **not yet met**; no files were excluded and the
  remaining gaps are listed in [`docs/TESTING.md`](docs/TESTING.md).
- Real FLEURS clips validated (host): Persian, English, Chinese Simplified and
  Traditional, Japanese, German, Arabic, Hindi; LID correct for all 7 tested
  languages. Device: Persian and AUTO-English with the packaged x86_64 AAR.

## Documentation

- [`docs/HOW_IT_WORKS.md`](docs/HOW_IT_WORKS.md) — how the engine and this Android integration work.
- [`docs/BUILDING.md`](docs/BUILDING.md) — complete manual, verified build instructions.
- [`docs/API.md`](docs/API.md) — full public API reference.
- [`docs/LANGUAGES.md`](docs/LANGUAGES.md) · [`docs/MODELS.md`](docs/MODELS.md) — verified catalog and model assets.
- [`docs/TESTING.md`](docs/TESTING.md) · [`docs/COVERAGE_STRATEGY.md`](docs/COVERAGE_STRATEGY.md) — tests, TDD record, coverage.
- [`docs/VERIFICATION.md`](docs/VERIFICATION.md) — captured command outputs and measurements.
- [`docs/ARTIFACT_SIZES.md`](docs/ARTIFACT_SIZES.md) — measured binary/AAR sizes.
- [`docs/PUBLISHING.md`](docs/PUBLISHING.md) — JitPack, Maven, CI/release and current blockers.
- [`docs/USAGE_FA.md`](docs/USAGE_FA.md) — راهنمای کوتاه فارسی.
- Design records: `RESEARCH`, `REQUIREMENTS`, `ARCHITECTURE`, `DECISIONS`,
  `API_DESIGN`, `MODEL_DESIGN`, `AUDIO_PIPELINE`, `NATIVE_DESIGN`,
  `BUILD_DESIGN`, `SECURITY_AND_PRIVACY`, `SAMPLE_APP_DESIGN`, `TEST_PLAN`.

## License

Apache License 2.0 (`LICENSE`). Upstream engine/models are Apache-2.0; Silero VAD
is MIT; YODAS v3 training data is CC BY 3.0; FLEURS test clips are CC BY 4.0;
Vazirmatn (sample font) is OFL-1.1. See `NOTICE` and
`docs/SECURITY_AND_PRIVACY.md`.

## Limitations

- One language per native recognition session (upstream contract); switching
  languages starts a new native session while the live capture continues.
- No general code-switching; script variants are not inferred by TinyLID.
- Live pause/resume is not supported (stop and start a new session).
- Live AUTO buffers up to 32 s of pre-roll/overflow; slower downloads may drop
  the oldest buffered audio (bounded memory).
- `arm64-v8a` and `armeabi-v7a` are compiled and ELF-verified but not
  runtime-tested on physical devices in this environment (x86_64 emulator and
  host are runtime-verified).
- GitHub Actions were removed (account billing lock; not needed). JitPack
  resolution still returns 401; direct downloads are available in `releases/`.
  A GitHub Release object requires one manual/token action; see
  `docs/PUBLISHING.md` §4/§7.
