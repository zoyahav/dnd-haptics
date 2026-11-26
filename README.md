# DND Haptics

A minimal standalone Android app (`com.local.dndhaptics`) that disables Pixel touch and keyboard haptics when Do Not Disturb (or a DND Mode) turns on, and restores them when Do Not Disturb turns off.

## Why This Exists

Stock Android and Pixel Modes suppress incoming calls and notification vibrations during Do Not Disturb, but leave interactive touch feedback, gesture navigation haptics, and keyboard vibrations active. Most general automation apps work around this using persistent foreground services or ad-supported background engines.

DND Haptics handles this single job natively in under 600 lines of Kotlin, with no ads, no `INTERNET` permission, and no persistent status bar notification.

## How It Works

1. **System-bound trigger:** `DndHapticsService` extends Android's `NotificationListenerService` and pairs `onInterruptionFilterChanged` with a `ContentObserver` watching `Settings.Global("zen_mode")`. Because `system_server` binds notification listeners directly, Android keeps the listener wired up across Doze and reboots without needing a foreground service notification.
2. **State synchronization:** When `Global(zen_mode) != 0` (Do Not Disturb or a DND Mode is active), `HapticsController` writes:
   - `Settings.System`: `vibrate_on = 0`, `haptic_feedback_enabled = 0`
   - `Settings.Secure`: `haptic_feedback_intensity = 0`, `keyboard_vibration_intensity = 0`
3. **Dynamic intensity restore:** Before zeroing the `[Secure]` intensity keys when DND turns on, `HapticsController` saves your non-zero `haptic_feedback_intensity` and `keyboard_vibration_intensity` values to `SharedPreferences` (defaulting to `3` if unset). Repeated syncs while DND is active will not overwrite the saved values with `0`. When DND turns off (`zen_mode == 0`), your original intensities and `[System]` vibration flags are restored.
4. **Graceful degradation:** If `WRITE_SECURE_SETTINGS` has not been granted via ADB, the `[System]` writes (`vibrate_on` and `haptic_feedback_enabled`) still run and succeed, while `[Secure]` write failures are recorded cleanly in the in-app log.

## Design Choices

- **Zero third-party runtime dependencies:** The APK uses standard Android platform views (`Theme.DeviceDefault`) and Kotlin stdlib only, omitting Compose, Material, and AndroidX runtime libraries. That keeps the attack surface tiny and makes the codebase fast to audit for an app granted system-settings permissions.
- **No `INTERNET` permission:** The manifest requests only `WRITE_SETTINGS`, `WRITE_SECURE_SETTINGS`, and `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`.
- **Testable core logic:** `HapticsController` depends only on `SettingsStore` and `StateStore` interfaces, allowing pure JVM unit tests alongside Robolectric API 35 service and activity simulation tests.
- **Work-profile safe installs:** Helper scripts target personal User `0` (`--user 0`), leaving managed work profiles untouched.
- **Package ID for forks:** `applicationId` is kept as `com.local.dndhaptics`. If you fork the repo for your own distribution, update `applicationId` in `app/build.gradle.kts` and `PKG` in `scripts/install.sh`.

## Building and Testing

Requirements: JDK 17 and Android SDK Platform 35 / Build-Tools 35.0.0.

```bash
./gradlew testDebugUnitTest assembleDebug
```

This runs:
- `HapticsControllerTest` (9 JVM unit tests covering DND toggling, custom intensity preservation, deduplication, master toggle pause, and permission failures)
- `AndroidSimulationTest` (2 Robolectric API 35 end-to-end tests covering `DndHapticsService`, `ContentObserver`, `SharedPreferences`, and `MainActivity`)
- `assembleDebug`, producing `app/build/outputs/apk/debug/app-debug.apk`

CI runs this same command on every push to `main` and pull request via [ci.yml](.github/workflows/ci.yml) and uploads the debug APK as a build artifact.

## Repository Layout

- `app/src/main/java/com/local/dndhaptics/`:
  - `HapticsController.kt`: Pure Kotlin state machine and `java.time` activity logger
  - `SettingsStore.kt`: `ContentResolver` wrapper for `Global`, `System`, and `Secure` settings
  - `EventLogStore.kt`: `SharedPreferences` persistence for toggle state, saved intensities, and a 20-entry event ring buffer
  - `DndHapticsService.kt`: `NotificationListenerService` + `zen_mode` `ContentObserver`
  - `MainActivity.kt`: Status readout, permission checklist, master switch, manual sync, and activity log UI
- `app/src/test/java/com/local/dndhaptics/`: JVM unit tests and Robolectric API 35 simulation tests
- `scripts/`:
  - `preflight.sh`: Inspects ADB state, work-profile user restrictions, and live Pixel haptic settings
  - `install.sh`: Installs to `--user 0` and grants `WRITE_SETTINGS`, `WRITE_SECURE_SETTINGS`, notification access, and battery exemption
  - `wireless-connect.sh`: **macOS-only** Wireless Debugging QR pairing helper (uses macOS `CoreImage` via `osascript` and opens Preview; uses `adb mdns` with `--code` mode if you prefer a 6-digit pairing code)

## Installation

See [INSTALL.md](INSTALL.md) for step-by-step setup instructions via USB-C or Wireless Debugging.

## License

[MIT](LICENSE)
