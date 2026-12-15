# APK packaging and installation contract

Gradle preBuild generates daemon/chargecontrold, daemon/manifest.json and daemon/supervisor.sh assets. Go 1.23.12 is pinned in CI; use the same toolchain locally for reproducibility. APK version is independent of daemon/VERSION. Compare embedded build_id against the running daemon version response; no update when equal. A changed compiler or supervisor may require a separate packaging revision; binary hash alone does not cover supervisor changes.

Installer (next implementation step): obtain trusted application UID, stage assets in app-private storage, verify hash as root, stop legacy hook and supervisor safely, preserve configuration, atomically replace binary, install supervisor in Magisk service.d, start and verify IPC version/build_id, rollback on failure. Never execute an unverified staged binary. Do not deploy this intermediate commit to a phone.

The supervisor requires Magisk BusyBox flock and a root-owned state directory. Its compatibility and process lifecycle are not yet verified.
