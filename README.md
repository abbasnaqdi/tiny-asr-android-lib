# TinyASR Android

On-device multilingual speech recognition for Android, wrapping the official
[TinyASR](https://github.com/dkaraush/tinyasr) engine (`c2e03f2`) without Rust/NDK on the app side.
No cloud service; audio and transcripts stay on the device.

- **Library = engine wrapper only.** `library/` exposes a small `TinyAsr` API with `ModelSource`/`ModelFiles`.
  It contains **no downloader, no model storage, no network permission**.
- **Sample app owns models + UI + keyboard.** `sample/` resolves/downloads/verifies/stores models, provides the
  neo-minimal warm Claude/Anthropic-palette Compose UI (English/Persian), and ships **TinyASR Voice**, a full
  Gboard-style Compose system keyboard (typing + offline voice typing).
- **Full verified catalog:** 38 model packs, 100 language/script entries, 94 canonical codes, 73 base languages
  (TinyLID detects 78 languages + `other`).
- **Accuracy/speed presets:** Fast (beam 1 + low CPU), Balanced (beam 4), Accurate (beam 8); Plus per-call
  beam/low-CPU/paragraphing options and battery-aware `PowerMode`.
- **Audio:** WAV decoder in Kotlin; AAC/M4A, MP3, Opus/OGG, FLAC, Vorbis, AMR via `MediaExtractor`/`MediaCodec`;
  native Kaiser-sinc resampler; bounded memory streaming/file pipelines.
- **ABIs:** prebuilt `arm64-v8a`, `armeabi-v7a` (NEON), `x86_64`; minSdk 26, target/compileSdk 37.1.

| Empty (warm light) | Persian result (RTL) | Language sheet (EN/FA pinned) | Settings |
| --- | --- | --- | --- |
| ![empty](docs/screenshots/01_empty_light.png) | ![fa](docs/screenshots/06_persian_result_light.png) | ![lang](docs/screenshots/02_language_sheet_light.png) | ![settings](docs/screenshots/04_settings_light.png) |
| ![dark](docs/screenshots/05_empty_dark.png) | ![fa ui](docs/screenshots/10_persian_ui_light.png) | ![fa settings](docs/screenshots/11_persian_settings_light.png) | ![keyboard](docs/screenshots/12_voice_keyboard_light.png) |
| Dark theme + toggle | Persian interface (RTL) | Persian settings | Full Compose TinyASR Voice keyboard |

## Direct downloads (v1.3.0, no GitHub Actions needed)

Committed under [`releases/`](releases/README.md); raw base URL:
`https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/`

| File | Size | Description |
| --- | --- | --- |
| [`tinyasr-sample-1.3.0.apk`](https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/tinyasr-sample-1.3.0.apk) | 14.0 MB | Installable sample APK (debug-key signed; models downloaded in-app) |
| [`tinyasr-android-1.3.0.aar`](https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/tinyasr-android-1.3.0.aar) | 2.44 MB | Universal engine AAR (all 3 ABIs + static metadata) |
| [`tinyasr-android-1.3.0.jar`](https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/tinyasr-android-1.3.0.jar) | 356 KB | Classes + catalog resource (`classes.jar` extracted from AAR) |
| [`SHA256SUMS`](https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/SHA256SUMS) | — | Checksums (`sha256sum -c` passes) |

GitHub Actions were removed (account billing lock; no Actions/payment used). A GitHub Release object can be
created manually via the web UI or with `GH_TOKEN=... tools/publish_github_release.sh 1.3.0 v1.3.0` (free
fine-grained PAT). JitPack still returns 401 for this public repo; use the direct files or local Maven.

## Quick start (library)

```kotlin
// 1) Implement ModelSource with already-local files (download/storage belongs to your app).
val source = object : ModelSource {
    override suspend fun resolve(language: Language): ModelFiles? {
        val dir = File(context.filesDir, "models")
        if (language == Language.AUTO) return ModelFiles(
            packId = "tinylid",
            vad = File(dir, "silero_vad.onnx"),
            detector = File(dir, "tinylid.bin"),
        )
        val info = loadTinyAsrCatalog().findLanguage(language.code) ?: return null
        val pack = loadTinyAsrCatalog().pack(info.packId)
        return ModelFiles(
            packId = pack.id,
            asr = File(dir, pack.file),
            vad = File(dir, "silero_vad.onnx"),
            paragraph = File(dir, "tinypar.tpar").takeIf { it.isFile },
        )
    }
}

// 2) Create and use the engine.
val asr = TinyAsr.create(
    context,
    TinyAsrConfig(
        language = Language.PERSIAN,        // or Language.AUTO
        modelSource = source,
        recognitionMode = RecognitionMode.Balanced, // Fast / Balanced / Accurate
        paragraphing = true,
    ),
)
asr.prepare { /* Loading / Ready */ }
val result = asr.transcribe(audioUri)       // or File / InputStream
println("${result.language.displayName}: ${result.text}")
asr.close()
```

Live microphone, language switching, unload, and copy:
`asr.startListening()`, `session.events.collect { … }`, `asr.switchLanguage(Language.ENGLISH)`,
`session.switchLanguage(Language.PERSIAN)`, `asr.unload()`. See [`docs/API.md`](docs/API.md).

## Models & where the sample downloads them

The **sample app** (`com.tinyasr.sample.data.model.DefaultModelRepository`) downloads from the pinned
Hugging Face revision and stores files in `context.filesDir/models` with SHA-256 verification (gzip + raw),
atomic install, resume and bundled-asset support. The library does none of this.

Base URL:
`https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/`

| Asset | File | Link |
| --- | --- | --- |
| Persian (`fa`) | `fa.tzf.gz` | [download](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/fa.tzf.gz) |
| English (`en-ru-uk`) | `en-ru-uk.tzf.gz` | [download](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/en-ru-uk.tzf.gz) |
| VAD | `silero_vad.onnx.gz` | [download](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/silero_vad.onnx.gz) |
| TinyLID | `tinylid.bin.gz` | [download](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/tinylid.bin.gz) |
| tinypar | `tinypar.tpar.gz` | [download](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/tinypar.tpar.gz) |

Full table of all 38 packs with direct links and SHA-256 details: [`docs/MODELS.md`](docs/MODELS.md).

## Architecture & patterns

```
library/  engine-only Android wrapper (com.tinyasr.android)
  public API: TinyAsr, TinyAsrConfig, ModelSource/ModelFiles, Language, catalog metadata, events, results, errors
  internal:   EngineCoordinator, FilePipeline/LivePipeline, NativeWorker/JNI bridge, audio decoders/resampler
sample/   reference app (com.tinyasr.sample)
  ui/           Compose screens, Material 3 Expressive warm theme, MainViewModel, Android adapters
  presentation/ MainController (pure MVVM/UDF state machine), MainUiState/MainActions
  domain/       RecognitionSettings mapping, Transcript helpers, boundaries (AsrEngine, ModelRepository,
                AppPreferences, ClipboardWriter, UiStrings), model repository contract/errors
  data.model/   DefaultModelRepository, Downloader, ModelStore, ModelInstaller, Hashing, RepositoryModelSource
  data.prefs/   AppPrefs, locale context helper
  ime/          VoiceImeService, VoiceImeController (pure), VoiceImeView (classic Views), AndroidImeStrings
native/   Rust crate tinyasr-jni + vendored tinyasr engine (pinned)
catalog/  generated static metadata (packs, components, LID mapping, checksums)
releases/ APK, universal AAR, JAR, SHA256SUMS (direct downloads)
tools/    catalog/fixtures/tests/coverage/build/release scripts
```

- **Library never depends on the app**: app implements `ModelSource`; bundled AAR models are assets installed
  offline by the sample repository.
- **MVVM + UDF**: `MainController` depends only on domain boundaries and is unit-tested with fakes; `MainViewModel`
  wires Android implementations; composables are thin renderers.
- **Repository pattern**: downloads/storage/checksums/bundled assets live in `data.model`.
- **Strategy mapping**: `RecognitionSettings` maps Fast/Balanced/Accurate/beam/low-CPU/paragraphing/threads to real
  library calls without recreating the engine on every toggle.
- **Provider/adapter**: `RepositoryModelSource` → library `ModelSource`; `TinyAsrEngineAdapter` → app `AsrEngine`.
- Full package/threading/lifecycle details: [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md).

## Sample app & voice keyboard

- **Neo-minimal Compose UI** using Claude/Anthropic-inspired warm paper/ink/terracotta colors: flat hairline
  separators, minimal ghost actions, modest radii, tailored typography, no Material Expressive chrome. Light/dark
  toggle beside Settings, English/Persian UI (default English, persisted, RTL), pinned EN/FA languages,
  Copy/Share/Clear (Copy/Share work while recording too), Open-audio hint, per-setting recommendations + info
  dialogs, default best settings. The entire UI is Jetpack Compose.
- **TinyASR Voice keyboard** (`InputMethodService`, `com.tinyasr.sample/.ime.VoiceImeService`, fully Compose
  `VoiceImePanel`):
  1. Open the sample app → Settings → **Voice typing keyboard** → **Enable keyboard**.
  2. Tap **Choose keyboard** (or the keyboard switcher in any text field) and pick **TinyASR Voice**.
  3. Full Gboard-like layouts: English QWERTY with Shift, Persian layout, numbers/symbols pages, Backspace,
     Space, Enter, Hide, and a prominent mic key. The compact top strip has status, **voice-language picker for
     all 94 catalog languages + Auto** (persisted), Copy and Clear — **no brand text and no duplicated transcript
     preview**: dictated text goes only into the focused input field via `InputConnection` composing text.
  Microphone permission is granted once in the TinyASR app; models are shared from `filesDir/models`.
  Performance: one warm engine reused between sessions, Fast preset (greedy beam 1 + low-CPU), event-driven
  text updates, minimal recomposition; manual on-device checks confirmed typing and voice listening work.
  Translation is intentionally out of scope for now (needs additional translation models).

## Build, test, coverage

```bash
export PATH="$HOME/.cargo/bin:$PATH"
./build.sh --version 1.3.0                 # native verify (unless skipped), tests, AAR, dist variants, sizes doc
./gradlew :sample:assembleRelease          # sample APK
tools/stage_release_assets.sh 1.3.0        # stage releases/ (APK, universal AAR, JAR, SHA256SUMS)
TASKS=":library:connectedDebugAndroidTest :sample:connectedDebugAndroidTest" tools/run-instrumented-tests.sh
```

- Tests (all passing locally): **45** library JVM, **7** library instrumented, **43** sample JVM (controllers,
  repository/downloads/bundled assets, recognition settings, IME controller, JSON, transcript), **35** sample
  instrumented (Compose UI, ViewModel, strings, IME view/registration, app language/theme), **19** Rust tests
  (15 unit + 4 real-model).
- Coverage measured (unit + instrumentation merged, JaCoCo 0.8.16): library **89.24% line / 68.63% branch /
  85.76% method / 80.81% instruction**; sample **91.86% line / 74.28% branch / 87.10% method / 90.77%
  instruction**; Rust wrapper **91.64% line / 91.78% function / 86.82% region**. **The 100% coverage target is
  not yet met**; gaps are documented in [`docs/TESTING.md`](docs/TESTING.md) and regression floors in
  `tools/coverage-policy.json` pass. No files are excluded.
- Release APK 1.2.0 verified on the API 34 x86_64 emulator (launch, theme toggle, Persian transcription, Copy,
  IME enabled/selected, voice-typing flow). ARM ABIs are compiled and ELF-verified but not run on physical ARM
  hardware here.

## Docs & license

[`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) · [`docs/API.md`](docs/API.md) · [`docs/BUILDING.md`](docs/BUILDING.md) ·
[`docs/MODELS.md`](docs/MODELS.md) · [`docs/LANGUAGES.md`](docs/LANGUAGES.md) · [`docs/TESTING.md`](docs/TESTING.md) ·
[`docs/VERIFICATION.md`](docs/VERIFICATION.md) · [`docs/PUBLISHING.md`](docs/PUBLISHING.md) ·
[`docs/ARTIFACT_SIZES.md`](docs/ARTIFACT_SIZES.md) · [`docs/USAGE_FA.md`](docs/USAGE_FA.md).

Apache License 2.0 (`LICENSE`). Upstream engine/models Apache-2.0; Silero VAD MIT; YODAS v3 CC BY 3.0;
FLEURS test clips CC BY 4.0; Vazirmatn OFL-1.1. See `NOTICE`.
