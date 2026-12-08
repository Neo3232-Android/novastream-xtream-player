#!/usr/bin/env bash
set -u
APK="${1:-app-debug.apk}"
adb wait-for-device
adb install -r "$APK" || exit 1
# Prove update-install over an existing install works (same stable
# signing key). This is the exact path that failed on-device with
# "package appears to be invalid" when CI used per-runner debug keys.
echo "=== reinstalling over existing install (update path) ==="
adb install -r "$APK" || { echo "SMOKE FAIL: update install over existing app failed"; exit 1; }
adb logcat -c || true
adb shell am start -W -n com.neo.novastream/.MainActivity || true
sleep 10
adb exec-out screencap -p > smoke.png || true
ls -la smoke.png || true
PID="$(adb shell pidof com.neo.novastream 2>/dev/null | tr -d '\r' || true)"
adb logcat -d > logcat.txt || true
echo "=== NovaStream logcat (fatal/crash lines) ==="
grep -E "FATAL EXCEPTION|AndroidRuntime|com.neo.novastream" logcat.txt | head -200 || true
echo "=== pid: '${PID}' ==="
if grep -q "FATAL EXCEPTION" logcat.txt; then
  echo "SMOKE FAIL: FATAL EXCEPTION in logcat"
  exit 1
fi
if [ -z "$PID" ]; then
  echo "SMOKE FAIL: app process not alive after launch"
  exit 1
fi
echo "SMOKE OK: process alive pid=$PID, no FATAL EXCEPTION"
