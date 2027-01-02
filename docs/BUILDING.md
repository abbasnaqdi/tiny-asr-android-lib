# Building and Testing

Requirements: Linux x86_64, JDK 21, Android SDK (platforms 37.1, build-tools 37.0.0, platform-tools), Android NDK 28.2.13676358 (r28c), rustup stable (1.101+; `$HOME/.cargo/bin` before `/usr/bin`), `cargo-ndk` 4.1.2, Python 3.10+, ffmpeg (codec fixtures), adb + API 34 x86_64 emulator.

```bash
export PATH="$HOME/.cargo/bin:$PATH"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Archive/Other/AndroidSDK}"

# Optional: pinned speech models + FLEURS samples + TinyTranslate packs (core + fa/en) for tests
python3 tools/fetch_test_assets.py smoke  # models + en/fa/ca samples
python3 tools/fetch_test_assets.py translate fa en

# Verify static catalogs offline
python3 tools/build_catalog.py --check catalog/tinyasr-catalog.json
python3 tools/build_translate_catalog.py --verify
python3 tools/build_update_manifest.py --check   # verifies catalog/model-update-manifest.json matches both catalogs

# Native: host + 3 Android ABIs (arm64-v8a, armeabi-v7a +NEON, x86_64) + ELF verify (35 JNI exports)
tools/build-host-native.sh
tools/build-all-abis.sh
tools/verify-native.sh

# Rust + Kotlin unit tests
(cd native && cargo test --locked --lib)
./gradlew :library:testDebugUnitTest :sample:testDebugUnitTest

# Instrumented tests (library + sample) on emulator
TASKS=":library:connectedDebugAndroidTest :sample:connectedDebugAndroidTest" tools/run-instrumented-tests.sh

# Merged coverage + regression gate (and Rust llvm-cov optionally)
./gradlew :library:jacocoMergedReport :sample:jacocoMergedReport
python3 tools/coverage_summary.py --gate --modules library,sample,rust
tools/rust-coverage.sh

# Release AARs / dist variants (universal, per-ABI, bundled fa/en/auto) + sizes doc
./build.sh --version 1.10.0

# Sample release APK (debug-key signed, directly installable) and stage releases/ files
./gradlew :sample:assembleRelease
tools/stage_release_assets.sh 1.10.0
(cd releases && sha256sum -c SHA256SUMS)
```

## Sample app, translation & voice keyboard

```bash
./gradlew :sample:installDebug
adb shell am start -n com.tinyasr.sample/.MainActivity
# Enable the system keyboard (or use Settings → Voice keyboard buttons):
adb shell ime enable com.tinyasr.sample/.ime.VoiceImeService
adb shell ime set com.tinyasr.sample/.ime.VoiceImeService
adb shell ime list -s
```

- **Gboard-style Compose keyboard:** one warm Fast-preset ASR engine (greedy beam 1 + low-CPU live), large 50dp
  keys, optional top number row (persisted, toggle in keyboard options or app settings), English QWERTY +
  Shift/Caps, Persian layout, numbers/symbols pages, hold-to-delete backspace that cancels active dictation,
  Space/Enter/mic key, all-94-language voice picker + Auto, Copy/Clear, no brand text and no duplicate preview.
- **Optional translation:** toolbar `A文` toggle + target picker (82 TinyTranslate languages + Auto opposite),
  persisted; completed utterances are translated on-device with beam 4 and committed into the focused field.
  Main app Settings also has an optional **Translate transcripts** switch + target sheet; finished transcripts
  show a translation card. Speech and translation models share `filesDir/models`; the app repository downloads
  speech packs from HF and translation packs from the pinned TinyTranslate GitHub commit, verifying double
  SHA-256 and `.meta` receipts. Microphone permission is requested from the TinyASR app once.

## Release without GitHub Actions

`.github/workflows/` was removed (account billing lock; no Actions/payment used). Release files are committed under `releases/` for direct download; a GitHub Release object can be created manually in the web UI or with `GH_TOKEN=... tools/publish_github_release.sh 1.10.0 v1.10.0` (free fine-grained PAT, Contents: Read and write). See `docs/PUBLISHING.md`.


## Local verification gate

`tools/release_gate.sh --quick` runs manifest/catalog checks, Rust + Kotlin unit tests and release checksums.
`tools/release_gate.sh --full` adds connected tests (both modules), merged JaCoCo + Rust coverage gate, and
native/AAR verification. Enable the optional pre-push hook with `git config core.hooksPath .githooks`.
