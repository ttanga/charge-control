#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
VERSION=8.13
CACHE="${GRADLE_USER_HOME:-$HOME/.gradle}/charge-control-tools"
DIST="$CACHE/gradle-$VERSION"
if [[ ! -x "$DIST/bin/gradle" ]]; then
    mkdir -p "$CACHE"
    TMP="$(mktemp -d "$CACHE/download.XXXXXX")"
    trap 'rm -rf "$TMP"' EXIT
    URL="https://services.gradle.org/distributions/gradle-$VERSION-bin.zip"
    curl -fsSL --retry 3 "$URL" -o "$TMP/gradle.zip"
    curl -fsSL --retry 3 "$URL.sha256" -o "$TMP/checksum"
    EXPECTED="$(tr -d '[:space:]' < "$TMP/checksum")"
    [[ "$EXPECTED" =~ ^[a-fA-F0-9]{64}$ ]]
    (cd "$TMP"; printf '%s  gradle.zip\n' "$EXPECTED" | shasum -a 256 -c -)
    unzip -q "$TMP/gradle.zip" -d "$TMP"
    mv "$TMP/gradle-$VERSION" "$DIST"
fi
if [[ "$(uname -s)" == Darwin ]]; then
    JAVA_HOME="$(/usr/libexec/java_home -v 17)" || { echo "Install JDK 17 (e.g. brew install --cask temurin@17)" >&2; exit 1; }
    export JAVA_HOME
    export PATH="$JAVA_HOME/bin:$PATH"
    export ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
fi
if [[ $# -eq 0 ]]; then set -- :app:assembleDebug; fi
"$DIST/bin/gradle" --no-daemon "$@"
