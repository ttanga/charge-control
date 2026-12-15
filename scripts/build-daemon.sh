#!/usr/bin/env bash
set -euo pipefail
out="${1:?absolute asset output directory required}"
cd "$(dirname "$0")/../daemon"
version="$(cat VERSION)"
[[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]
mkdir -p "$out/daemon"
export GOTOOLCHAIN=local CGO_ENABLED=0 GOOS=android GOARCH=arm64
go build -trimpath -buildvcs=false -ldflags="-s -w -buildid= -X main.version=$version" -o "$out/daemon/chargecontrold" .
if command -v sha256sum >/dev/null; then hash="$(sha256sum "$out/daemon/chargecontrold" | cut -d ' ' -f1)"; else hash="$(shasum -a 256 "$out/daemon/chargecontrold" | cut -d ' ' -f1)"; fi
printf '{"version":"%s","build_id":"%s","api_version":1}\n' "$version" "$hash" > "$out/daemon/manifest.json"
cp ../scripts/daemon-supervisor.sh "$out/daemon/supervisor.sh"
cp ../scripts/install-daemon.sh "$out/daemon/install.sh"
