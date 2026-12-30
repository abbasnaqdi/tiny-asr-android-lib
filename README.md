# TinyASR Android

On-device multilingual speech recognition for Android, powered by the official
[TinyASR](https://github.com/dkaraush/tinyasr) engine (pinned revision
`c2e03f2`). One small Gradle dependency, no Rust or NDK on the consumer side, no
network calls except pinned model downloads, and no audio or transcript ever
leaving the device.

- **100% on-device**: streaming ASR, VAD, spoken language identification
  (TinyLID), paragraphing, resampling and audio decoding all run locally.
- **Complete verified catalog**: 38 runtime model packs covering **100 language
  and script variants / 73 base languages**, generated from the model files
  themselves — including 12 Arabic variants, `zh-Hans`/`zh-Hant`, Japanese
  Hiragana/Katakana, Serbian Cyrillic/Latin, Uzbek Latin/Cyrillic/mixed,
  Kurdish Kurmanji/Sorani and Norwegian Bokmål/Nynorsk.
- **Adaptive language switching**: `asr.switchLanguage(...)` (engine-wide) and `session.switchLanguage(...)`
  (mid-live-session; flushes the current sentence, swaps the model, keeps capturing, emits
  `AsrEvent.LanguageChanged`). `TinyAsr.unload()` frees native models between uses.
- **Smart model resolution**: installed models are preferred automatically; if several installed packs
  match a language the library throws `TinyAsrException.AmbiguousModel` listing candidates (or use
  `AmbiguityPolicy.PreferDefault` / `packId`); `ModelManager.resolve(language)` reports
  `Ready / Bundled / NeedsDownload / Ambiguous / Unsupported / Auto` before loading.
- **Battery-aware**: `PowerMode.Automatic/Balanced/LowPower` (Android battery saver automatically
  selects LowPower: single worker thread, low-CPU live decoding, greedy default beam); no wake locks,
  no polling, worker sleeps when idle.
- **Automatic language identification**: real TinyLID (78 languages + `other`,
  VAD-filtered); LID-only languages (`ca`, `ne`, `sw`, `tl`) return an explicit
  typed error instead of a silent wrong guess.
- **Live microphone streaming**: partial text, committed words, end-of-turn
  diagnostics, automatic model preparation, bounded buffers and clean
  cancellation.
- **Audio files**: WAV (pure Kotlin) plus AAC/M4A, MP3, Opus/OGG, FLAC, Vorbis,
  AMR through Android `MediaExtractor`/`MediaCodec`; no FFmpeg dependency.
  Long recordings use a bounded native sliding window (~2–3 MiB) and chunked decoding; the returned
  word/segment lists and transcript text still grow with transcript length.

## Distribution artifacts & one-command build

`./build.sh` builds everything cleanly and writes versioned AARs to `dist/<version>/`:

```bash
./build.sh                       # catalog check, native builds, tests, release AAR, dist variants
./build.sh --skip-tests          # faster; skips JVM/Rust tests
./build.sh --version 1.0.1       # custom version
```

Outputs (sizes measured; full table in [`docs/ARTIFACT_SIZES.md`](docs/ARTIFACT_SIZES.md)):

| Artifact | ABIs | Bundled models | Size |
| --- | --- | --- | --- |
| `tinyasr-android-1.0.0.aar` (universal, model-free) | all 3 | — | 2.38 MB |
| `tinyasr-android-1.0.0-arm64-v8a.aar` | arm64-v8a | — | 1.07 MB |
| `tinyasr-android-1.0.0-armeabi-v7a.aar` | armeabi-v7a | — | 0.98 MB |
| `tinyasr-android-1.0.0-x86_64.aar` | x86_64 | — | 1.21 MB |
| `tinyasr-android-1.0.0-fa.aar` | all 3 | Persian (`fa`+VAD+tinypar) | 40.85 MB |
| `tinyasr-android-1.0.0-en.aar` | all 3 | English (`en-ru-uk`+VAD+tinypar) | 38.43 MB |
| `tinyasr-android-1.0.0-auto-en-fa.aar` | all 3 | Auto EN/FA (`fa`+`en-ru-uk`+TinyLID+VAD+tinypar) | 78.13 MB |

