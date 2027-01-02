# Architecture

## Modules and responsibilities

| Module | Responsibility |
| --- | --- |
| `library/` | **Engine-only Android wrapper** around vendored TinyASR (speech) and TinyTranslate (translation) Rust engines: public API (`com.tinyasr.android`), JNI bridges, native workers, file/live pipelines, audio decoding/resampling, static catalogs, LID mapping, typed errors/events. **No HTTP, no downloads, no model storage, no network permission.** |
| `native/` | Rust crate `tinyasr-jni` (`libtinyasr.so`) with safe handle layers, panic-safe JNI exports (`jni 0.22`), Kaiser-sinc resampler, big-core affinity helper, vendored `third_party/tinyasr` (`c2e03f2`) and `third_party/tinytranslate` (`7a5531c`), each with `UPSTREAM_REVISION` + LICENSE. |
| `sample/` | Reference Android app: clean Gboard/Google Material Compose UI, app-owned speech + translation model repository/downloader/storage, persisted preferences, localized English/Persian resources, and the **Nava Voice** system keyboard (`InputMethodService`). |
| `catalog/` | Verified static catalogs: `tinyasr-catalog.json` (38 packs/components from HF pinned revision) and `tinytranslate-catalog.json` (82 languages / 247 modular packs from pinned GitHub commit); sizes + SHA-256 checksums. |
| `tools/` | Reproducible catalog/fixture/coverage/build/release scripts. |
| `releases/` | Direct-download release artifacts (APK, universal AAR, JAR, SHA256SUMS), rebuilt locally without GitHub Actions. |

## Library packages (`com.tinyasr.android`)

| Package | Contents |
| --- | --- |
| `com.tinyasr.android` (public API) | `TinyAsr`, `TinyAsrConfig`, `ModelSource`/`ModelFiles`; `TinyTranslate`, `TranslateConfig`, `TranslateOptions`, `TranslateModelSource`/`TranslateFiles`, `TranslateLanguageInfo`, `TinyTranslateCatalog`, `TranslatePair`; `Language`, speech/translation catalogs, `AsrEvent`, `PrepareProgress`, `TranscriptionResult`, `TinyAsrException`, extension functions (`loadTinyAsrCatalog`, `loadTinyTranslateCatalog`, `TinyAsr.create`, `TinyTranslate.create`). |
| `internal` | `EngineCoordinator` (speech handles/locking/prepare/transcribe/live/switch/unload/close), `TranslateCoordinator` (directed-pair load/switch/translate/unload/close on one worker), `LivePipeline`/`LiveSessionImpl`, `FilePipeline`, `NativeWorker`, `NativeBridge`/`TranslateBridge`, `NativeEventParser`, `TextAssembler`, `LidDetection`/`LidMapping`, `FloatBuffer`, `Json`, `CatalogParser`/`TranslateCatalogParser`, `LanguageResolver`. |
| `internal.audio` | Pure-Kotlin WAV decoder, `MediaExtractor`/`MediaCodec` decoder, `MicCapture`, audio source abstractions. |
| `internal.platform` | `AndroidEngine` and `AndroidTranslateEngine` factories (ABI/native loading, validation, dependency wiring). |

## Sample packages (`com.tinyasr.sample`)

