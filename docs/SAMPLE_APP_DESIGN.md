# Sample Application Design

Status: Phase 3 (designed before implementation). Package `com.tinyasr.sample`.

## 1. Target experience

A calm, focused, production-feeling transcription tool. One screen, two primary actions
(record, open file), a language selector that showcases the full dynamic catalog (73 base
languages / 100 variants + Auto), and tasteful typography. No dashboards, no excessive cards, no
decorative gradients, no fake data. Every visible control is real.

Emotional target: "a beautifully typeset transcription notebook" — generous whitespace, one
accent color, text is the hero.

## 2. Screen architecture

Single `MainActivity` with a `Scaffold`-free custom layout using `WindowInsets`:

```
┌──────────────────────────────────────┐
│  brand wordmark (subtle)      ⚙︎      │   top row, 56dp
│                                      │
│  [ language chip: فارسی ▾ ]  [Auto]  │   language pill opens sheet
│                                      │
│                                      │
│        TRANSCRIPT AREA               │   scrollable, hero
│        (wordmark when empty)         │   RTL-aware, selectable
│        partial text in ink           │
│        committed text in ink         │
│        tail text in 55% ink          │   live: caret pulse
│                                      │
│                                      │
│                                      │
│   ┌──────────────────────────────┐   │   bottom action dock (glass-like surface)
│   │  ▣ Open file     ● Record    │   │   two buttons; record morphs to stop with
│   └──────────────────────────────┘   │   level ring animation
└──────────────────────────────────────┘
```

- **Language sheet** (`ModalBottomSheet`): search field, "Automatic (detect language)" row,
  sectioned list "Suggested" (recent + currently prepared) and "All languages" (filtered by
  search matching display name, native name, code, BCP-47). Each row: native name (primary),
  display name + script/code (secondary), pack/download-size info when not installed, small
  checkmark for selected. Variants listed under their base language naturally by name (e.g.
  "Serbian (Latin)"). Selecting a language closes sheet and shows preparation state:
  - installed → "Ready"
  - not installed → inline download row with progress (`Preparing модел...`), cancel not needed
    for auto-prepare (can wait); shows size e.g. "35.8 MB".
- **Settings sheet** (gear): minimal list
  - Paragraph formatting switch (maps to `paragraphing`)
  - Low CPU mode switch (live)
  - Advanced expandable: beam width 1–8 stepper, threads auto/number
  - Model cache: installed packs size + "Clear models" with confirm dialog
  - Version/about line (library version, upstream revision, license).
- **File flow**: `OpenDocument` (`audio/*`) launcher → progress bar with percent under the
  language row → transcript appears progressively (segments committed during transcription via
  progress callback? Our `transcribe` API returns only at end; we expose `onProgress` and optional
  streaming? For a file, we can use the suspend result; show indeterminate/linear progress with
  percentage then render result). Error states inline with retry/choose another file.
- **Live flow**: tap Record → permission request if needed → state `Preparing (Auto LID…)` →
  recording: record button becomes a stop square with animated breathing ring (canvas, amplitude
  from chunk RMS); partial text updates live (open solid, tail 55% alpha); on stop, final text
  replaces partial; a subtle "Detect language: فارسی" chip appears when Auto resolves.
- **Empty state**: quiet wordmark "TinyASR" + one line "Speak or choose a recording. Runs fully
  on device." in secondary color, centered; no illustration clutter.

## 3. State model

`TinyAsrViewModel` (AndroidX ViewModel, `viewModelScope`, no Hilt):

```kotlin
data class SampleUiState(
    val language: Language,                    // selected (default AUTO)
    val resolvedLanguage: LanguageInfo?,       // for display
    val preparation: PreparationState,         // Idle/Preparing(progress)/Ready/Error
    val mode: Mode,                            // Idle, Live, File
    val live: LiveUiState,                     // Idle/Preparing/Listening(partial, committed,...)/Finishing
    val file: FileUiState,                     // Idle/Decoding(progress)/Done(result)/Error
    val transcript: TranscriptUiModel,         // unified text model for display
    val error: UiError?,                       // banner/snackbar
    val settings: SampleSettings,
    val cacheInfo: CacheInfo,
)
```

- Single `TinyAsr` instance held by ViewModel (created lazily with `applicationContext`),
  recreated when language/settings change (close old; cancellation of active job first).
- Language changes trigger `prepare()` automatically via `viewModelScope.launch` with
  `PrepareProgress`; errors shown with retry.
- Live: collect `session.events` in `viewModelScope`, update state; `stop()` on button; handle
  `Error` events.
- File: `OpenDocument` result Uri → `transcribe(uri, onProgress)` in `viewModelScope`; UI
  updates progress fraction; result sets transcript.
- UiState exposed as `StateFlow<SampleUiState>`; all logic methods on ViewModel
  (`selectLanguage`, `startLive`, `stopLive`, `cancelLive`, `onFilePicked`, `clearTranscript`,
  `setParagraphing`, `setLowCpu`, `setBeam`, `setThreads`, `clearModels`, `copyTranscript`).

## 4. Navigation

