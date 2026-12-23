#!/usr/bin/env bash
# Boots the headless test emulator. Lend it the computer's Bluetooth with emulator_bridge.py.
# With USB=1 the AtomS3 also appears plugged into the emulator, to see the animation for that. This needs an AVD on the
# rootable "default" system image and write access to the USB device. Run usb_release.py afterwards.
set -euo pipefail
SDK="${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}"; AVD="${AVD:-EspUtils_API_36}"; PORT="${PORT:-5580}"
ADB=("$SDK/platform-tools/adb" -s "emulator-$PORT"); LOG="${LOG:-/tmp/esputils-emulator.log}"
wait_boot() { for _ in $(seq 90); do [ "$("${ADB[@]}" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && return; sleep 1; done; echo "boot timeout" >&2; exit 1; }
PASS=(); [ "${USB:-}" ] && PASS=(-usb-passthrough "vendorid=0x303a,productid=0x1001")
nohup "$SDK/emulator/emulator" -avd "$AVD" -no-window -no-audio -no-boot-anim -no-snapshot -gpu host \
  -port "$PORT" -writable-system "${PASS[@]}" >"$LOG" 2>&1 &
wait_boot
if [ "${USB:-}" ] && ! "${ADB[@]}" shell pm list features | grep android.hardware.usb.host >/dev/null; then
  # The stock image ships without the USB host feature, so UsbManager would never report a device.
  "${ADB[@]}" root; sleep 2; "${ADB[@]}" wait-for-device
  "${ADB[@]}" remount || true
  "${ADB[@]}" reboot; sleep 5; wait_boot; "${ADB[@]}" root; sleep 2; "${ADB[@]}" wait-for-device; "${ADB[@]}" remount
  f=$(mktemp); echo '<permissions><feature name="android.hardware.usb.host"/></permissions>' >"$f"
  "${ADB[@]}" push "$f" /system/etc/permissions/android.hardware.usb.host.xml; rm "$f"
  "${ADB[@]}" shell chmod 644 /system/etc/permissions/android.hardware.usb.host.xml
  "${ADB[@]}" reboot; sleep 5; wait_boot
fi
