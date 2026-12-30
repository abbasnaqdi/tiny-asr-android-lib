#!/usr/bin/env bash
# Build the native library for every supported Android ABI and verify the ELF outputs.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
for abi in arm64-v8a armeabi-v7a x86_64; do
  "$ROOT/tools/build-native.sh" "$abi"
done
"$ROOT/tools/verify-native.sh"
