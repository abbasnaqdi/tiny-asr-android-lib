# Nava — on-device voice keyboard, speech recognition & translation for Android

On-device multilingual speech recognition **and optional on-device translation** for Android, wrapping the
official [TinyASR](https://github.com/dkaraush/tinyasr) (`c2e03f2`) and
[TinyTranslate](https://github.com/dkaraush/tinytranslate) (`7a5531c`) Rust engines without Rust/NDK on the
app side. No cloud service; audio, transcripts and translated text stay on the device.

- **Library = engine wrapper only.** `library/` exposes `TinyAsr` (speech) and `TinyTranslate` (optional text
  translation) with local-file boundaries (`ModelSource`/`ModelFiles`, `TranslateModelSource`/`TranslateFiles`).
  It contains **no downloader, no model storage, no network permission**.
- **Sample app owns models + UI + keyboard.** `sample/` resolves/downloads/verifies/stores models, provides a
  clean Gboard/Google Material Compose UI (English/Persian, RTL), optional translation UI, and ships
  **Nava Voice**, a full Gboard-style Compose system keyboard (typing + offline voice typing + optional
  speech translation).
- **Speech catalog:** 38 model packs, 100 language/script entries, 94 canonical codes, 73 base languages
  (TinyLID detects 78 languages + `other`).
- **Translation catalog:** TinyTranslate Apache-2.0 modular packs for **82 languages** (247 verified assets;
  core 25.4 MB + per-language ~17.8 MB gz; ~44.5 MiB for a Persian→English or English→Persian direction;
  high-accuracy beam 4 by default). Packs come from the pinned TinyTranslate GitHub revision (no Hugging Face
  repository exists; HF/direct URLs checked).
- **Accuracy/speed presets:** Fast (beam 1 + low CPU), Balanced (beam 4), Accurate (beam 8); per-call
  beam/low-CPU/paragraphing options and battery-aware `PowerMode`.
- **Audio:** WAV decoder in Kotlin; AAC/M4A, MP3, Opus/OGG, FLAC, Vorbis, AMR via `MediaExtractor`/`MediaCodec`;
  native Kaiser-sinc resampler; bounded-memory streaming/file pipelines.
- **Model updates:** automatic (on launch, default on + persisted, gated to unmetered networks by default) and
  manual **Check & update models** in Settings → Model updates (disabled with a hint while recording/transcribing;
  the Updated/Failed banner is dismissible/auto-hides; clearing models asks for confirmation and preserves the
  transcript). A fixed HTTPS manifest URL on `main` (`catalog/model-update-manifest.json`) reports newer
  speech/translation packs for already-installed assets; updates verify double SHA-256 and apply as an
  **all-or-nothing transaction** with a crash journal/commit marker, backups, a directory-wide batch lock, and
  startup recovery (a failed/cancelled/partial update or process death rolls back every tracked asset and keeps
  old models usable offline). Anti-rollback is re-validated against the persisted on-disk manifest under the shared
  lock, so a stale second repository (app + keyboard) cannot roll back a newer accepted manifest; same-version
  mutations/unsafe names/stale plans are rejected, clears bump a storage epoch, and warm ASR/translator engines
  are invalidated (including long-lived IME repositories via `refreshModelMetadata`/generation). Uninstalled packs
  are fetched at the latest version when first used. See [`docs/MODEL_UPDATES.md`](docs/MODEL_UPDATES.md).
- **ABIs:** prebuilt `arm64-v8a`, `armeabi-v7a` (NEON), `x86_64`; minSdk 26, target/compileSdk 37.1.

| Empty (Nava) | Gboard-style keyboard | Standard Persian Gboard layout | Settings |
| --- | --- | --- | --- |
| ![empty](docs/screenshots/01_empty_light.png) | ![keyboard](docs/screenshots/12_voice_keyboard_light.png) | ![persian keyboard](docs/screenshots/17_voice_keyboard_persian_light.png) | ![settings](docs/screenshots/04_settings_light.png) |
| ![translate kb](docs/screenshots/14_voice_keyboard_translate_light.png) | ![options](docs/screenshots/15_voice_keyboard_options_light.png) | ![settings updates](docs/screenshots/18_settings_model_updates_light.png) | ![search](docs/screenshots/19_voice_keyboard_language_search_light.png) |
| Translation toggle + target chip | Keyboard options | Installed models & storage | In-keyboard language search |

Screenshots are captured with both the status/notification bar and the Android navigation bar cropped out, so no third-party apps or notifications leak.

## Direct downloads (v1.10.0, no GitHub Actions needed)

Committed under [`releases/`](releases/README.md); raw base URL:
`https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/`

| File | Size | Description |
| --- | --- | --- |
| [`nava-sample-1.10.0.apk`](https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/nava-sample-1.10.0.apk) | 16.7 MB | Installable sample APK (debug-key signed; speech + translation models downloaded in-app) |
| [`nava-android-1.10.0.aar`](https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/nava-android-1.10.0.aar) | 3.54 MB | Universal engine AAR (all 3 ABIs + static catalogs for speech & translation) |
| [`nava-android-1.10.0.jar`](https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/nava-android-1.10.0.jar) | 460 KB | Classes + catalog resources (`classes.jar` extracted from AAR) |
| [`SHA256SUMS`](https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/SHA256SUMS) | — | Checksums (`sha256sum -c` passes) |

Model downloads try upstream first and automatically fall back to the mirrored English/Persian/translation
assets in [`mirrors/`](mirrors/README.md) and public mirrors when HuggingFace/GitHub raw are blocked; every file is
still verified against the pinned catalog SHA-256. GitHub Actions were removed (account billing lock; no
Actions/payment used). A GitHub Release object can be
created manually via the web UI or with `GH_TOKEN=... tools/publish_github_release.sh 1.10.0 v1.10.0` (free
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

// 2) Create and use the speech engine.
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

// 3) Optional translation (TinyTranslate, engine-only; app supplies 5 local .ttpack files).
val translatorSource = object : TranslateModelSource {
    override suspend fun resolve(source: Language, target: Language): TranslateFiles? {
        // Return local core + source + source_in + target + target_out packs for source -> target.
        return null // your app resolves/downloads/verifies them
    }
}
val translator = TinyTranslate.create(
    context,
    TranslateConfig(
        sourceLanguage = Language.PERSIAN,
        targetLanguage = Language.ENGLISH,
        modelSource = translatorSource,
    ),
)
val english = translator.translate(result.text) // beam 4 default (highest quality)
translator.close()
```

Live microphone, language switching, unload, and copy:
`asr.startListening()`, `session.events.collect { … }`, `asr.switchLanguage(Language.ENGLISH)`,
`session.switchLanguage(Language.PERSIAN)`, `asr.unload()`. Translation options, streaming-free API,
HTML preservation, control bits and switching pairs are documented in [`docs/API.md`](docs/API.md).

## Models & where the sample downloads them

The **sample app** (`com.tinyasr.sample.data.model.DefaultModelRepository`) owns all downloading/verification:
SHA-256 (gzip + raw), atomic install, `.meta` receipts, resume, optional bundled assets and free-space checks.
Files are stored in `context.filesDir/models`. The library does none of this.

**Speech (Hugging Face, pinned revision):**
`https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/`

| Asset | File | Link |
| --- | --- | --- |
| Persian (`fa`) | `fa.tzf.gz` | [download](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/fa.tzf.gz) |
| English (`en-ru-uk`) | `en-ru-uk.tzf.gz` | [download](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/en-ru-uk.tzf.gz) |
| VAD | `silero_vad.onnx.gz` | [download](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/silero_vad.onnx.gz) |
| TinyLID | `tinylid.bin.gz` | [download](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/tinylid.bin.gz) |
| tinypar | `tinypar.tpar.gz` | [download](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/tinypar.tpar.gz) |

**Translation (TinyTranslate, Apache-2.0, pinned GitHub commit; no HF repo exists):**
Base URL `https://raw.githubusercontent.com/dkaraush/tinytranslate/7a5531ca12c0712394664dd7dc9f94d888c9a6c5/models/`

| Asset | File | Link | Size (gz / raw) |
| --- | --- | --- | --- |
| Shared core (`core`) | `core.ttpack.gz` | [download](https://raw.githubusercontent.com/dkaraush/tinytranslate/7a5531ca12c0712394664dd7dc9f94d888c9a6c5/models/core.ttpack.gz) | 25,417,297 / 28,372,828 |
| Persian language (`tt_fa`) | `fa.ttpack.gz` | [download](https://raw.githubusercontent.com/dkaraush/tinytranslate/7a5531ca12c0712394664dd7dc9f94d888c9a6c5/models/fa.ttpack.gz) | 3,387,800 / 4,077,261 |
| Persian encoder (`tt_fa_in`) | `fa_in.ttpack.gz` | [download](https://raw.githubusercontent.com/dkaraush/tinytranslate/7a5531ca12c0712394664dd7dc9f94d888c9a6c5/models/fa_in.ttpack.gz) | 6,999,241 / 8,017,375 |
| Persian decoder (`tt_fa_out`) | `fa_out.ttpack.gz` | [download](https://raw.githubusercontent.com/dkaraush/tinytranslate/7a5531ca12c0712394664dd7dc9f94d888c9a6c5/models/fa_out.ttpack.gz) | 7,398,815 / 8,545,108 |
| English language (`tt_en`) | `en.ttpack.gz` | [download](https://raw.githubusercontent.com/dkaraush/tinytranslate/7a5531ca12c0712394664dd7dc9f94d888c9a6c5/models/en.ttpack.gz) | 3,379,341 / 4,025,060 |
| English encoder (`tt_en_in`) | `en_in.ttpack.gz` | [download](https://raw.githubusercontent.com/dkaraush/tinytranslate/7a5531ca12c0712394664dd7dc9f94d888c9a6c5/models/en_in.ttpack.gz) | 7,045,355 / 8,017,375 |
| English decoder (`tt_en_out`) | `en_out.ttpack.gz` | [download](https://raw.githubusercontent.com/dkaraush/tinytranslate/7a5531ca12c0712394664dd7dc9f94d888c9a6c5/models/en_out.ttpack.gz) | 7,479,962 / 8,545,108 |

A directed pair needs 5 packs: `core`, `<src>`, `<src>_in`, `<tgt>`, `<tgt>_out` (44.5 MiB for `fa↔en`; the
reverse direction additionally needs `fa_out`/`en_in`, ~59 MB total for both directions). Full catalog of all 82
languages/247 assets with hashes: [`catalog/tinytranslate-catalog.json`](catalog/tinytranslate-catalog.json) and
[`docs/MODELS.md`](docs/MODELS.md).

## Architecture & patterns

```
library/  engine-only Android wrapper (com.tinyasr.android)
  public API: TinyAsr, TinyTranslate, ModelSource/ModelFiles, TranslateModelSource/TranslateFiles,
              Language, speech & translation catalogs, options, events, results, typed errors
  internal:   EngineCoordinator, TranslateCoordinator, FilePipeline/LivePipeline, NativeWorker,
              JniNativeBridge/JniTranslateBridge, audio decoders/resampler, catalog parsers
sample/   reference app (com.tinyasr.sample, fully Jetpack Compose)
  ui/           Gboard/Google Material Compose UI, FastSheet (170 ms overlay sheets), LanguageSheet,
                TranslateLanguageSheet, SettingsSheet, SharedUi, Theme/AppIcons, MainViewModel
  presentation/ MainController (pure MVVM/UDF state machine), MainUiState/MainActions
  domain/       RecognitionSettings, Transcript, boundaries (AsrEngine, TranslatorEngine, ModelRepository,
                AppPreferences, ClipboardWriter, UiStrings), repository contract/errors
  data.model/   DefaultModelRepository, Downloader, ModelStore, ModelInstaller, Hashing, RepositoryModelSource
  data.prefs/   AppPrefs (persists theme, app language, recognition settings, translation settings,
                keyboard language/number-row/translate/target, automatic model updates), locale context helper
  ime/          VoiceImeService, VoiceImePanel (full Gboard-style Compose keyboard + translation UI),
                VoiceImeController (pure), AndroidImeStrings
native/   Rust crate tinyasr-jni + vendored tinyasr (c2e03f2) + vendored tinytranslate (7a5531c)
catalog/  tinyasr-catalog.json + tinytranslate-catalog.json (verified metadata + checksums)
releases/ APK, universal AAR, JAR, SHA256SUMS (direct downloads)
tools/    catalog/fixtures/tests/coverage/build/release scripts
```

- **Library never depends on the app**: app implements `ModelSource` and `TranslateModelSource`; bundled AAR
  models are assets installed offline by the sample repository.
- **MVVM + UDF**: `MainController`/`VoiceImeController` are pure Kotlin controllers depending only on domain
  boundaries; `MainViewModel` wires Android implementations; composables render state and emit actions.
- **Repository pattern**: speech + translation downloads/storage/checksums/receipts live in `data.model`;
  translator asset IDs are namespaced (`tt_*`) so storage keys never collide with ASR pack ids.
- **Engine-only translation**: `TinyTranslate` loads 5 local `.ttpack` files per directed pair through
  `TranslateModelSource`; `TranslateCoordinator` serializes native calls on a worker, maps failures to typed
  exceptions, and defaults to beam 4 (highest quality). Optional HTML tag preservation and control bits supported.
- **Provider/adapter**: `RepositoryModelSource` → library `ModelSource` + `TranslateModelSource`;
  `TinyAsrEngineAdapter`/`TinyTranslateEngineAdapter` → app boundaries.
- Full package/threading/lifecycle details: [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md).

## Sample app, translation & voice keyboard

- **Gboard / Google Material Compose UI:** clean white surfaces, neutral grays, Google blue `#1A73E8` accent
  (dark theme `#8AB4F8`), larger 48dp icon buttons/24dp icons, rounded pill actions, larger typography,
  fast custom bottom sheets (170 ms slide/fade instead of slow platform sheet animation). Transcript and
  translation cards with large Copy/Share/Clear icons and one-tap copy of the translation. English/Persian UI
  (persisted, RTL), theme toggle, searchable language sheets (EN/FA pinned + all 94 ASR or 82 translation
  languages), info dialogs and recommended defaults. Every setting (recognition, translation, keyboard language/typing
  layout/translation/number row, appearance) is persisted in SharedPreferences and survives restarts/updates.
  Dark-theme status/navigation bar icon contrast is applied explicitly; Transcript auto-follows new text; the
  transcription Share button shares the transcript (not the translation); clearing models asks for confirmation
  and keeps the transcript; switching language preserves existing transcript work; localized error mapping covers
  all engine/repository exceptions without raw English leaks.
- **Optional translation (main app):** Settings → **Translate transcripts** (default off). Target defaults to
  **Automatic (opposite language)** (fa↔en; English fallback), or any of the 82 languages; finished transcripts are
  translated on-device with TinyTranslate (beam 4) and shown in a translation card with its own Copy button.
  Same-language selections show a localized message; stale translation jobs are cancelled on new recordings/files.
  Models download on first use and are cached with SHA-256 receipts.
- **Model updates:** Settings → **Model updates** has a persisted **Automatic model updates** switch (default on)
  and a **Check & update models** button with live status/progress; manifests are validated and updates replace
  old files atomically (old model preserved on any failure). See [`docs/MODEL_UPDATES.md`](docs/MODEL_UPDATES.md).
- **TinyASR Voice keyboard** (`InputMethodService`, `com.tinyasr.sample/.ime.VoiceImeService`, fully Compose
  `VoiceImePanel`):
  1. Open the sample app → Settings → **Voice typing keyboard** → **Enable keyboard**.
  2. Tap **Choose keyboard** (or the keyboard switcher in any text field) and pick **TinyASR Voice**.
  3. **Gboard-style ergonomics:** large 50dp keys, English QWERTY + Shift/Caps (with caps-lock dot), sentence
     auto-capitalization and double-space → period, full 32-letter Persian layout (incl. ژ) with Persian digit
     number row, **Persian-localized ?123/symbols pages with ؟ ؛ ، « » ٪ and ZWNJ**, optional top number row (on
     by default), numbers/symbols pages, comma/period, Space with language label, editor-action-aware Enter
     (Search/Send/Go/Next/Done/Previous icons+descriptions; performs `performEditorAction` when the field declares
     one), Blue mic key, hold-to-delete backspace with haptic/pressed feedback. Numeric/phone fields open the
     numbers page by default; email/URI fields swap the quick key for `@`/`/`. **Physical key order is forced LTR
     even on RTL system locales** so QWERTY/Persian/numbers are never mirrored. **Backspace always works while
     recording** and deletes selections first (code-point safe); **Clear removes only the keyboard-inserted suffix
     when a collapsed cursor is still adjacent to it** (and resets tracking on field changes/`onStartInput`, so
     unrelated user text is never deleted). Hiding/window-hidden cancels preparing/translation and awaits native
     teardown so the mic can never start in the background. The responsive toolbar keeps all controls reachable
     (40dp/22dp icons on phones; compact only on <360dp); locale/theme refresh on keyboard show; typing layout is
     persisted; keyboard options include **Switch keyboard**; options/pickers replace the toolbar with full-height
     panels (scrollable, close buttons). No brand text and no duplicated transcript preview: text goes only into
     the focused field.
  4. **Voice language picker** for all 94 ASR catalog languages + Auto (persisted); Auto shows the detected
     language in the toolbar and detected updates are announced; faster VAD-based LID thresholds improve short
     utterances while never flipping the manual typing layout. Tapping the search bar switches to a compact 3-row
     in-keyboard search keypad (English/Persian, backspace, clear) with live results; localized names are
     searchable too. Auto detection announces the detected language and download phase before resolving models.
  5. **Toolbar translation toggle** (`A文` icon): speak Persian (or English) and the finished utterance is
     translated on-device to the opposite/selected target and replaces the composing span in the field. Target
     picker supports **all 82 TinyTranslate languages + Auto (opposite)**, filters out the source language, has
     the same searchable panel and is persisted; `beam 4` high accuracy by default. Toolbar options panel toggles
     number row / translation and opens language/target pickers; when translation is on the target chip shows the
     resolved target; the main translation card header shows the resolved target name too.
  Microphone permission is granted once in the TinyASR app; speech and translation models share
  `filesDir/models`. Performance: one warm Fast-preset ASR engine + lazy warm translator engine reused between
  sessions, event-driven text updates; native model/session lifetime is strictly ordered (`cancel` → pipeline
  teardown → `awaitLiveSessionClosed()` before unload/switch/new session; `close()` joins active jobs before
  freeing native models; translate load/close free handles exactly once).
- **Lightweight text-correction model (research only, not shipped):** a separate review found no permissive
  ≤40 MB Persian spelling/grammar model; the closest English-only option is `rabden/t5-tiny-gec-hone`
  (MIT, ~34.84 MB q8 ONNX, returns empty on Persian). Persian normalization/colloquial→formal rules or a new
  ~11–15M edit-tagger would be needed; this feature is intentionally not bundled.

## Build, test, coverage

```bash
export PATH="$HOME/.cargo/bin:$PATH"
python3 tools/fetch_test_assets.py smoke
python3 tools/fetch_test_assets.py translate fa en
./build.sh --version 1.10.0                 # native verify, tests, AAR, dist variants, sizes doc
./gradlew :sample:assembleRelease          # sample APK
tools/stage_release_assets.sh 1.10.0        # stage releases/ (APK, universal AAR, JAR, SHA256SUMS)
TASKS=":library:connectedDebugAndroidTest :sample:connectedDebugAndroidTest" tools/run-instrumented-tests.sh
```

- Tests (all passing locally): **68** library JVM, **11** library instrumented, **120** sample JVM, **70**
  sample instrumented (Compose UI, translation UI incl. auto target, Gboard keyboard panel/search keypad/editor
  actions/auto-cap/double-space/RTL order/Persian symbols+ZWNJ/options/minimal-compact toolbar, real
  `InputConnection` helper tests, model-update settings/banner/confirmation/FastSheet, ViewModel end-to-end with
  real ASR + TinyTranslate + manifest persistence), **21** Rust wrapper unit tests.
- Coverage measured (unit + instrumentation merged, JaCoCo 0.8.16): library **89.23% line / 67.95% branch /
  87.28% method / 80.57% instruction**; sample **93.80% line / 70.61% branch / 85.23% method /
  91.79% instruction**; Rust wrapper (`native/src`, llvm-cov) **91.10% line / 90.16% function / 86.46% region**.
  **The 100% coverage target is not yet met**; gaps are documented in [`docs/TESTING.md`](docs/TESTING.md)
  and regression floors in `tools/coverage-policy.json` pass. No files are excluded.
- Release APK 1.10.0 verified on the API 34 x86_64 emulator: Auto detected Persian and TinyTranslate produced
  English on-device, Gboard keyboard typing/number row/translation toggle/target options/Persian layout/in-keyboard
  language search, settings persistence across recreation, live model-update check against the published HTTPS
  manifest, and transactional update/rollback/journal/recovery tests with a real local HTTP server. ARM ABIs are
  compiled and ELF-verified (35 JNI exports, 16 KB aligned) but not run on physical ARM hardware here.
- **Nava brand & Gboard keyboard polish (v1.10.0):** renamed the product to **Nava** (نوا) with rounded gradient
  voice-wave icon and updated app/IME/about strings, README and docs (technical package IDs stay `tinyasr` for
  update compatibility; release artifacts are `nava-sample-*.apk`, `nava-android-*.aar`, `nava-android-*.jar`).
  Keyboard bottom row now matches Gboard ergonomics: compact pill `?123`/`?۱۲۳` (smaller 15sp label), comma, emoji,
  **filled globe language key in the bottom row** (tap cycles English↔Persian layout, long-press opens the
  voice-language picker), pill spacebar, period and blue editor-aware Enter; the bottom gutter has hide chevron
  and a keyboard-switcher icon (no mismatched duplicate globe). Keys are taller (53dp) with tighter 4dp gaps,
  6dp row spacing and 12dp corners for large fingers; toolbar icons are consistent rounded Material-style controls
  with even spacing, globe target chip and rounded option-row icons; the navigation-bar strip is painted with the
  exact keyboard palette (no black bar mismatch, light/dark icons synced to system theme); Persian status/suggestion
  text uses RTL text direction (e.g. «در حال شنیدن…» renders correctly). **Suggestions & emoji:** expanded EN/FA
  vocabulary, context-aware next-word bigrams, imported Android system personal-dictionary words (Gboard private
  learned data is app-private and inaccessible via public APIs), persistent user learning, and a much larger
  categorized emoji panel (8 tabs, ~400 emoji, scrollable). **Downloads & translation:** added an unmodified
  English/Persian + fa↔en translation asset mirror under `mirrors/` plus automatic fallback through GitHub raw
  proxies/hf-mirror and 30-minute resumable downloads; translation packs prefetch in the background with toolbar
  progress when Translate is toggled on, failed translator pairs are closed/recreated before retry, simultaneous
  toggle-during-dictation works, and all downloads still verify gzip+raw SHA-256. Voice dictation also keeps the
  fixed `replaceBeforeCursor` span tracking (verified by real `EditText` + real TinyTranslate tests) and system
  light/dark keyboard theme.
- **v1.10.0 full-codebase council review:** a four-specialist review council (Gboard UX, codebase security/
  correctness, QA/coverage, product/UI) audited the entire repository; all High/Medium findings were fixed:
  native model/session lifetime ordering + `awaitLiveSessionClosed`, AUTO switch-before-lock fix, canonical
  language/files handling, persisted-manifest anti-rollback under shared lock, batch journal/commit-marker crash
  atomicity + batch lock, TranslateCoordinator handle guards/double-free/load-failure rollback, JNI void-export
  error checks, storage-epoch for `installFromUrl`, bundled stream/meta-backup ordering, main-controller job
  races, external `file://` URI restriction + cache temp sweep + option bounds validation, Gboard search keypad/
  editor actions/RTL/Persian symbols/ZWNJ/auto-cap/haptics/options, status-bar contrast, prep-failure retry,
  clear confirmation, main-language/layout persistence, resolved translation label, transcript auto-scroll,
  unmetered auto-update gate, and docs/screenshot/test-count/coverage consistency. Remaining limitations are
  listed honestly in [`docs/TESTING.md`](docs/TESTING.md) and [`docs/VERIFICATION.md`](docs/VERIFICATION.md).

## Docs & license

[`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) · [`docs/API.md`](docs/API.md) · [`docs/BUILDING.md`](docs/BUILDING.md) ·
[`docs/MODELS.md`](docs/MODELS.md) · [`docs/LANGUAGES.md`](docs/LANGUAGES.md) · [`docs/TESTING.md`](docs/TESTING.md) ·
[`docs/VERIFICATION.md`](docs/VERIFICATION.md) · [`docs/PUBLISHING.md`](docs/PUBLISHING.md) ·
[`docs/MODEL_UPDATES.md`](docs/MODEL_UPDATES.md) · [`docs/ARTIFACT_SIZES.md`](docs/ARTIFACT_SIZES.md) · [`docs/USAGE_FA.md`](docs/USAGE_FA.md).

Apache License 2.0 (`LICENSE`). Upstream TinyASR/TinyTranslate engines and models Apache-2.0; Silero VAD MIT;
YODAS v3 CC BY 3.0; FLEURS test clips CC BY 4.0; Vazirmatn OFL-1.1. See `NOTICE`.