| Package | Contents |
| --- | --- |
| `com.tinyasr.sample` | `MainActivity` (edge-to-edge, locale attach, intent handling, Android actions). |
| `ui` | `MainScreen`, `LanguageSheet`, `TranslateLanguageSheet`, `SettingsSheet`, `FastSheet` (170 ms custom overlay sheet), `SharedUi` (48dp icon buttons, pills, switches, segmented tabs), `Theme` (Gboard/Google Material palette with Google blue accent + keyboard palette + Vazirmatn), `AppIcons` (incl. translate), `MainViewModel` (Android bridge), `AndroidUiStrings`, `AndroidClipboard`. |
| `presentation` | `MainController` (pure Kotlin MVVM/UDF state machine: prepare, live/file transcription, settings persistence, optional translation + retranslation, language/theme, copy/clear; injected boundaries) and `MainUiState` / `MainActions`. |
| `domain` | `RecognitionSettings` (maps UI presets to real library `ListeningOptions`/`TranscribeOptions`/`Threading`), `Transcript` pure helpers, `AppPreferences` (recognition, translation, keyboard preferences), `ClipboardWriter` / `UiStrings` / `AsrEngine` / `TranslatorEngine` boundaries, `ModelRepository` contract and errors. |
| `data.model` | `DefaultModelRepository` (speech + translation downloads/storage/verification, model update check/apply via manifest), `ModelUpdateManifest` (manifest model/parser/`HttpManifestFetcher`), `Downloader`, `ModelStore` (target descriptors/revisions, receipts, generation marker), `ModelInstaller`, `Hashing`, `RepositoryModelSource`. |
| `data.prefs` | SharedPreferences-backed `AppPrefs` (theme, app language, recognition settings, translation settings, keyboard language/number row/translate/target) and `withAppLocale`. |
| `ime` | `VoiceImeService` (`InputMethodService` hosting an `AbstractComposeView` with lifecycle/saved-state/ViewModelStore owners), `VoiceImePanel` (full Compose Gboard-style keyboard: 53dp keys/12dp corners/4dp gaps, top number row toggle, EN QWERTY + Shift/Caps, Persian layout, numbers/symbols, categorized scrollable emoji grid, hold-to-delete backspace, bottom-row globe layout key + pill `?123`/space/Enter, gutter hide + keyboard switcher, all-language voice picker, translate toggle + globe target chip + 82-language target picker, options panel, Copy/Clear — no brand or duplicate preview), `VoiceImeController` (pure Kotlin, testable), `ImeStrings`/`AndroidImeStrings`. |

## Dependency direction and patterns

