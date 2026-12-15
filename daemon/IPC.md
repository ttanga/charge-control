# Local API v1

Abstract Unix stream socket: dev.ttanga.chargecontrol.v1 (Go address @dev.ttanga.chargecontrol.v1).
Android LocalSocket uses Namespace.ABSTRACT without @.
Launch root daemon with --app-uid UID run. Default authorizes root only.
Installer must obtain UID from trusted package manager and refresh it on reinstall.
SO_PEERCRED authenticates the kernel-reported UID; no caller-supplied identity.
One newline-terminated JSON request per connection (max 4096 bytes), one JSON response, then close.
Methods: version, status, get_config, get_logs, set_limits (start and stop integers), enable, disable.
Response: {"ok":true,"data":...} or {"ok":false,"error":"..."}.
CLI forwards commands to running daemon; offline commands retain exclusive lock.
No Telegram configuration yet. SELinux compatibility and real socket authorization require device tests.
