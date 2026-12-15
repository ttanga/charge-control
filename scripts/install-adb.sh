#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
SERIAL="${1:-}"
if [[ -n "$SERIAL" ]]; then ADB=(adb -s "$SERIAL"); else ADB=(adb); fi
if [[ -f app/build/outputs/apk/debug/app-debug.apk ]]; then
  APK=app/build/outputs/apk/debug/app-debug.apk
else
  echo "No local debug APK. Build using: gradle :app:assembleDebug" >&2
  echo "Or download the signed APK from GitHub Releases and run: adb install -r <file.apk>" >&2
  exit 1
fi
"${ADB[@]}" install -r "$APK"