No navigation library. One screen; modal sheets for language and settings; system back closes
sheet, then stops live session if active (with confirm? simply stop gracefully), then leaves.

## 5. Visual design system

- **Typography**: bundle **Vazirmatn** (OFL) for Persian/Arabic-script text plus system default
  for Latin/CJK/Devanagari fallback? Simpler and coherent: use `FontFamily` with Vazirmatn
  first for all text (Vazirmatn has Latin glyphs too, designed for Persian+Latin pairing) and
  rely on platform fallback for CJK/Indic/Hebrew/Thai. Transcript uses large 28sp/36 line
  height, weight 500; secondary 15sp; labels 13sp letter-spaced. Numbers/UI regular weight.
  Persian gets correct shaping via Compose text + font.
- **Colors** (Material 3 custom scheme, restrained):
  - Light: background `#FAF9F6` (warm paper), surface `#FFFFFF`, ink `#1C1B1A`, secondary ink
    `#6B6763`, accent `#2F5D50` (deep pine), accent container `#DCEAE4`, outline `#E4E1DB`,
    error `#B3261E`.
  - Dark: background `#121211`, surface `#1B1B1A`, ink `#F2F0EC`, secondary `#A9A5A0`, accent
    `#8FC7B6`, accent container `#24413A`, outline `#2C2B29`, error `#F2B8B5`.
  - No gradients; single accent used for record/active states and selection marks.
- **Spacing**: 4dp grid; screen horizontal padding 24dp; section gaps 16/24dp; bottom dock
  16dp margins; corner radius 28dp (dock/chips), 16dp (rows), full (pill buttons).
- **Components**:
  - `LanguagePill`: rounded full, subtle outline; text in native name; chevron.
  - `ActionDock`: rounded 28dp surface tonal; `Open file` text button with icon,
    `Record` filled accent pill (icon + label) morphing to `Stop` (square icon) with canvas ring.
  - `TranscriptView`: `SelectionContainer`, `LazyColumn` for long text? Simpler: scrollable
    `Column` with selectable `Text`; partial tail uses `SpanStyle(color)`; RTL auto-detection via
    `LocalLayoutDirection` computed from first strong directional character of displayed text
    (`TextDirection` helper using bidi algorithm approximation: Persian/Arabic/Hebrew ranges →
    RTL; otherwise LTR). Persian text right-aligned with `TextAlign.Start` under RTL.
  - `ProgressRow`: 2dp linear progress, percent text, "Downloading model · 12.3 / 35.8 MB".
  - `ErrorBanner`: inline, icon + message + trailing action (Retry / Settings).
  - `EmptyState`: wordmark text.
- **Motion**: 200–300 ms `FastOutSlowInEasing`; mode transitions `AnimatedContent` fade+slide
  16dp; record ring pulses with `rememberInfiniteTransition` while listening (respects
  `LocalAccessibilityManager`/animator scale? Compose animations honor system animator duration
  scale when using `AnimationSpec`? Use simple alpha/scale; keep subtle). Partial text updates
  don't animate layout.
- **RTL**: entire screen flips automatically when display text is RTL? Chrome (top bar, sheets,
  dock) follows system layout direction by default; transcript block sets its own
  `LayoutDirection.Rtl` when transcript is RTL so Persian is right-aligned and punctuation
  correct, while UI stays in the device language (English labels). Language rows show native
  names with `TextDirection.Content` so each row renders in its own direction.

## 6. Accessibility

- All tappable elements ≥ 48dp; content descriptions on icons ("Record", "Stop", "Settings",
  "Choose language"); live state announced via `LiveRegionMode.Polite` semantics on status text;
  record button has `Role.Button` and state description; color contrast ≥ 4.5:1 for text;
  transcript selectable/copyable; font scales with `sp`; dark/light support via
  `isSystemInDarkTheme()`; sheets scroll when font is large.

## 7. Responsive layout

- Phone portrait primary; in landscape/tablet (width ≥ 600dp) content max width 720dp centered;
  sheets use `ModalBottomSheet` with max width; bottom dock stays at bottom center.
- Handles IME/insets; language search field lifts above keyboard.

## 8. Screen states (for UI tests)

| State | Trigger | Visible semantics |
| --- | --- | --- |
| Empty | launch | wordmark, language pill showing "Auto", "Open file", "Record" |
| Language sheet | tap pill | search field, "Automatic", all 100 language rows (lazy), Persian present |
| Preparing/download | select missing language | progress row with percent + size text |
| Ready | prepare done | transcript empty prompt changes to "Ready to transcribe" chip? subtle status line |
| Recording (explicit) | tap record | "Stop" button, elapsed/status, partial text appears |
| Recording (auto) | tap record with Auto | "Detecting language…" then "فارسی detected" + partial |
| Permission denied | record without permission, deny | error banner with "Microphone permission is needed to record." (Retry appears only for failed model preparation) |
| File transcribing | pick file | progress row %, cancel? (stop via back), then transcript |
| File error | bad/unsupported file | error banner + Open file still available |
| Long transcript | long file | scrollable, paragraph breaks rendered |
| Dark theme | system dark | dark palette |
| Persian result | transcribe fa | RTL aligned transcript, Vazirmatn shaping |
| English result | transcribe en | LTR transcript |
| Settings | tap gear | switches/beam/threads/cache info/clear models |

