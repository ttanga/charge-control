# Telegram stage 1
Root-private telegram.json, redacted get_telegram and set_telegram IPC. Watchdog events queued in memory (64 entries), retried every five seconds. No token in error messages. Queue does not survive restart. UI, connection test IPC and long polling commands remain to be implemented. No tests run.
