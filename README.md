# Charge Control

Current deployed version: **1.0.1**. See [latest release](../../releases/latest) for downloads.

Small root-only Android application for **Google Pixel 3**, using the native Google charger sysfs thresholds rather than ACC. No AndroidX, Compose, third-party runtime libraries or native binaries. Its only ABI target is ARM64 for any native dependencies; pure Java bytecode itself is ABI-independent.

## Tested hardware interface

```
/sys/devices/platform/soc/soc:google,charger/charge_start_level
/sys/devices/platform/soc/soc:google,charger/charge_stop_level
/sys/class/power_supply/maxfg/capacity
/sys/class/power_supply/maxfg/current_now
/sys/class/power_supply/battery/capacity
/sys/class/power_supply/battery/charge_disable
/sys/class/power_supply/usb/current_max
```

The controller writes **stop**, then **start**, verifies both, and installs a small `/data/adb/service.d/charge-control.sh` Magisk boot script. The script retries until sysfs becomes available, then applies the same thresholds without needing the app to remain running. Turning control **off** removes the script and restores **start=0, stop=100**. It verifies the read-back and reports errors explicitly. The app never writes `charge_disable`.

**Important:** ACC must remain disabled. This application is experimental; successful short tests do not prove months of unattended reliability. Verify reconnect and reboot before relying on it. No automatic recovery if root or Magisk boot support is lost.

### Build

Requires JDK 17, Android SDK Platform 36 and Gradle 9.9.1 (AGP 9.1.1). The local build script uses the existing Gradle, Java and Android SDK from the environment without installing another Gradle or JDK.

```sh
VERSION=1.0.1 # Choose an equal or newer version than the installed APK
bash scripts/build-apk.sh "$VERSION"
adb install -r app/build/outputs/apk/release/app-release.apk
```

Or after a successful CI build, download the artifact from [Actions](../../actions). Local script and GitHub Actions both build signed release APKs with application ID `dev.ttanga.chargecontrol`. They can update each other when signed with the same permanent key and the incoming versionCode is equal or higher. The old debug package is separate; turn off its charge control and uninstall it before migrating to release.

### Release signing — permanent Android APK key

On the Mac, the signing setup script stores the permanent Android APK signing key and password in the following directory (not on the Android phone):

- `~/.android/charge-control-signing/charge-control.jks` — private signing keystore.
- `~/.android/charge-control-signing/password.txt` — keystore and key password.
- Key alias: `charge-control`.

These paths are created when the local signing setup script is run. Open the directory with `open ~/.android/charge-control-signing`. Keep a secure backup of both files outside the repository; never commit them or regenerate the key for an existing release. GitHub Actions receives the key and password through repository Secrets only.

Generate a **single permanent keystore** and keep the original and passwords in secure storage. The private key **must not** be committed. Set repository Actions secrets:
`CC_KEYSTORE_B64` (base64 contents of JKS), `CC_KEYSTORE_PASSWORD`, `CC_KEY_ALIAS`, `CC_KEY_PASSWORD`.

In GitHub Actions → Android APK → Run workflow, select `main` and enter a new version in `MAJOR.MINOR.PATCH` format to build, sign, verify and publish a release with the corresponding `v` tag. A version is required for both local and GitHub builds. Local builds do not publish releases. Use the same version for repeated local tests or a higher version when updating an installed newer APK. Builds run only on manual workflow dispatch; pushes, pull requests and tag pushes do not trigger builds or releases. The APK versionName matches the release version; versionCode is MAJOR × 1000000 + MINOR × 1000 + PATCH (minor and patch 0–999, Android versionCode limit 2100000000). Use a new, increasing version for each release. With missing secrets the release job intentionally fails rather than distributing an untrusted or randomly signed APK.

### Installation from GitHub Releases

```sh
(
    set -euo pipefail
    APK_DIR="$(mktemp -d)"
    trap 'rm -rf "$APK_DIR"' EXIT
    gh release download --repo ttanga/charge-control \
        --pattern 'charge-control-*-arm64.apk' --dir "$APK_DIR"
    adb get-state >/dev/null
    adb install -r "$APK_DIR"/charge-control-*-arm64.apk
    adb shell am force-stop dev.ttanga.chargecontrol
    adb shell am start -n dev.ttanga.chargecontrol/.MainActivity
)
```

The script downloads the latest published release without hardcoding a version. Requires the GitHub CLI (`gh`), authentication as needed, and ADB. For a specific release, add its tag (e.g. `v1.0.1`) after `gh release download`. You can specify `adb -s SERIAL` if multiple devices are connected.

### Operational notes

- The UI displays the installed APK version from Android package metadata.
- Verify installed version: `adb shell dumpsys package dev.ttanga.chargecontrol | grep -E 'versionName=|versionCode='`.

- Android's displayed SOC and `maxfg/capacity` can differ; the latter is used for the thresholds.
- Near-zero battery current when charge is disabled suggests external-power operation; it does **not** prove a complete electrical bypass.
- To check the persistent Magisk boot script: `adb shell su -c 'ls -l /data/adb/service.d/charge-control.sh'`.
- Reset manually (if you lose UI access): `adb shell "su -c 'rm -f /data/adb/service.d/charge-control.sh; echo 0 > /sys/devices/platform/soc/soc:google,charger/charge_start_level; echo 100 > /sys/devices/platform/soc/soc:google,charger/charge_stop_level'"`.
