#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
command -v gradle >/dev/null
command -v java >/dev/null
if [[ -z "${ANDROID_HOME:-}" && -n "${ANDROID_SDK_ROOT:-}" ]]; then
    export ANDROID_HOME="$ANDROID_SDK_ROOT"
fi
if [[ $# -eq 0 ]]; then set -- :app:assembleDebug; fi
gradle --no-daemon "$@"
