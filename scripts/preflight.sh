#!/usr/bin/env bash
set -euo pipefail

echo "=== 1. Connected ADB devices ==="
adb devices

SERIAL="${ANDROID_SERIAL:-}"
if [ -z "$SERIAL" ]; then
  # Prefer USB serial if present, otherwise pick the first active device entry.
  SERIAL=$(adb devices | awk 'NR>1 && $2=="device" && $1 !~ /[:.]/ {print $1; exit}')
  if [ -z "$SERIAL" ]; then
    SERIAL=$(adb devices | awk 'NR>1 && $2=="device" {print $1; exit}')
  fi
fi

if [ -z "$SERIAL" ]; then
  echo ""
  echo "No authorized device detected."
  echo "Make sure USB debugging (or Wireless debugging) is enabled and you tapped Allow on the phone."
  exit 1
fi

echo "Using device: $SERIAL"

echo ""
echo "=== 2. Android version & device model ==="
echo "Model:   $(adb -s "$SERIAL" shell getprop ro.product.model | tr -d '\r')"
echo "Android: $(adb -s "$SERIAL" shell getprop ro.build.version.release | tr -d '\r') (SDK $(adb -s "$SERIAL" shell getprop ro.build.version.sdk | tr -d '\r'))"

echo ""
echo "=== 3. Users & work-profile restriction check ==="
adb -s "$SERIAL" shell dumpsys user | grep -E "UserInfo|no_debugging|no_install_unknown_sources" || true

echo ""
echo "=== 4. Current DND and haptic settings on Pixel ==="
echo "global.zen_mode = $(adb -s "$SERIAL" shell settings get global zen_mode | tr -d '\r')"
echo ""
echo "-- System keys --"
adb -s "$SERIAL" shell settings list system | grep -iE "vibrate|haptic|keyboard" || true
echo ""
echo "-- Secure keys --"
adb -s "$SERIAL" shell settings list secure | grep -iE "vibrate|haptic|keyboard" || true

echo ""
echo "Pre-flight check complete. If no_install_unknown_sources is NOT set on User 0, you can run ./scripts/install.sh"
