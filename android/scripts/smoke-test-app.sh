#!/usr/bin/env bash
# Emulator smoke test for the Android app (docs/designs/android-app-0.1.md): install, grant permissions,
# open the debug sample trip, screenshot each screen, fail on any crash.
#   bash android/scripts/smoke-test-app.sh <app-debug.apk> [out-dir]
set -euo pipefail
apk="$1"; out="${2:-screenshots}"
pkg=com.rimasbac.roadprint.debug
activity=com.rimasbac.roadprint.ui.MainActivity
mkdir -p "$out"

adb install -r "$apk"
for p in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION POST_NOTIFICATIONS; do
  adb shell pm grant "$pkg" "android.permission.$p" || true
done
adb logcat -c

shot() { sleep "$2"; adb exec-out screencap -p > "$out/$1.png"; echo "screenshot $1"; }

adb shell am start -W -n "$pkg/$activity"
shot 1-record 6
adb shell am start -W --ez rp.importSample true -n "$pkg/$activity"
shot 2-trip-detail 12
adb shell am start -W --es rp.tab trips -n "$pkg/$activity"
shot 3-trips 4
adb shell am start -W --es rp.tab you -n "$pkg/$activity"
shot 4-you 3

adb logcat -d > "$out/logcat.txt"
grep -E "RoadPrint|AndroidRuntime" "$out/logcat.txt" | tail -40 || true
if grep -q "FATAL EXCEPTION" "$out/logcat.txt"; then
  echo "::error::the app crashed"
  grep -A40 "FATAL EXCEPTION" "$out/logcat.txt" | head -80
  exit 1
fi
