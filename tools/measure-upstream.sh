#!/usr/bin/env bash
# Measure upstream TinyASR static library (libtinyasr.a) sizes built with the C API for host + Android ABIs.
# Outputs JSON to build/reports/upstream-sizes.json. Uses a temporary target dir (removed afterwards).
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CARGO="${CARGO:-$HOME/.cargo/bin/cargo}"
[ -x "$CARGO" ] || CARGO="$(command -v cargo)"
export PATH="$(dirname "$CARGO"):$PATH"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Archive/Other/AndroidSDK}"
NDK_VERSION="${NDK_VERSION:-28.2.13676358}"
[ -d "$ANDROID_HOME/ndk/$NDK_VERSION" ] || NDK_VERSION="$(ls -1 "$ANDROID_HOME/ndk" | sort -V | tail -1)"
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/$NDK_VERSION"
export ANDROID_NDK_ROOT="$ANDROID_NDK_HOME"
UP="$ROOT/native/third_party/tinyasr"
TMP="${TMPDIR:-/tmp}/tinyasr-upstream-measure"
rm -rf "$TMP"; mkdir -p "$TMP"
cd "$UP"
echo "==> Building upstream staticlib (host x86_64, --features c-api)"
CARGO_TARGET_DIR="$TMP" "$CARGO" build --release --features c-api >/tmp/tinyasr-upstream-host.log 2>&1 || { tail -30 /tmp/tinyasr-upstream-host.log; exit 1; }
HOST_A="$TMP/release/libtinyasr.a"
declare -A SIZES
SIZES[host_x86_64]=$(stat -c%s "$HOST_A")
for pair in "arm64-v8a:aarch64-linux-android" "armeabi-v7a:armv7-linux-androideabi" "x86_64:x86_64-linux-android"; do
  abi="${pair%%:*}"; target="${pair##*:}"
  echo "==> Building upstream staticlib ($abi, --features c-api)"
  extra=""; [ "$abi" = "armeabi-v7a" ] && extra=" -C target-feature=+neon"
  RUSTFLAGS="${extra}" CARGO_TARGET_DIR="$TMP" "$CARGO" ndk -t "$abi" -P 26 build --release --features c-api >/tmp/tinyasr-upstream-$abi.log 2>&1 || {
    tail -30 /tmp/tinyasr-upstream-$abi.log; exit 1; }
  A="$TMP/$target/release/libtinyasr.a"
  SIZES[$abi]=$(stat -c%s "$A")
done
mkdir -p "$ROOT/build/reports"
python3 - "$ROOT/build/reports/upstream-sizes.json" "${SIZES[host_x86_64]}" "${SIZES[arm64-v8a]}" "${SIZES[armeabi-v7a]}" "${SIZES[x86_64]}" <<'PY'
import json,sys
p=sys.argv[1]
data={"source":"native/third_party/tinyasr (c2e03f2), cargo build --release --features c-api",
      "sizes":{"host_x86_64":int(sys.argv[2]),"arm64-v8a":int(sys.argv[3]),"armeabi-v7a":int(sys.argv[4]),"x86_64":int(sys.argv[5])}}
json.dump(data, open(p,"w"), indent=1)
print("upstream sizes:", data["sizes"])
PY
rm -rf "$TMP"
rm -f "$UP/Cargo.lock"