## 9. Sample app dependency on library public API only

The sample imports `com.tinyasr.android.*` only; no internal packages (`internal` visibility
enforced by module boundary; sample module compiles against public API). It creates `TinyAsr`
with `TinyAsr.create(applicationContext)` and uses `ModelManager` via `asr.modelManager` for cache info.

## 10. Testing plan for the sample (TDD)

Compose UI tests (instrumented, `createAndroidComposeRule<MainActivity>()`) with semantics tags:
`language_pill`, `settings_button`, `open_file_button`, `record_button`, `transcript`,
`progress_row`, `error_banner`, `language_search`, `language_row_<code>`:
- launch shows empty state and language pill "Automatic"
- opening language sheet, searching "فارسی" finds Persian, selecting updates pill
- settings sheet shows switches and cache info
- record without permission (revoked via `UiAutomation` / `GrantPermissionRule` absence) shows
  permission error
- with permission + injected/prepared model: recording shows Stop; stopping yields Completed
  (on emulator microphone may be silent → test uses the library's live seam? UI test can use
  real mic on emulator; emulator virtual mic produces silence → Completed empty transcript;
  still validates state transitions. Real inference is covered in library instrumentation tests.)
- file open state transition tested with a fixture via activity result? Launching system picker
  is hard in tests; expose a `@VisibleForTesting` intent extra (`EXTRA_TEST_URI`) or test the
  ViewModel methods directly + UI state via `SampleContent` composable test with fake view state.
  Better: structure sample as `SampleScreen(state, callbacks)` pure composable + `SampleViewModel`
  logic tests (JVM/instrumented) + UI tests drive `SampleScreen` directly and prompt flows with
  a fake state holder; full end-to-end flows tested through ViewModel with real library on
  emulator.
- Theme/RTL tests: set content in RTL locale, verify layout direction; screenshots captured by
  `adb exec-out screencap` for manual visual inspection in light/dark/fa/en.


## v1.1.0 UI/UX redesign (2026-12-31)

- **Material 3 Expressive**: `MaterialExpressiveTheme` + `MotionScheme.expressive()`, expressive shape
  scale (`AppShapes`), tonal circular app-bar buttons, animated sun/moon theme toggle next to Settings
  (icons now explicitly tinted and rendered on a Surface so dark-theme contrast is correct),
  `LoadingIndicator` during preparation/transcription, and segmented buttons for Theme, Accuracy mode
  and App language. Settings are grouped into rounded tonal cards with info buttons.
- **Theme**: System (default) / Light / Dark; persisted in `SharedPreferences`
  (`AppPrefs`), also toggleable from the top bar. Fixed the dark-theme invisible menu icon
  (previously inheriting default black `LocalContentColor` outside a Surface).
- **Language sheet**: Automatic first, then pinned **ENGLISH & PERSIAN** section (English and Persian
  always above all other languages), then all 94 catalog languages; search still covers everything.
- **Transcript actions**: one-tap **Copy** (with transient “Copied!” confirmation), **Share**
  (Android share sheet), and Clear, shown beside TRANSCRIPT when text exists and idle; the transcript
  stays selectable.
- **Clearer file import**: “Open file” renamed **“Open audio”** with an empty-state hint listing
  supported formats (WAV, MP3, M4A, OGG/Opus, FLAC, AMR) and a descriptive content description.
- **App language**: English (default) / فارسی; Android string resources `values/` and `values-fa/`
  (full UI, settings help, progress and error messages), RTL layout via
  `Context.withAppLocale` + `attachBaseContext` and recreation; persisted in `AppPrefs`.
- **Settings guidance**: every setting shows a concise recommendation and an info dialog with “what it
  does / what to choose / what to avoid”: Paragraph formatting, Low CPU mode, Accuracy mode
  (Fast/Balanced/Accurate mapped to `RecognitionMode`), Beam width, Threads, Theme, App language.
  Defaults are the recommended best settings (paragraphing on, low CPU off, Balanced, beam default 4,
  threads Auto, theme System, app language English).
- **Credit**: Settings footer shows “Sample app by Abbas Naqdi” with `github.com/abbasnaqdi` link.
- **Tests/screenshots**: sample instrumentation grew to 27 tests (pinned language order, theme
  toggle, copy/share callbacks, copied state, settings info dialogs, new controls, Persian↔English
  activity language switch, clearModels/retryPrepare). Coverage rose to 90.31% line / 62.41% branch /
  86.04% method / 88.20% instruction. Screenshots 01–11 regenerated on the API 34 emulator including
  dark mode, Persian UI/settings, pinned language sheet, copy/share toolbar and recording.
- **Version**: sample 1.1.0 (versionCode 2), library release files 1.1.0; direct downloads in
  `releases/` updated to APK/AAR/JAR 1.1.0 + `SHA256SUMS`. Release APK installed and verified on the
  emulator (default English, theme toggle, Persian transcription, Copy → “Copied!”).
