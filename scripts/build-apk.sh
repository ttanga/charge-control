#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
command -v gradle >/dev/null
command -v java >/dev/null
export ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
version="${1:-}"
if [[ $# -ne 1 || ! "$version" =~ ^(0|[1-9][0-9]{0,3})\.(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})$ ]]; then
    echo "Usage: bash scripts/build-apk.sh MAJOR.MINOR.PATCH" >&2
    exit 1
fi
IFS=. read -r major minor patch <<< "$version"
code=$((major * 1000000 + minor * 1000 + patch))
(( code >= 1 && code <= 2100000000 )) || exit 1
export CC_VERSION_NAME="$version" CC_VERSION_CODE="$code"
key_dir="$HOME/.android/charge-control-signing"
export CC_KEYSTORE_FILE="$key_dir/charge-control.jks"
test -r "$CC_KEYSTORE_FILE" && test -s "$key_dir/password.txt" || { echo "Permanent release key or password missing" >&2; exit 1; }
export CC_KEYSTORE_PASSWORD="$(cat "$key_dir/password.txt")"
export CC_KEY_PASSWORD="$CC_KEYSTORE_PASSWORD" CC_KEY_ALIAS=charge-control
test -n "$CC_KEYSTORE_PASSWORD"
gradle --no-daemon :app:assembleRelease
apk=app/build/outputs/apk/release/app-release.apk
test -f "$apk"
signer="$ANDROID_HOME/build-tools/35.0.0/apksigner"
if [[ ! -x "$signer" ]]; then
    signer="$(find "$ANDROID_HOME/build-tools" -name apksigner -type f | sort | tail -n 1)"
fi
test -x "$signer"
"$signer" verify --print-certs "$apk"
echo "$apk"
