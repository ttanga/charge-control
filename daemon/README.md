# chargecontrold — stage 1

Experimental standalone root controller, not yet integrated into APK or Magisk.
Do not run alongside ACC or the legacy Charge Control boot script/UI.

Build: `cd daemon && CGO_ENABLED=0 GOOS=android GOARCH=arm64 go build -o chargecontrold .`
Host tests: `cd daemon && go test ./...`

Root CLI (manual lab only): init 50 60 (creates disabled configuration without touching hardware), enable, disable, set 50 60, status, run, version.
The run command applies saved intent once, holds an exclusive lock and stays alive until SIGTERM/SIGINT. Other commands require stopping it first; live IPC comes in a later stage. No automatic recovery or boot installation yet. A failed write preserves desired configuration and may leave partially applied thresholds; inspect status before retrying. Never writes charge_disable. No device validation yet.