- **Library never depends on the app**: the app implements `com.tinyasr.android.ModelSource` and returns local `ModelFiles`; bundled AAR models are simply assets merged into the app, installed offline by `DefaultModelRepository`.
- **MVVM + unidirectional data flow** in the sample: `MainScreen` renders `MainUiState` and sends `MainActions`; `MainController` is pure Kotlin and depends only on domain boundaries (`ModelRepository`, `AsrEngine`, `AppPreferences`, `ClipboardWriter`, `UiStrings`), so controller logic is unit-tested with fakes. `MainViewModel` wires Android implementations.
- **Repository pattern** for models: `ModelRepository` contract in `domain`, implementation in `data.model`; downloading (per-asset base URL: HF for speech, pinned TinyTranslate GitHub for translation), resume, double SHA-256 verification, atomic install, `.meta` receipts keyed by each catalog's revision, bundled speech assets, cleanup and cache size all live there (never in the library).
- **Strategy/mapping**: `RecognitionSettings` translates Fast/Balanced/Accurate, beam, low-CPU, paragraphing and threads into per-call library options; paragraphing now applies to both live (`ListeningOptions.paragraphing`) and file (`TranscribeOptions.paragraphing`) requests; changing settings does not recreate/re-prepare the engine (except thread count, rebuilt lazily).
- **Provider/adapter patterns**: `RepositoryModelSource` adapts the app repository to both `ModelSource` and `TranslateModelSource`; `TinyAsrEngineAdapter`/`TinyTranslateEngineAdapter` adapt library engines to `AsrEngine`/`TranslatorEngine`; `AndroidUiStrings`/`AndroidImeStrings` adapt resources to string interfaces.
- **Translation architecture**: library `TinyTranslate` (`TranslateCoordinator`) loads `<core, src, src_in, tgt, tgt_out>` local `.ttpack` files through `TranslateModelSource`, serializes native calls on a dedicated worker, caches language resolution, validates options, maps failures to `TinyAsrException`, and uses TinyTranslate beam 4 by default (highest quality; beam 1–8/HTML/control bits supported). The app repository downloads assets under namespaced ids (`core`, `tt_<lang>`, `tt_<lang>_in`, `tt_<lang>_out`) with separate revision receipts; `MainController` and `VoiceImeController` create the translator lazily only when translation is enabled, cancel translation on clear/backspace/manual input, and fall back to the source transcript on error with a typed error banner.
- **IME architecture**: `VoiceImeService` is thin and publishes lifecycle owners on the IME window root so Compose can render; `VoiceImePanel` is stateless Compose driven by `VoiceImeState` and `ImePanelActions`; `VoiceImeController` owns voice-typing/translation state, persists voice language, number row, translate toggle/target via `AppPreferences` (reloaded in `refreshPreferences` on `onStartInputView`), and commits composing text through `ImeInput` (verified `replaceBeforeCursor` span tracking instead of composing spans). Live dictation composes source text; when translation is enabled the completed utterance is translated (prefetching packs on toggle, resetting failed translator pairs before retry) and replaces the displayed span in the focused field. Manual keys, space, enter and backspace cancel active dictation, finish composing and edit immediately — **backspace always works during recording** (including hold-to-delete repeat). Clear deletes the keyboard-inserted suffix from the field only if it is still adjacent to the cursor (tracked code points + `deleteSurroundingTextInCodePoints`), hiding cancels preparing/translation, and a compact responsive toolbar keeps all controls reachable on narrow screens. The keyboard refreshes locale/theme via `presentationRevision` + `ImeStrings.refresh()` on show; the Persian layout has all 32 letters (incl. ژ), Persian number row digits, RTL status/suggestion text and `?۱۲۳` compact number key. The IME window paints its navigation-bar strip with the exact keyboard palette and system-theme icon appearance. Suggestions combine expanded EN/FA vocabularies, next-word bigrams, system personal-dictionary words and persisted user learning; model downloads fall back through `mirrors/` and public GitHub/HF mirrors with SHA-256 verification. The toolbar has no brand text and no preview box; it only shows transient status (hidden when idle), Copy/Clear, voice language, translate toggle/target, options and hide.
- **Gboard-inspired Compose UI**: the sample app and keyboard use a clean Google Material palette (white/neutral surfaces, Google blue `#1A73E8` light / `#8AB4F8` dark), 48dp circular icon buttons with 24dp icons, pill actions, 53dp keyboard keys, 12dp key radius (24dp pills for bottom-row primary keys), 4dp gaps and subtle key shadows/contrast. Bottom sheets are a lightweight in-hierarchy `FastSheet` (170 ms slide + scrim fade, no platform `ModalBottomSheet` overhead), addressing slow/sluggish sheet rendering. Auto language detection uses public-threshold LID milestones (0.5s@0.72, 1s@0.65, 2s@0.60, 5s@0.55), retries about once per second independently of leading silence (trimming silent pre-roll to ~2 s), keeps a sliding window on overflow instead of locking low-confidence windows, and detects at capture end; the keyboard shows `Auto · detectedLanguage` and switches layout to the detected language.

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


## v1.6.0 review-council hardening notes (2026-01-01)

- **Native lifecycle ordering:** `LiveSessionImpl.cancel()` no longer clears the engine's `live` slot; the slot is
  cleared only when the pipeline job completes (after freeing native session/resampler handles). `EngineCoordinator`
  exposes `awaitLiveSessionClosed()` (joined by `MainController.ensurePrepared` / `VoiceImeController.startJob`
  before model switch/unload/new session), `unload()` takes `loadLock`, and `close()` joins all active jobs before
  acquiring engine locks, freeing models/LID and closing the native worker. `LivePipeline` frees any previous
  session before creating a new one, and treats an explicit session-level switch before AUTO lock as locked while
  preserving/flushing the pre-roll. `TranslateCoordinator` loads new pairs before swapping (failed switches keep the
  old pair usable), guards handles created during cancellation with `NonCancellable` + active check, frees them
  exactly once, and performs close cleanup on a background thread after the current op releases the lock.
