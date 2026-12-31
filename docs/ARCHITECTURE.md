# Architecture

## Modules and responsibilities

| Module | Responsibility |
| --- | --- |
| `library/` | **Engine-only Android wrapper** around the vendored TinyASR Rust engine: public API (`com.tinyasr.android`), JNI bridge, native worker, file/live pipelines, audio decoding/resampling, catalog metadata (static JSON), LID mapping, typed errors/events. **No HTTP, no downloads, no model storage, no network permission.** |
| `native/` | Rust crate `tinyasr-jni` (`libtinyasr.so`) with safe handle layer, panic-safe JNI exports (`jni 0.22`), Kaiser-sinc resampler, big-core affinity helper, and vendored upstream `third_party/tinyasr` (pinned commit). |
| `sample/` | Reference Android app: Material 3 Expressive UI, app-owned model repository/downloader/storage, preferences, localized English/Persian resources, and the **TinyASR Voice** system keyboard (`InputMethodService`). |
| `catalog/` | Source of truth `tinyasr-catalog.json` generated from upstream/Hugging Face; contains static language/metadata and SHA-256 checksums. |
| `tools/` | Reproducible catalog/fixture/coverage/build/release scripts. |
| `releases/` | Direct-download release artifacts (APK, universal AAR, JAR, SHA256SUMS), rebuilt locally without GitHub Actions. |

## Library packages (`com.tinyasr.android`)

| Package | Contents |
| --- | --- |
| `com.tinyasr.android` (public API) | `TinyAsr`, `TinyAsrConfig`, `ModelSource`/`ModelFiles`, `Language`, `TinyAsrCatalog` metadata types, `AsrEvent`, `PrepareProgress`, `TranscriptionResult`, `TinyAsrException`, extension functions. |
| `internal` | `EngineCoordinator` (owns native handles, locking, prepare/transcribe/live/switch/unload/close), `LivePipeline`/`LiveSessionImpl`, `FilePipeline`, `NativeWorker`, `NativeBridge`, `NativeEventParser`, `TextAssembler`, `LidDetection`/`LidMapping`, `FloatBuffer`, `Json`, `CatalogParser`, `LanguageResolver`. |
| `internal.audio` | Pure-Kotlin WAV decoder, `MediaExtractor`/`MediaCodec` decoder, `MicCapture`, audio source abstractions. |
| `internal.platform` | `AndroidEngine` factory (ABI/native loading, battery-saver mapping, dependency wiring). |

## Sample packages (`com.tinyasr.sample`)

| Package | Contents |
| --- | --- |
| `com.tinyasr.sample` | `MainActivity` (edge-to-edge, locale attach, intent handling, Android actions). |
| `ui` | `MainScreen`, `LanguageSheet`, `SettingsSheet`, shared neo-minimal Compose primitives (`SharedUi`), `Theme` (warm Claude/Anthropic palette, `MaterialTheme` used only as text/colour primitives, no Expressive components), `AppIcons`, `MainViewModel` (Android bridge), `AndroidUiStrings`, `AndroidClipboard`. |
| `presentation` | `MainController` (pure Kotlin MVVM/UDF state machine: prepare, live/file transcription, settings, language/theme, copy/clear; injected boundaries) and `MainUiState` / `MainActions`. |
| `domain` | `RecognitionSettings` (maps UI presets to real library `ListeningOptions`/`TranscribeOptions`/`Threading`), `Transcript` pure helpers, `AppPreferences` / `ClipboardWriter` / `UiStrings` / `AsrEngine` boundaries, `ModelRepository` contract and errors. |
| `data.model` | `DefaultModelRepository` (app-owned resolution/download/storage/bundled-asset install/checksum verification), `Downloader`, `ModelStore`, `ModelInstaller`, `Hashing`, `RepositoryModelSource` adapter for the library's `ModelSource`. |
| `data.prefs` | SharedPreferences-backed `AppPrefs` and `withAppLocale` context helper. |
| `ime` | `VoiceImeService` (`InputMethodService` hosting an `AbstractComposeView` with lifecycle/saved-state/ViewModelStore owners), `VoiceImePanel` (full Compose neo-minimal Gboard-style UI: QWERTY/Persian/numbers/symbols, shift, backspace, space, enter, mic key, language picker for all catalog languages, Copy/Clear/status — no brand or duplicated transcript preview), `VoiceImeController` (pure Kotlin, testable), `ImeStrings`/`AndroidImeStrings`. |