Native sizes: upstream `libtinyasr.a` 22.2–27.3 MB per target; our `libtinyasr.so` per ABI
1.11–1.92 MB unstripped (0.86–1.70 MB stripped inside the AAR, 4.60 MB / 3.80 MB combined across 3
ABIs). `dist/` also contains `SHA256SUMS`. Bundled AARs were verified offline on the Android 14
emulator in a fresh model directory; the universal AAR was verified through `consumer-test`.
- **Proper model manager**: lazy per-language downloads from an immutable
  Hugging Face revision, SHA-256 (+ decompressed SHA-256) verification, atomic
  install, resume, concurrent download deduplication, offline mode, manual
  import and cache clearing.
- **Modern Kotlin API**: suspend functions, `Flow<AsrEvent>`, typed errors,
  extensible `Language` value class, predictable `Closeable` lifecycle.
- **ABIs**: `arm64-v8a`, `armeabi-v7a`, `x86_64` prebuilt into the AAR.
- **Minimum Android**: API 26 (Android 8.0); compiled/targeted at API 37.

| Empty (light) | Persian result (RTL) | Language sheet (dark) | Settings |
| --- | --- | --- | --- |
| ![empty](docs/screenshots/01_empty_light.png) | ![fa](docs/screenshots/06_persian_result_light.png) | ![lang](docs/screenshots/02_language_sheet_light.png) | ![settings](docs/screenshots/04_settings_light.png) |

## Installation

> **Publication status:** the code is pushed to `git@github.com:abbasnaqdi/tiny-asr-android-lib.git`
> (main + tag `1.0.0`; the repository uses Git's SHA-256 object format, so the local repo was converted
> accordingly). The repository is currently **private** (unauthenticated GitHub API returns 404 and
> JitPack returns 401 "Repo not found or no token provided"), so **JitPack resolution is not yet verified**.
> The locally verified path is `publishToMavenLocal` + the independent `consumer-test` project. Once the
> repository is public (or a JitPack token is configured), JitPack will build the tag using the committed
> `jitpack.yml`; check `docs/PUBLISHING.md` §7 for exact steps/coordinates.

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
}

// app/build.gradle.kts
dependencies {
    implementation("com.github.abbasnaqdi:tinyasr-android:1.0.0")
}
```

Requirements for consumers:

- `minSdk >= 26`
- `kotlinx-coroutines-core` is brought transitively (`api`).
- Add `<uses-permission android:name="android.permission.INTERNET" />` only if
  the app downloads models at runtime; add `RECORD_AUDIO` for live listening.
  The library itself declares no permissions and never requests them.
- With AGP 9 built-in Kotlin, the library was compiled with Kotlin 2.5 metadata;
  consumers using AGP 9.5's default Kotlin need `org.jetbrains.kotlin.android`
  version `2.5.0` on the build classpath (or newer). Newer AGP/Kotlin toolchains
  are compatible.

Local Maven publishing for development: `./gradlew :library:publishToMavenLocal`
(see `docs/PUBLISHING.md`).

## Quick start

### Idiomatic Kotlin DSL

```kotlin
val asr = TinyAsr.create(context, Language.PERSIAN) {
    recognition { beam = 4; paragraphing = true }
    models {
        directory = File(context.filesDir, "models")   // optional
        offline = false                                // or online = true
        baseUrl = null                                 // optional mirror
        model("fa", File("/path/to/fa.tzf"))           // optional local model file (raw or official .gz)
    }
    hints { title = "Family chat"; phrase("TinyASR") }
    live { lowCpu = false; threads = Threading.Auto; audio { chunkMillis = 20 } }
}
```

### Transcribe an audio file with automatic language detection

```kotlin
val asr = TinyAsr.create(context, Language.AUTO)
asr.prepare { progress -> /* download progress */ }
val result = asr.transcribe(audioUri)
// or: asr.transcribe(audioUri { language = ... }? use asr.transcribe(audioUri, Language.PERSIAN))
println("${result.language.displayName}: ${result.text}")
asr.close()
```

### Adaptive switching, model resolution and battery

```kotlin
// switch language at runtime (engine-wide, or mid-live-session while audio keeps being captured)
val info: LanguageInfo? = asr.switchLanguage(Language.ENGLISH)       // prepares/downloads if needed
val live = asr.startListening()
live.events.collect { e -> if (e is AsrEvent.LanguageChanged) showLanguage(e.language) }
live.switchLanguage(Language.PERSIAN)                                // flushes old sentence, switches model
asr.unload()                                                         // free native models between uses

