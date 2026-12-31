#!/usr/bin/env bash
# Verify committed/packaged native libraries: ELF machine, API level, NEEDED libs, JNI symbols,
# 16 KB page alignment and size.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Archive/Other/AndroidSDK}"
NDK_VERSION="${NDK_VERSION:-28.2.13676358}"
[ -d "$ANDROID_HOME/ndk/$NDK_VERSION" ] || NDK_VERSION="$(ls -1 "$ANDROID_HOME/ndk" | sort -V | tail -1)"
READELF="$ANDROID_HOME/ndk/$NDK_VERSION/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
NM="$ANDROID_HOME/ndk/$NDK_VERSION/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-nm"
JNI_DIR="$ROOT/library/src/main/jniLibs"
EXPECTED_SYMBOLS="$( { grep -o 'Java_com_tinyasr_android_internal_JniNativeBridge_[A-Za-z0-9_]*' "$ROOT/native/src/jni_api.rs"; grep -o 'Java_com_tinyasr_android_internal_JniTranslateBridge_[A-Za-z0-9_]*' "$ROOT/native/src/translate_jni.rs"; } | sort -u)"
fail=0
check_abi() {
  local abi="$1" machine_re="$2" file="$JNI_DIR/$1/libtinyasr.so"
  if [ ! -f "$file" ]; then echo "MISSING: $file"; fail=1; return; fi
  local hdr; hdr="$("$READELF" -h "$file")"
  echo "$hdr" | grep -Eq "$machine_re" || { echo "FAIL $abi: wrong machine"; fail=1; }
  # API level recorded in .note.android.ident (API <= 26 preferred)
  local api; api="$("$READELF" --notes "$file" 2>/dev/null | grep -A2 'Android' | grep -o 'API level: [0-9]*' | head -1 || true)"
  echo "$abi: $(basename "$file") $(du -h "$file" | cut -f1) | $(echo "$hdr" | grep Machine | sed 's/^ *//') | $api"
  # NEEDED: only bionic libc/libm/libdl
  local needed; needed="$("$READELF" -d "$file" | grep NEEDED | sed 's/.*\[\(.*\)\]/\1/' | sort -u | tr '\n' ' ')"
  echo "  NEEDED: $needed"
  for lib in $needed; do case "$lib" in libc.so|libm.so|libdl.so) ;; *) echo "  FAIL unexpected NEEDED $lib"; fail=1;; esac; done
  # JNI symbols: all expected, no undefined Java_ symbols
  local defined; defined="$("$NM" -D --defined-only "$file" | awk '{print $NF}' | grep '^Java_com_tinyasr_android_' | sort -u)"
  while IFS= read -r sym; do
    [ -z "$sym" ] && continue
    echo "$defined" | grep -qx "$sym" || { echo "  FAIL missing JNI symbol $sym"; fail=1; }
  done <<< "$EXPECTED_SYMBOLS"
  local undef; undef="$("$NM" -D -u "$file" | grep 'Java_com_tinyasr' || true)"
  [ -z "$undef" ] || { echo "  FAIL undefined Java symbols: $undef"; fail=1; }
  local count; count="$(echo "$defined" | grep -c . || true)"
  echo "  JNI exports: $count"
  local exported; exported="$("$NM" -D --defined-only "$file" | awk '{print $NF}' | grep -v '^Java_com_tinyasr_android_' | grep -v '^_' | head -5 | tr '\n' ' ' || true)"
  echo "  other exports (sample): $exported"
  # 16 KB page alignment for LOAD segments (required by Android 15+ on 64-bit)
  case "$abi" in
    arm64-v8a|x86_64)
      local aligns; aligns="$("$READELF" -l "$file" | awk '/LOAD/{print $NF}' | sort -u | tr '\n' ' ')"
      echo "  LOAD align: $aligns"
      echo "$aligns" | grep -q '0x4000' || { echo "  FAIL: LOAD segments are not 16 KB aligned"; fail=1; }
      ;;
  esac
  # ensure stripped debug info is absent from symtab (only dynsym needed)
  if "$READELF" -S "$file" | grep -q '\.symtab'; then echo "  note: .symtab present"; fi
}
check_abi arm64-v8a 'Machine: *AArch64'
check_abi armeabi-v7a 'Machine: *ARM'
check_abi x86_64 'Machine: *Advanced Micro Devices X86-64'
if [ "$fail" -ne 0 ]; then echo "NATIVE VERIFICATION FAILED"; exit 1; fi
echo "NATIVE VERIFICATION OK for arm64-v8a, armeabi-v7a, x86_64"
