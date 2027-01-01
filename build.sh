#!/usr/bin/env bash
# One-command build & distribution script for TinyASR Android.
#   ./build.sh [--version 1.0.0] [--skip-tests] [--skip-native] [--skip-upstream-measure] [--skip-bundled]
# Steps: catalog check -> host + Android native builds + ELF verify -> tests -> release AAR ->
#        distribution AAR variants (universal, per-ABI, bundled fa/en/auto) -> docs/ARTIFACT_SIZES.md
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT"
VERSION="${VERSION_NAME:-1.0.0}"
SKIP_TESTS=0; SKIP_NATIVE=0; SKIP_UPSTREAM=0; SKIP_BUNDLED=0
while [ $# -gt 0 ]; do
  case "$1" in
    --version) VERSION="$2"; shift 2 ;;
    --skip-tests) SKIP_TESTS=1; shift ;;
    --skip-native) SKIP_NATIVE=1; shift ;;
    --skip-upstream-measure) SKIP_UPSTREAM=1; shift ;;
    --skip-bundled) SKIP_BUNDLED=1; shift ;;
    -h|--help) sed -n '2,6p' "$0"; exit 0 ;;
    *) echo "Unknown option: $1 (see --help)" >&2; exit 2 ;;
  esac
done
export PATH="$HOME/.cargo/bin:$PATH"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Archive/Other/AndroidSDK}"
export ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:-$ANDROID_HOME}"
export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk-amd64}"
echo "==> TinyASR Android build $VERSION"
if [ -d "${TINYASR_UPSTREAM:-$HOME/Sandbox/tinyasr}" ] && command -v python3 >/dev/null; then
  echo "==> Checking catalog against upstream models + pinned Hugging Face metadata"
  python3 tools/build_catalog.py --upstream "${TINYASR_UPSTREAM:-$HOME/Sandbox/tinyasr}" --check catalog/tinyasr-catalog.json
  python3 tools/build_catalog.py --check-upstream catalog/tinyasr-catalog.json || echo "note: HF upstream check skipped/failed (network?)"
fi
python3 tools/build_translate_catalog.py --verify
python3 tools/build_update_manifest.py --check
if [ "$SKIP_NATIVE" -eq 0 ]; then
  echo "==> Building host + Android native libraries"
  tools/build-host-native.sh
  tools/build-all-abis.sh
fi
if [ "$SKIP_TESTS" -eq 0 ]; then
  echo "==> Running JVM unit tests + Rust tests"
  ./gradlew :library:testDebugUnitTest :sample:testDebugUnitTest --console=plain
  (cd native && cargo test --locked --lib)
fi
if [ "$SKIP_UPSTREAM" -eq 0 ] && [ ! -f build/reports/upstream-sizes.json ]; then
  echo "==> Measuring upstream libtinyasr.a sizes (host + 3 ABIs)"
  tools/measure-upstream.sh
fi
echo "==> Assembling release AAR"
./gradlew :library:assembleRelease -PVERSION_NAME="$VERSION" --console=plain
tools/verify-aar.sh
echo "==> Creating distribution variants"
ARGS=(--version "$VERSION" --aar library/build/outputs/aar/library-release.aar --dist "dist/$VERSION")
[ "$SKIP_BUNDLED" -eq 1 ] && ARGS+=(--skip-bundled)
python3 tools/make_dist.py "${ARGS[@]}"
echo "==> Done. Artifacts: dist/$VERSION/"
ls -lh "dist/$VERSION/"
