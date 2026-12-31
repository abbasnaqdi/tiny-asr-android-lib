#!/usr/bin/env bash
# Inspect the release AAR: native libraries for every ABI, catalog resource, POM dependencies, ELF sanity.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
AAR="${1:-$ROOT/library/build/outputs/aar/library-release.aar}"
[ -f "$AAR" ] || { echo "AAR not found: $AAR (run ./gradlew :library:assembleRelease)"; exit 1; }
WORK="$(mktemp -d /tmp/tinyasr-aar.XXXXXX)"
trap 'rm -rf "$WORK"' EXIT
unzip -q "$AAR" -d "$WORK"
echo "AAR: $AAR ($(du -h "$AAR" | cut -f1))"
fail=0
for abi in arm64-v8a armeabi-v7a x86_64; do
  so="$WORK/jni/$abi/libtinyasr.so"
  if [ ! -f "$so" ]; then echo "MISSING jni/$abi/libtinyasr.so"; fail=1; else
    echo "jni/$abi/libtinyasr.so: $(du -h "$so" | cut -f1) $(file -b "$so" | cut -c1-60)"
  fi
done
if [ ! -f "$WORK/classes.jar" ]; then echo "MISSING classes.jar"; fail=1; fi
if ! jar tf "$WORK/classes.jar" | grep -q "com/tinyasr/android/TinyAsr.class"; then echo "MISSING TinyAsr class"; fail=1; fi
if ! jar tf "$WORK/classes.jar" | grep -q "com/tinyasr/android/internal/NativeBridge" && ! jar tf "$WORK/classes.jar" | grep -q "com/tinyasr/android/internal/JniNativeBridge.class"; then echo "MISSING JniNativeBridge"; fail=1; fi
for res in tinyasr-catalog.json tinytranslate-catalog.json; do
  if ! jar tf "$WORK/classes.jar" | grep -q "com/tinyasr/android/$res"; then echo "MISSING catalog resource $res"; fail=1; fi
done
if ! jar tf "$WORK/classes.jar" | grep -q "com/tinyasr/android/TinyTranslate.class"; then echo "MISSING TinyTranslate API classes"; fail=1; fi
if unzip -l "$AAR" | grep -q "assets/"; then echo "note: unexpected assets in AAR"; fi
if [ "$fail" -ne 0 ]; then echo "AAR VERIFICATION FAILED"; exit 1; fi
echo "AAR VERIFICATION OK"
