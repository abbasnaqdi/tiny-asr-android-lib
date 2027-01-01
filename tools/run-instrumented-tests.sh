#!/usr/bin/env bash
# Push model/sample fixtures to the connected emulator/device and run instrumented tests.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ADB="${ADB:-adb}"
if ! "$ADB" get-state >/dev/null 2>&1; then echo "No Android device/emulator connected (adb get-state failed)" >&2; exit 1; fi
python3 "$ROOT/tools/prepare_device_assets.py" --out "$ROOT/build/device-assets"
"$ADB" shell "rm -rf /data/local/tmp/tinyasr && mkdir -p /data/local/tmp/tinyasr"
"$ADB" push "$ROOT/build/device-assets/." /data/local/tmp/tinyasr/ >/dev/null
"$ADB" shell "chmod -R a+rX /data/local/tmp/tinyasr"
OLD_WIN="$("$ADB" shell settings get global window_animation_scale | tr -d '\r')"
OLD_TRANS="$("$ADB" shell settings get global transition_animation_scale | tr -d '\r')"
OLD_ANIM="$("$ADB" shell settings get global animator_duration_scale | tr -d '\r')"
restore_anim() {
  "$ADB" shell "settings put global window_animation_scale ${OLD_WIN:-1}; settings put global transition_animation_scale ${OLD_TRANS:-1}; settings put global animator_duration_scale ${OLD_ANIM:-1}" >/dev/null 2>&1 || true
}
trap restore_anim EXIT
"$ADB" shell "settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0" || true
"$ADB" shell "pm revoke com.tinyasr.android.test android.permission.RECORD_AUDIO" >/dev/null 2>&1 || true
cd "$ROOT"
TASKS="${TASKS:-:library:connectedDebugAndroidTest :sample:connectedDebugAndroidTest}"
"${GRADLE:-$ROOT/gradlew}" $TASKS --console=plain "$@"
