# Installing DND Haptics on Pixel (Work Profile Safe)

This guide covers installing `DND Haptics` onto your Pixel's **personal profile (User 0)** via ADB without touching any managed work profile.

## Prerequisites

1. **Android Platform-Tools (`adb`)** installed on your computer:
   - macOS (Homebrew): `brew install --cask android-platform-tools`
   - Linux / Windows: install Android SDK Platform-Tools and ensure `adb` is in your `PATH`.
2. **APK ready to install:** Either build it locally:
   ```bash
   ./gradlew assembleDebug
   ```
   which outputs `app/build/outputs/apk/debug/app-debug.apk`, or download the `dnd-haptics-debug-apk` artifact from the latest GitHub Actions CI run and place it at `app/build/outputs/apk/debug/app-debug.apk`.

---

## Step 1: Connect Your Phone via ADB

Choose either USB-C (simplest) or Wireless Debugging.

### Option A: USB-C Cable
1. On your Pixel, open **Settings > About phone** and tap **Build number** 7 times (skip if Developer options is already enabled).
2. Open **Settings > System > Developer options** and turn on **USB debugging**.
3. Plug your phone into your computer with a USB-C cable.
4. Tap **Allow** on the **Allow USB debugging?** prompt.

### Option B: Wireless Debugging (Same Wi-Fi Network)

**macOS (automated QR pairing, no IP/port typing):**
```bash
./scripts/wireless-connect.sh
```
1. On your Pixel, open **Settings > System > Developer options > Wireless debugging** and turn it on.
2. Tap **Pair device with QR code** and scan the QR code image that opens in Preview on your Mac.
3. The script discovers your phone over mDNS, pairs it, and runs `adb connect` automatically.
   - To enter a 6-digit pairing code instead of scanning a QR code (while still auto-discovering IP and port), run `./scripts/wireless-connect.sh --code`.

**Linux / Windows / Manual fallback (or if Wi-Fi blocks mDNS):**
1. Turn on **Wireless debugging** and tap **Pair device with pairing code**.
2. Pair using the IP, pairing port, and 6-digit code shown on screen:
   ```bash
   adb pair <IP>:<PAIRING_PORT> <PAIRING_CODE>
   ```
3. Return to the main **Wireless debugging** page, note the connection port, and connect:
   ```bash
   adb connect <IP>:<CONNECTION_PORT>
   ```

> **Note:** Active VPNs (including work VPNs or Google VPN) or router client isolation can block local Wireless Debugging TCP handshakes. If wireless pairing times out, temporarily pause VPNs or use a USB-C cable.

> **If Developer options or USB debugging is disabled by IT policy:** Skip to the **Work-Phone Fallback** section at the bottom.

---

## Step 2: Run the Pre-Flight Check

From the repository root, run:

```bash
./scripts/preflight.sh
```

What to check in the output:
1. Your Pixel appears with status `device` (not `unauthorized`).
2. Under **Users & work-profile restriction check**, verify User `0` is your personal profile and does not show `no_install_unknown_sources`.
3. Under **System keys / Secure keys**, confirm your Pixel's current `vibrate_on`, `haptic_feedback_enabled`, `haptic_feedback_intensity`, and `keyboard_vibration_intensity` keys.

---

## Step 3: Disable Competing Automation Rules

If you currently use another automation app to toggle haptics on DND, disable that rule first so both apps do not write conflicting values at the same time.

---

## Step 4: Install and Grant Permissions (Personal Profile Only)

Run the installer script from the repository root:

```bash
./scripts/install.sh
```

This runs five commands strictly scoped to personal User `0`:
1. `adb install -r --user 0 app/build/outputs/apk/debug/app-debug.apk`
2. `appops set --user 0 com.local.dndhaptics WRITE_SETTINGS allow`
3. `pm grant --user 0 com.local.dndhaptics android.permission.WRITE_SECURE_SETTINGS`
4. `cmd notification allow_listener com.local.dndhaptics/com.local.dndhaptics.DndHapticsService`
5. `dumpsys deviceidle whitelist +com.local.dndhaptics`

*(Note on Android 17: Google's Developer Verification checks apply to browser/file-manager sideloading; `adb install` is exempt.)*

---

## Step 5: Verify on Your Pixel

1. Open **DND Haptics** from your app drawer.
2. Confirm all four items under **Permissions** read `[OK]`, and **Listener service** reads `CONNECTED`.
3. Swipe down Quick Settings and turn **Do Not Disturb ON**:
   - Touch and keyboard haptics should stop immediately.
   - Optional ADB check:
     ```bash
     adb shell settings get system vibrate_on
     adb shell settings get system haptic_feedback_enabled
     ```
     Both should return `0`.
4. Turn **Do Not Disturb OFF**:
   - Touch and keyboard haptics should restore immediately to your previous intensity levels.
   - Optional ADB check: `vibrate_on` and `haptic_feedback_enabled` should both return `1`.
5. Check **Recent Activity** in the app to confirm clean `all 4 keys OK` entries.

---

## Step 6: Turn Off Debugging (Work-Phone Hygiene) and Test a Reboot

1. Open **Settings > System > Developer options** and turn **USB debugging** and **Wireless debugging** **OFF**.
   - Android keeps all granted permissions (`WRITE_SETTINGS`, `WRITE_SECURE_SETTINGS`, Notification access, Unrestricted battery) active permanently even after debugging is turned off.
2. Reboot your phone.
3. After unlocking, toggle **Do Not Disturb** ON and OFF once more to confirm `DND Haptics` reconnects automatically with no persistent notification.

---

## Troubleshooting

- **Listener service shows `WAITING`:** Tap **Notification Access** inside the app and toggle **DND Haptics** off and back on, or re-run:
  ```bash
  adb shell cmd notification allow_listener com.local.dndhaptics/com.local.dndhaptics.DndHapticsService
  ```
- **Only 2/4 keys OK (`secure.*` failed):** `WRITE_SECURE_SETTINGS` was not granted. Note that `system.vibrate_on = 0` is Pixel's master vibration switch and disables haptics on its own for most interactions. To grant the optional `[Secure]` permission as well, re-run:
  ```bash
  adb shell pm grant --user 0 com.local.dndhaptics android.permission.WRITE_SECURE_SETTINGS
  ```
- **Duplicate `adb devices` entries (`more than one device/emulator`):** `preflight.sh` and `install.sh` automatically pick one active device serial, or you can specify one explicitly with `ANDROID_SERIAL=<serial> ./scripts/install.sh`.

---

## Work-Phone Fallback (If IT Blocks ADB or Sideloading)

If your employer's MDM blocks `adb` or `adb install --user 0`:
1. Install **Automate** (by LlamaLab) from the Google Play Store (free tier allows up to 30 active blocks with no ad-watching timer).
2. Build a small loop flow:
   - **Flow beginning** -> **System setting get** (`Global`, `zen_mode`) or **Interruption filter** (when changed)
   - Branch **DND active:** set `System` `vibrate_on = 0` and `haptic_feedback_enabled = 0`, then loop back
   - Branch **DND off:** set `System` `vibrate_on = 1` and `haptic_feedback_enabled = 1`, then loop back
3. Grant Automate **Modify system settings** in Android Settings when prompted.
