#!/usr/bin/env bash
# Build libtinyasr.so for one Android ABI with cargo-ndk into library/src/main/jniLibs/<abi>/.
# Usage: tools/build-native.sh <arm64-v8a|armeabi-v7a|x86_64>
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ABI="${1:?usage: build-native.sh <arm64-v8a|armeabi-v7a|x86_64>}"
case "$ABI" in
  arm64-v8a|armeabi-v7a|x86_64) ;;
  *) echo "Unsupported ABI: $ABI (supported: arm64-v8a armeabi-v7a x86_64)" >&2; exit 2 ;;
esac
CARGO="${CARGO:-$HOME/.cargo/bin/cargo}"
if [ ! -x "$CARGO" ]; then CARGO="$(command -v cargo)"; fi
export PATH="$(dirname "$CARGO"):$PATH"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Archive/Other/AndroidSDK}"
NDK_VERSION="${NDK_VERSION:-28.2.13676358}"
if [ ! -d "$ANDROID_HOME/ndk/$NDK_VERSION" ]; then
  NDK_VERSION="$(ls -1 "$ANDROID_HOME/ndk" | sort -V | tail -1)"
fi
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/$NDK_VERSION"
export ANDROID_NDK_ROOT="$ANDROID_NDK_HOME"
echo "==> Building $ABI with $( "$CARGO" --version ) / $( "$(dirname "$CARGO")/rustc" --version ) / NDK $NDK_VERSION"
OUT="$ROOT/library/src/main/jniLibs"
cd "$ROOT/native"
# Android 15+ requires 16 KB page alignment for 64-bit ABIs; NDK r28 links that way when asked.
# armv7 needs NEON enabled explicitly: the Rust armv7-linux-androideabi target does not enable it by default,
# while upstream's Android arm kernels use NEON intrinsics/assembly (all modern Android armv7 devices have NEON).
EXTRA=""
if [ "$ABI" = "armeabi-v7a" ]; then EXTRA=" -C target-feature=+neon"; fi
RUSTFLAGS="${RUSTFLAGS:-} -C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-Wl,-z,common-page-size=16384$EXTRA" \
  "$CARGO" ndk -t "$ABI" -P 26 -o "$OUT" build --release --locked
# cargo-ndk can copy a standalone TinyTranslate cdylib as well; the JNI wrapper links it into
# libtinyasr.so, so the extra .so is redundant and must not be packaged.
rm -f "$OUT/$ABI/libtinytranslate.so"
ls -lh "$OUT/$ABI/libtinyasr.so"
