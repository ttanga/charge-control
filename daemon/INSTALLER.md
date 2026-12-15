# Installer backend

The installer is packaged as an asset. It is not yet called by the Android UI. The future privileged bootstrap must copy the trusted assets to a root-owned 0700 staging directory and supply the trusted package UID, expected binary hash and migration limits/enabled state. Do not run manually on a production phone yet.

The backend preserves existing configuration, replaces the legacy hook, starts the supervisor, checks the reported build ID and attempts rollback on failure. Root staging, supervisor hash verification, crash-safe rollback, live IPC verification (rather than offline CLI fallback), and SELinux/device testing remain integration requirements.