## Dependency direction and patterns

- **Library never depends on the app**: the app implements `com.tinyasr.android.ModelSource` and returns local `ModelFiles`; bundled AAR models are simply assets merged into the app, installed offline by `DefaultModelRepository`.
- **MVVM + unidirectional data flow** in the sample: `MainScreen` renders `MainUiState` and sends `MainActions`; `MainController` is pure Kotlin and depends only on domain boundaries (`ModelRepository`, `AsrEngine`, `AppPreferences`, `ClipboardWriter`, `UiStrings`), so controller logic is unit-tested with fakes. `MainViewModel` wires Android implementations.
- **Repository pattern** for models: `ModelRepository` contract in `domain`, implementation in `data.model`; downloading, resume, checksum verification, atomic install, bundled assets, cleanup and cache size all live there (never in the library).
- **Strategy/mapping**: `RecognitionSettings` translates Fast/Balanced/Accurate, beam, low-CPU, paragraphing and threads into per-call library options; changing settings does not recreate/re-prepare the engine (except thread count, rebuilt lazily).
- **Provider/adapter patterns**: `RepositoryModelSource` adapts app repository to library `ModelSource`; `TinyAsrEngineAdapter` adapts `TinyAsr` to the app's `AsrEngine` boundary; `AndroidUiStrings`/`AndroidImeStrings` adapt resources to string interfaces.
- **IME architecture**: `VoiceImeService` is thin and publishes lifecycle owners on the IME window root so Compose can render; `VoiceImePanel` is stateless Compose driven by `VoiceImeState` and `ImePanelActions`; `VoiceImeController` owns voice-typing state/events, persists the voice language via `AppPreferences`, and commits composing text through the `ImeInput` boundary; typed letters go through `commitText`; one warm Fast-preset engine is reused across sessions. The top strip has no brand text and no preview box — dictated text appears only in the focused input field.
- **Neo-minimal Compose UI**: the sample app avoids Material 3 Expressive chrome; buttons, switches, segmented tabs, dialogs and bottom-sheet content are custom Compose foundation components with hairline separators, modest radii and the warm paper/ink/terracotta palette. The keyboard uses the same theme so app and IME feel consistent.

## What is UDF (Unidirectional Data Flow)? (simple explanation)

UDF is a one-way loop between state and events:

1. **State flows down**: a single immutable snapshot (`MainUiState`) is passed from the controller/ViewModel to Compose; the UI only renders that snapshot.
2. **Events flow up**: the UI never mutates state directly; it sends user intents (`MainActions`: Record, Copy, Clear, SelectLanguage, …) up to the controller.
3. **The controller is the single source of truth**: it handles the event (validates, calls the repository/engine, launches coroutines) and updates a `StateFlow<MainUiState>`.
4. Compose collects the new state and recomposes only what changed.

Example with the sample keyboard: tapping a letter calls `ImePanelActions.onKey("q")` → `VoiceImeController.type("q")` → `ImeInput.commitText("q")` into the focused field; the keyboard UI does not own or edit a text buffer. Tapping the mic sends `onMic` → controller updates `VoiceImeState.listening/status` → Compose re-renders the mic/status from the new state. Benefits: predictable state, no UI/view-model sync bugs, and easy testing with fakes because the controller is plain Kotlin (see `MainControllerTest` and `VoiceImeControllerTest`).

## Threading and lifecycle

- Native calls run on a single dedicated `NativeWorker`; coroutine operations serialize through `opLock`/`loadLock`; live/file/prepare are mutually exclusive (`Busy`); `close()` cancels jobs and frees native handles off the caller thread when needed.
- Sample controller owns jobs in `viewModelScope`; `MainViewModel.onCleared()` calls `MainController.dispose()`. IME service owns its own `SupervisorJob` scope and disposes on `onDestroy`.