- **Model updates:** all-or-nothing batch uses a directory-wide batch lock, an active journal + atomic committed
  marker, tracked rollback list, generation bump before commit, and startup journal recovery; anti-rollback is
  re-validated against the persisted manifest under the shared directory lock. `installFromUrl` honors the storage
  epoch; bundled streams are closed on early cancellation; meta backup copy precedes raw move so failures leave the
  old pair intact. Auto updates are gated to unmetered networks; `MainController` cancels `startJob` on language/file
  transitions and guards `collectLive` finally on the active session.
- **Keyboard:** full-panel options/picker overlays replace the toolbar (fit within the IME window; options rows
  scroll when short), language/target pickers start in browse mode and switch to a compact 3-row search keypad with
  live results when the search bar is tapped; search keypad supports English/Persian layouts and backspace, clear
  exits browse. Key grids force LTR layout direction even on RTL system locales. The keyboard adds editor-action
  icons/descriptions (Search/Send/Go/Next/Done/Previous) and performs `performEditorAction`; numeric/phone fields
  open numbers page by default, email/URI fields swap the quick key for `@`/`/`; Persian ?123/symbols pages use
  Persian digits, ؟؛،«»٪ and a ZWNJ key; sentence auto-capitalization and double-space → period are applied for
  text fields; keys provide system haptic feedback and backspace shows pressed state; Shift exposes a caps dot and
  state description; typing layout persists (`keyboard_typing_layout`); options include Switch keyboard; sound/emoji
  pickers and long-press alternates are not implemented.
- **Main app:** preparation failures can be retried from Record or banner dismiss; Clear models confirms and keeps
  transcript; recognition language persists; translation card shows resolved auto target; transcription Share
  shares the transcript; transcript auto-scrolls; status-bar icons follow app dark theme; live AUTO download events
  are emitted before model resolution; options/plain errors are localized without raw engine messages.


## v1.7.0 additions (2026-01-01)

- **Keyboard:** `SuggestionEngine` (pure Kotlin, curated EN/FA vocabulary + bounded persistent user dictionary in
  `AppPreferences.userDictionary`, prefix/empty suggestions, conservative typo map) drives a 40dp suggestion strip;
  controller tracks the active word (`type/space/backspace`) and replaces it via `ImeInput.replaceBeforeCursor`
  (selection-safe) for suggestion chips/auto-correct. Added Emoji page, clipboard paste via `ClipboardWriter.read()`
  + options row, long-press alternate popups (`ImeKey` alternates with `Popup`), swipe-left word delete on backspace
  (`ImeInput.deleteWord`), spacebar horizontal drag cursor movement (`ImeInput.moveCursor` sends DPAD key events),
  and long-press toolbar language cycling.
- **Updates/background:** `ModelUpdateScheduler` enqueues unique periodic `ModelUpdateWorker` (WorkManager 2.12,
  unmetered + charging + battery-not-low, exponential backoff) calling pure `executeModelUpdate`; notifications via
  `ModelUpdateNotifications` channel (POST_NOTIFICATIONS requested on enabling auto on Android 13+). Stable/Beta
  channels map to `catalog/model-update-manifest.json` / `catalog/model-update-manifest-beta.json` (both checked by
  `build_update_manifest.py --check`); repository manifest URL is switchable (`setUpdateManifestUrl`) with global
  monotonic anti-rollback. Settings lists installed assets (`installedModelInfos`) with per-asset delete confirm
  (`deleteInstalledAsset`); MainController closes/recreates engines and refreshes cache while preserving transcript.
- **Quality:** `tools/release_gate.sh` + `.githooks/pre-push`, golden-image `ScreenshotRegressionTest` (assets under
  `sample/src/androidTest/assets/goldens/`), new unit/instrumented coverage for installer bounds, installFromUrl
  clear race, resolve/deepVerify branches, worker runner, scheduler constraints, and keyboard gestures.
