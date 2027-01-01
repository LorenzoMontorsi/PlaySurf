#!/usr/bin/env bash
# Builds the PlaySurf APK around the native libraries scripts/build-core.sh staged.
#
#   scripts/build-apk.sh [debug|release]
#
# Writes dist/PlaySurf-<version>-<type>.apk. Needs ANDROID_HOME (or android/local.properties)
# and JDK 17+. Runs on Windows (Git Bash) or Linux.
set -euo pipefail
REPO="$(cd "$(dirname "$0")/.." && pwd)"
TYPE="${1:-release}"
LIBS="$REPO/android/app/src/main/jniLibs/arm64-v8a"
for f in libarmsx3-core.so libarmsx3-jni.so; do
    [ -f "$LIBS/$f" ] || { echo "missing $LIBS/$f: run scripts/build-core.sh first" >&2; exit 1; }
done
cap() { printf '%s%s' "$(tr '[:lower:]' '[:upper:]' <<< "${1:0:1}")" "${1:1}"; }
cd "$REPO/android"
./gradlew --no-daemon "assemble$(cap "$TYPE")"
VERSION=$(sed -n 's/^val appVersion = "\(.*\)"/\1/p' app/build.gradle.kts | head -1)
mkdir -p "$REPO/dist"
cp app/build/outputs/apk/"$TYPE"/*.apk "$REPO/dist/PlaySurf-$VERSION-$TYPE.apk"
ls -lh "$REPO/dist/PlaySurf-$VERSION-$TYPE.apk"
