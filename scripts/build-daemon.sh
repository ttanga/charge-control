#!/usr/bin/env bash
set -euo pipefail
out="${1:?absolute asset output directory required}"
cd "$(dirname "$0")/../daemon"
version="$(cat VERSION)"
[[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]
mkdir -p "$out/daemon"
# Use Android libc getaddrinfo rather than the standalone Go DNS resolver.
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
ndk="${ANDROID_NDK_HOME:-$sdk/ndk/27.2.12479018}"
case "$(uname -s)" in
  Darwin) host=darwin-x86_64 ;;
  Linux) host=linux-x86_64 ;;
  *) echo "Unsupported NDK build host" >&2; exit 1 ;;
esac
export CC="$ndk/toolchains/llvm/prebuilt/$host/bin/aarch64-linux-android28-clang"
# Coordinate with the macOS cleanup job for the entire native build.
if [[ "$(uname -s)" == Darwin ]]; then
  lock="$sdk/.charge-control-ndk.lock"
  mkdir "$lock" 2>/dev/null || { echo "NDK busy (build or cleanup): $lock" >&2; exit 1; }
  trap 'rmdir "$lock"' EXIT
fi
if [[ ! -x "$CC" ]]; then
  if [[ "$ndk" != "$sdk/ndk/27.2.12479018" ]]; then
    echo "Invalid custom NDK path: $ndk" >&2; exit 1
  fi
  manager="$sdk/cmdline-tools/latest/bin/sdkmanager"
  if [[ ! -x "$manager" ]]; then
    manager="$(find "$sdk/cmdline-tools" -path '*/bin/sdkmanager' -type f | head -n 1)"
  fi
  test -x "$manager" || { echo "Android sdkmanager missing" >&2; exit 1; }
  echo "Installing Android NDK 27.2.12479018..."
  "$manager" --sdk_root="$sdk" "ndk;27.2.12479018"
fi
test -x "$CC" || { echo "NDK compiler missing after installation" >&2; exit 1; }
export GOTOOLCHAIN=local CGO_ENABLED=1 GOOS=android GOARCH=arm64
go build -tags netcgo -trimpath -buildvcs=false -ldflags="-s -w -buildid= -X main.version=$version" -o "$out/daemon/chargecontrold" .
if command -v sha256sum >/dev/null; then hash="$(sha256sum "$out/daemon/chargecontrold" | cut -d ' ' -f1)"; else hash="$(shasum -a 256 "$out/daemon/chargecontrold" | cut -d ' ' -f1)"; fi
printf '{"version":"%s","build_id":"%s","api_version":1}\n' "$version" "$hash" > "$out/daemon/manifest.json"
cp ../scripts/daemon-supervisor.sh "$out/daemon/supervisor.sh"
cp ../scripts/install-daemon.sh "$out/daemon/install.sh"
