#!/usr/bin/env bash
# Local verification gate (used by the optional .githooks/pre-push hook and before releases).
# Usage: tools/release_gate.sh [--quick|--full]
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
MODE="${1:---full}"
export PATH="$HOME/.cargo/bin:$PATH"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Archive/Other/AndroidSDK}"
export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk-amd64}"
cd "$ROOT"
echo "==> release gate ($MODE): manifest check"
python3 tools/build_update_manifest.py --check
python3 tools/build_translate_catalog.py --verify
echo "==> Rust unit tests"
(cd native && cargo test --locked --lib --offline)
echo "==> Kotlin JVM unit tests"
./gradlew :library:testDebugUnitTest :sample:testDebugUnitTest --console=plain
if [ -f releases/SHA256SUMS ]; then
  echo "==> release checksums"
  (cd releases && sha256sum -c SHA256SUMS)
fi
if [ "$MODE" = "--quick" ]; then
  echo "==> quick gate OK"
  exit 0
fi
echo "==> instrumented tests (library + sample)"
TASKS=":library:connectedDebugAndroidTest :sample:connectedDebugAndroidTest" tools/run-instrumented-tests.sh
echo "==> merged coverage + Rust coverage"
./gradlew :library:jacocoMergedReport :sample:jacocoMergedReport --console=plain
tools/rust-coverage.sh >/tmp/rust-coverage.log
python3 tools/coverage_summary.py --gate --modules library,sample,rust
echo "==> native + AAR verification"
tools/verify-native.sh
LATEST_AAR="$(ls -1t releases/nava-android-*.aar releases/tinyasr-android-*.aar 2>/dev/null | head -1 || true)"
if [ -n "$LATEST_AAR" ]; then tools/verify-aar.sh "$LATEST_AAR"; fixtures_dir="$ROOT/build/device-assets/models"; fi
echo "==> full release gate OK"
