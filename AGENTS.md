# Development rules

- Work on develop; publish from main only after approval.
- APK version is supplied at release dispatch. Daemon version is independent in daemon/VERSION.
- Agents must update daemon/VERSION without a separate user request when runtime Go code, supervisor, installer or service build behavior changes relative to the last published service. PATCH for fixes, MINOR for compatible features, MAJOR for incompatible API changes. Keep one bump per unreleased change set; do not bump for UI-only, tests or documentation.
- Keep tests alongside implementation; distinguish unrun tests from passing tests.
- Never deploy to a phone or publish a release without approval.
- Telegram credentials must remain device-local, root-private, never in source, logs or status responses. Provide bot token, private chat ID, separate notification/control toggles and connection test in UI.

- First release uses clean installation only. No migration from 1.0.x. Disable legacy charge control before uninstalling the old APK. Preserve configuration only across updates of the new daemon.
