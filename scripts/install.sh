#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
APK_PATH="$PROJECT_DIR/app/build/outputs/apk/debug/app-debug.apk"
PKG="com.local.dndhaptics"
SERVICE="$PKG/$PKG.DndHapticsService"

if [ ! -f "$APK_PATH" ]; then
  echo "APK not found at: $APK_PATH"
  echo "Build it first (see INSTALL.md)."
  exit 1
fi

SERIAL="${ANDROID_SERIAL:-}"
if [ -z "$SERIAL" ]; then
  SERIAL=$(adb devices | awk 'NR>1 && $2=="device" && $1 !~ /[:.]/ {print $1; exit}')
  if [ -z "$SERIAL" ]; then
    SERIAL=$(adb devices | awk 'NR>1 && $2=="device" {print $1; exit}')
  fi
fi

if [ -z "$SERIAL" ]; then
  echo "No authorized ADB device found. Run ./scripts/wireless-connect.sh or plug in USB."
  exit 1
fi

echo "Using device: $SERIAL"

echo "=== Installing $PKG strictly to personal profile (User 0) ==="
adb -s "$SERIAL" install -r --user 0 "$APK_PATH"

echo "=== Granting Modify System Settings (WRITE_SETTINGS) ==="
adb -s "$SERIAL" shell appops set --user 0 "$PKG" WRITE_SETTINGS allow

echo "=== Granting Write Secure Settings (WRITE_SECURE_SETTINGS) ==="
adb -s "$SERIAL" shell pm grant --user 0 "$PKG" android.permission.WRITE_SECURE_SETTINGS || \
  echo "Note: WRITE_SECURE_SETTINGS grant failed (system vibrate_on and haptic_feedback_enabled still work via WRITE_SETTINGS)."

echo "=== Enabling Notification Listener Access ==="
adb -s "$SERIAL" shell cmd notification allow_listener "$SERVICE"

echo "=== Exempting from Doze / Battery Optimization ==="
adb -s "$SERIAL" shell dumpsys deviceidle whitelist +"$PKG"

echo ""
echo "Done! Next steps:"
echo "1. Open 'DND Haptics' on your Pixel and confirm permissions show [OK]."
echo "2. If you use another automation app for DND haptics, disable that rule so the two do not compete."
echo "3. Toggle Do Not Disturb ON and OFF to verify haptics turn off and back on."
echo "4. Turn USB debugging and Wireless debugging OFF in Developer options (all permissions stay granted)."
