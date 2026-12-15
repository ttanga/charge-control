#!/bin/bash
set -euo pipefail
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
[[ -d "$sdk/ndk" ]] || exit 0
lock="$sdk/.charge-control-ndk.lock"
if ! mkdir "$lock" 2>/dev/null; then echo "NDK busy; skipping cleanup"; exit 0; fi
trap 'rmdir "$lock"' EXIT
# Other Android projects do not participate in our lock; skip if tools appear active.
if pgrep -f 'GradleDaemon|GradleWrapperMain|sdkmanager|aarch64-linux-android.*clang|ninja|ndk-build|cmake' >/dev/null; then
  echo "Android/native build tools active; skipping cleanup"; exit 0
fi
for dir in "$sdk"/ndk/*; do
  [[ -d "$dir" && ! -L "$dir" ]] || continue
  [[ "${dir##*/}" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || continue
  du -sh "$dir"
  rm -rf -- "$dir"
  echo "Removed $dir"
done