// preflight: what will happen for a language?
when (val r = asr.modelManager.resolve(Language.ENGLISH)) {
    is ModelResolution.Ready -> use(r.installed, r.pack)
    is ModelResolution.Bundled -> prepare()        // installs from assets offline
    is ModelResolution.NeedsDownload -> showSize(r.gzipBytes)
    is ModelResolution.Ambiguous -> pick(r.installed)   // or config packId / AmbiguityPolicy.PreferDefault
    is ModelResolution.Unsupported -> showUnsupported()
    is ModelResolution.Auto -> ensureLid(r)
}
```

Battery: `PowerMode.Automatic` (default) maps to `LowPower` when Android battery saver is on
(single worker thread, low-CPU live re-decoding, greedy default beam); `Balanced` and `LowPower` can
be set explicitly via config/DSL. There are no wake locks, timers or polling; the native worker
block-parks on its queue when idle.

### Supply models yourself (path, URL, bundled assets)

```kotlin
// 1. Load directly from local runtime files (no copy/network)
val asr = TinyAsr.create(context, Language.PERSIAN) {
    models {
        offline = true
        model("fa", File("/sdcard/Download/fa.tzf"))
        model("vad", File("/sdcard/Download/silero_vad.onnx"))
        // or infer ids from catalog names: model(File("tinypar.tpar"))
    }
}

// 2. Download one asset from your own URL (SHA-256 checked against the catalog)
val installed = asr.modelManager.installFromUrl("fa", "https://mirror.example/fa.tzf.gz") { p -> }

// 3. Install from a downloaded file/stream/assets
asr.modelManager.installFromFile("fa", File("/sdcard/Download/fa.tzf.gz"))
asr.modelManager.installFromAssets("models/fa.tzf.gz")

