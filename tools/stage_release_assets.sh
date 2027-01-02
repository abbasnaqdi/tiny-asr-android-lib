#!/usr/bin/env bash
# Stage the 4 release files into releases/ for direct download from the public repo (no GitHub
# Actions / billing required): sample APK, universal AAR, classes/catalog JAR, SHA256SUMS.
# This script does NOT compile anything; build first with ./build.sh and
# ./gradlew :sample:assembleRelease. Usage: tools/stage_release_assets.sh [version]
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VERSION="${1:-1.0.0}"
DIST="$ROOT/dist/$VERSION"
APK="$ROOT/sample/build/outputs/apk/release/sample-release.apk"
OUT="$ROOT/releases"
[ -f "$DIST/tinyasr-android-$VERSION.aar" ] || { echo "missing $DIST/tinyasr-android-$VERSION.aar; run ./build.sh"; exit 1; }
[ -f "$APK" ] || { echo "missing $APK; run ./gradlew :sample:assembleRelease"; exit 1; }
mkdir -p "$OUT"
rm -f "$OUT"/tinyasr-*.apk "$OUT"/tinyasr-*.aar "$OUT"/tinyasr-*.jar "$OUT"/nava-*.apk "$OUT"/nava-*.aar "$OUT"/nava-*.jar "$OUT/SHA256SUMS"
cp "$APK" "$OUT/nava-sample-$VERSION.apk"
cp "$DIST/tinyasr-android-$VERSION.aar" "$OUT/nava-android-$VERSION.aar"
# Classes (and catalog resource) JAR extracted from the universal AAR; native .so stay in the AAR.
unzip -p "$DIST/tinyasr-android-$VERSION.aar" classes.jar > "$OUT/nava-android-$VERSION.jar"
jar tf "$OUT/nava-android-$VERSION.jar" | grep -q "com/tinyasr/android/TinyAsr.class" || { echo "JAR missing TinyAsr.class"; exit 1; }
jar tf "$OUT/nava-android-$VERSION.jar" | grep -q "com/tinyasr/android/tinyasr-catalog.json" || { echo "JAR missing catalog resource"; exit 1; }
(cd "$OUT" && sha256sum nava-* > SHA256SUMS)
echo "Staged release $VERSION into $OUT:"
ls -lh "$OUT"/nava-* "$OUT/SHA256SUMS"
