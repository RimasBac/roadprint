#!/usr/bin/env bash
# The Google Play phone screenshots (docs/android/PLAY_RELEASE.md): 1080 × 1920 on a Nexus 5X emulator, from the
# debug build with the sample trips, Pro switched on, dark mode (the Night theme, as the App Store screenshots)
# and a clean status bar (demo mode).
#   bash android/scripts/store-screenshots.sh <app-debug.apk> [out-dir]
set -euo pipefail
apk="$1"; out="${2:-store-screenshots}"
pkg=com.roadprint.app.debug
activity=com.rimasbac.roadprint.ui.MainActivity
mkdir -p "$out"

adb install -r "$apk"
for p in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION POST_NOTIFICATIONS; do
  adb shell pm grant "$pkg" "android.permission.$p" || true
done
adb shell wm size
# Night theme, like the App Store screenshots and the store art.
adb shell cmd uimode night yes
# A tidy status bar: 9:41, full battery and signal, no notification icons.
adb shell settings put global sysui_demo_allowed 1
demo() { adb shell am broadcast -a com.android.systemui.demo -e command "$@" >/dev/null; }
demo enter
demo clock -e hhmm 0941
demo battery -e level 100 -e plugged false
demo network -e wifi show -e level 4 -e mobile show -e datatype none -e level 4
demo notifications -e visible false

shot() { sleep "$2"; adb exec-out screencap -p > "$out/$1.png"; echo "screenshot $1"; }
tap_text() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null
  local b
  b=$(adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep "text=\"$1\"" | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | head -1 | grep -o '[0-9]*' | tr '\n' ' ')
  [ -n "$b" ] || { echo "::error::no \"$1\" on screen"; return 1; }
  set -- $b
  adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
}

adb shell am start -W -n "$pkg/$activity" >/dev/null
sleep 6
tap_text "Continue"
sleep 2
# The sample trip (I-80, Salt Lake City to Sacramento) and Pro, then each screen.
adb shell am start -W --ez rp.pro true --ez rp.importSample true -n "$pkg/$activity" >/dev/null
shot 01-trip 14
tap_text "Share trip card"
shot 02-night-highway 8
tap_text "Road Atlas"
shot 03-road-atlas 5
tap_text "Print"
shot 04-print 8
tap_text "Done"
sleep 2
# The 22 sample trips on real US routes, so My map has many roads to light up.
adb shell am start -W --ez rp.importSampleTrips true -n "$pkg/$activity" >/dev/null
sleep 25
adb shell am start -W --ez rp.pro true --es rp.tab map -n "$pkg/$activity" >/dev/null
shot 05-my-map 12
adb shell am start -W --es rp.tab drive -n "$pkg/$activity" >/dev/null
shot 06-drive 4
adb shell am start -W --es rp.tab you -n "$pkg/$activity" >/dev/null
shot 07-you 4
demo exit
ls -l "$out"