// 4. Bundled AARs: if a flavor AAR ships assets/models/<file>.gz, prepare() installs it
//    automatically offline (no network) before looking at the network. See "Distribution artifacts".
```

### Explicit language (Persian, English, or any catalog language)

```kotlin
val asr = TinyAsr.create(context) { language = Language.PERSIAN }
asr.prepare()
val result = asr.transcribe(audioUri)
println(result.text) // e.g. «این سند بر اساس ...»
```

```kotlin
val asr = TinyAsr.create(context) { language = Language.ENGLISH }
// or any of the 94 catalog codes (100 pack-language entries), dynamically:
val code = Language.catalog().first { it.baseCode == "uz" && it.script == "Cyrl" }.code
val asr2 = TinyAsr.create(context) { language = Language.of(code) }
```

### Live microphone transcription

```kotlin
val asr = TinyAsr.create(context) { language = Language.AUTO }
val session = asr.startListening()
session.events.collect { event ->
    when (event) {
        is AsrEvent.Partial -> renderPartial(event.text)
        is AsrEvent.Commit -> renderCommitted(event.text)
        is AsrEvent.Replace -> renderCommitted(event.text)
        is AsrEvent.LanguageDetected -> showLanguage(event.language)
        is AsrEvent.ModelPreparing -> showPreparation(event.progress)
        is AsrEvent.Completed -> showFinal(event.result.text)
        is AsrEvent.Error -> showError(event.error)
        else -> Unit
    }
}
// later: session.stop()  (graceful; emits Completed)  or  session.cancel()
```

The app requests `RECORD_AUDIO` itself (the sample uses
`ActivityResultContracts.RequestPermission`); `startListening` throws
`TinyAsrException.PermissionRequired` if the permission is missing.

### Advanced configuration

```kotlin
val config = TinyAsrConfig(
    language = Language.AUTO,
    packId = null,                  // force a specific pack (e.g. "en-fa")
    beamWidth = 0,                  // 0 = upstream default (4), 1 = greedy
    lowCpuMode = false,             // lighter live re-decoding
    paragraphing = true,            // tinypar line/paragraph breaks for long text
    threads = Threading.Auto,       // pin worker to big cores; or Fixed(n)
    modelDirectory = null,          // default: filesDir/models
    downloadBaseUrl = null,         // mirror override (HTTPS; loopback HTTP for tests)
    contextHints = ContextHints(title = "Family chat", phrases = listOf("TinyASR")),
    networkAllowed = true,          // false = offline only
    audioConfig = AudioConfig(sampleRate = 16_000, chunkMillis = 20),
)
val asr = TinyAsr.create(context, config)
```

Per-call overrides: `TranscribeOptions(language, beamWidth, contextHints,
paragraphing)` and `ListeningOptions(...)`.

### Model management

```kotlin
val manager = asr.modelManager
println(manager.catalog.languages)          // 94 canonical entries with display/native names
manager.ensurePack("fa") { progress -> }    // download + verify + install
val installed = manager.installed("fa")
manager.delete("fa")
manager.clearAll()
```

Manual/offline installation: put the official `.gz` files in app assets (e.g.
`assets/models/fa.tzf.gz`) and call
`manager.installFromAssets("models/fa.tzf.gz")`, or use
`installFromFile`/`installFromStream`. Bundling is opt-in; the AAR ships no
models.

## Audio formats

- **WAV**: PCM 8/16/24/32-bit, IEEE float 32/64-bit, `WAVE_FORMAT_EXTENSIBLE`,
  1–16 channels downmixed to mono; decoded by a dependency-free Kotlin decoder
  (works on JVM tests too).
- **Compressed formats**: whatever the device's `MediaExtractor`/`MediaCodec`
  supports (verified on the Android 14 x86_64 emulator: AAC `.m4a`, MP3, Opus
  `.ogg` including 48 kHz decoder output resampled natively, FLAC).
- Any input sample rate 4–192 kHz is resampled to 16 kHz mono float by the Rust
  windowed-sinc streaming resampler; 16 kHz is a bit-exact passthrough.

## Model storage and memory

- Only the selected language's pack + required shared assets are downloaded:
  explicit Persian = `fa.tzf.gz` (34.2 MiB) + `silero_vad.onnx.gz` (1.85 MiB) +
  `tinypar.tpar.gz` (0.68 MiB) = **38,467,377 bytes ≈ 36.7 MiB download / 43,127,654 bytes ≈ 43.13 MB
  (41.13 MiB) installed**.
  `Language.AUTO` additionally needs `tinylid.bin.gz` (3.70 MiB).
- All 38 packs total ≈ 1.35 GB gzip / 1.56 GB installed; never downloaded
  eagerly.
- Measured on the Android 14 x86_64 emulator after Persian inference in the
  sample app: **143.6 MB total PSS / 233.5 MB RSS** (native heap ≈ 75 MB) with
  the `fa` pack + TinyLID + VAD + tinypar loaded.
- Host x86_64 (4 threads): model load (fa + vad + tinypar) **≈ 173 ms**; 10 s
  Persian file transcription **≈ 195 ms (~51× realtime)**; LID load ≈ 26 ms.
  Public-API device test (prepare fa, transcribe 10 s, prepare auto, LID +
  transcribe 10 s English) completes in **1.8 s** on the emulator.

## Error handling

All failures are typed subclasses of `TinyAsrException` with a stable `code`
(`NativeLoad`, `UnsupportedAbi`, `UnsupportedLanguage`,
`UnsupportedDetectedLanguage`, `NoSpeechDetected`, `ModelMissing`,
`ModelDownload`, `CorruptAsset`, `ModelIncompatible`, `AudioDecode`,
`InvalidInput`, `PermissionRequired`, `InsufficientStorage`, `Inference`,
`EngineClosed`, `Busy`). Cancellation propagates as
`kotlinx.coroutines.CancellationException`.

## Manual build (maintainers)

Full, verified instructions are in [`docs/BUILDING.md`](docs/BUILDING.md). Short
version:

```bash
# 1. Build native .so for all Android ABIs (NDK r28c, rustup targets) + ELF checks
tools/build-all-abis.sh
# 2. Build/test the library (host JNI integration tests use a host .so)
./gradlew :library:testDebugUnitTest :library:assembleRelease
tools/verify-aar.sh
# 3. Instrumented tests on an emulator/device (pushes model fixtures)
tools/run-instrumented-tests.sh
# 4. Sample app
./gradlew :sample:installDebug
```

The repository vendors the upstream engine source at
`native/third_party/tinyasr/` so builds are reproducible without fetching
upstream; the Rust wrapper lives in `native/`. Prebuilt `.so` files under
`library/src/main/jniLibs/` are what JitPack packages (JitPack needs neither
Rust nor NDK).

## Documentation

- [`docs/HOW_IT_WORKS.md`](docs/HOW_IT_WORKS.md) — deep technical explanation of
  the upstream engine and this Android integration.
- [`docs/BUILDING.md`](docs/BUILDING.md) — complete manual build instructions.
- [`docs/API.md`](docs/API.md) — public API reference and examples.
- [`docs/LANGUAGES.md`](docs/LANGUAGES.md) — complete verified language catalog.
- [`docs/MODELS.md`](docs/MODELS.md) — model sizes, hashes, hosting, memory.
- [`docs/TESTING.md`](docs/TESTING.md) — test suites, TDD records, results and
  measured coverage.
- [`docs/PUBLISHING.md`](docs/PUBLISHING.md) — JitPack, Maven, CI and releases.
- [`docs/ARTIFACT_SIZES.md`](docs/ARTIFACT_SIZES.md) — measured binary and AAR sizes.
- [`docs/USAGE_FA.md`](docs/USAGE_FA.md) — quick usage guide (Persian).
- Design/research: `docs/RESEARCH.md`, `docs/REQUIREMENTS.md`,
  `docs/ARCHITECTURE.md`, `docs/DECISIONS.md`, `docs/API_DESIGN.md`,
  `docs/MODEL_DESIGN.md`, `docs/AUDIO_PIPELINE.md`, `docs/NATIVE_DESIGN.md`,
  `docs/BUILD_DESIGN.md`, `docs/SECURITY_AND_PRIVACY.md`,
  `docs/SAMPLE_APP_DESIGN.md`, `docs/TEST_PLAN.md`,
  `docs/COVERAGE_STRATEGY.md`.

## Verified status summary

- **Verified**: native builds for arm64-v8a/armeabi-v7a/x86_64 (ELF verified);
  host and x86_64 Android 14 emulator runtime inference; Persian, English,
  Japanese, Chinese (Hans & Hant), German, Arabic, Hindi real FLEURS clips;
  LID correct for all 7 tested languages; MediaCodec AAC/MP3/Opus/FLAC + mic
  capture; sample UI light/dark/LTR/RTL screenshots and 21 instrumented UI/VM
  tests; clean external consumer project resolving the AAR from local Maven and
  running inference; direct `modelFiles` DSL and offline bundled `-fa` AAR verified in a fresh
  model directory on the emulator; 70 library JVM tests + 15 Rust unit + 4 Rust model tests.
- **Not runtime-verified**: `arm64-v8a` and `armeabi-v7a` on physical ARM
  hardware (no device available; compiled and ELF-verified only).
- **Pushed**: `github.com/abbasnaqdi/tiny-asr-android-lib` (private, SHA-256 Git repository, `main` + tag `1.0.0`).
- **Not externally verified**: JitPack resolution (repo currently private → JitPack 401) and GitHub
  Actions remote runs (see `docs/PUBLISHING.md` §7).
- **Coverage**: see `docs/TESTING.md` — Kotlin library **90.21% line / 72.55% branch**
  (unit + instrumented merged, JaCoCo; 82.63% instruction, 82.91% method), sample app
  **86.30% line / 61.38% branch** (86.78% instruction, 86.30% method), Rust wrapper
  **90.70% line / 91.34% function / 88.08% region** (llvm-cov, unit + real-model +
  host JNI tests). The required 100% line/branch/function target is **not yet met**;
  remaining gaps are listed in `docs/TESTING.md`.

## Licensing

Apache License 2.0 (`LICENSE`). The pinned upstream engine and models are
Apache-2.0; Silero VAD is MIT; YODAS v3 training data is CC BY 3.0; FLEURS test
clips are CC BY 4.0; Vazirmatn font (sample) is OFL-1.1. See `NOTICE` and
`docs/SECURITY_AND_PRIVACY.md`.

## Limitations

- One language per recognition session/file (upstream contract). Code-switching
  is limited to what individual packs support; no general code-switching.
- Script variants are not distinguished by TinyLID (`zh` → `zh-Hans`,
  `uz` → `uz-Latn`, `sr` → Cyrillic); select variants explicitly.
- LID-only languages `ca`, `ne`, `sw`, `tl` have no ASR model and return
  `UnsupportedDetectedLanguage`.
- Live pause/resume is not supported (upstream streaming state cannot be
  suspended); start a new session instead.
- The first seconds of live `AUTO` speech are buffered (bounded pre-roll, ≤32 s)
  until a confident language prediction and model load complete. If model loading takes longer than
  the 32 s overflow window, the oldest buffered audio is dropped (documented in `docs/AUDIO_PIPELINE.md`).
- Device codec support determines which compressed audio formats work.
- ARM ABI runtime inference is unverified in this environment.
- JitPack resolution depends on the remote build service; see
  `docs/PUBLISHING.md` for the verified status.
