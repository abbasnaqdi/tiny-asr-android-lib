# Building and Testing

Requirements: Linux x86_64, JDK 21, Android SDK (platforms 37.1, build-tools 37.0.0, platform-tools), Android NDK 28.2.13676358 (r28c), rustup stable (1.101+; `$HOME/.cargo/bin` before `/usr/bin`), `cargo-ndk` 4.1.2, Python 3.10+, ffmpeg (codec fixtures), adb + API 34 x86_64 emulator.

```bash
export PATH="$HOME/.cargo/bin:$PATH"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Archive/Other/AndroidSDK}"

# Optional: pinned models + FLEURS samples for tests
python3 tools/fetch_test_assets.py smoke

# Native: host + 3 Android ABIs (arm64-v8a, armeabi-v7a +NEON, x86_64) + ELF verify
tools/build-host-native.sh
tools/build-all-abis.sh
tools/verify-native.sh

# Rust + Kotlin unit tests
(cd native && cargo test --release --locked)
./gradlew :library:testDebugUnitTest :sample:testDebugUnitTest

# Instrumented tests (library + sample) on emulator
TASKS=":library:connectedDebugAndroidTest :sample:connectedDebugAndroidTest" tools/run-instrumented-tests.sh

# Merged coverage + regression gate
./gradlew :library:jacocoMergedReport :sample:jacocoMergedReport
python3 tools/coverage_summary.py --gate --modules library,sample

# Release AARs / dist variants (universal, per-ABI, bundled fa/en/auto) + sizes doc
./build.sh --version 1.2.0

# Sample release APK (debug-key signed, directly installable) and stage releases/ files
./gradlew :sample:assembleRelease
tools/stage_release_assets.sh 1.2.0
(cd releases && sha256sum -c SHA256SUMS)
```

## Sample app and voice keyboard

```bash
./gradlew :sample:installDebug
adb shell am start -n com.tinyasr.sample/.MainActivity
# Enable the system keyboard (or use Settings → Voice keyboard buttons):
adb shell ime enable com.tinyasr.sample/.ime.VoiceImeService
adb shell ime set com.tinyasr.sample/.ime.VoiceImeService
adb shell ime list -s
```

Keyboard features: one warm Fast-preset engine (greedy beam 1 + low-CPU live), classic Views (no Compose), live composing text into the focused field, Copy while listening, Clear, language cycle Auto/EN/FA, Backspace/Space/Enter/Hide. Models are shared with the main app (`filesDir/models`), downloaded by the sample repository. Microphone permission is requested from the TinyASR app once.

## Release without GitHub Actions

`.github/workflows/` was removed (account billing lock; no Actions/payment used). Release files are committed under `releases/` for direct download; a GitHub Release object can be created manually in the web UI or with `GH_TOKEN=... tools/publish_github_release.sh 1.2.0 v1.2.0` (free fine-grained PAT, Contents: Read and write). See `docs/PUBLISHING.md`.
