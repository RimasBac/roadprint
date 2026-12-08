#!/usr/bin/env bash
# Emulator smoke test for the Android app (docs/designs/android-app-0.1.md): install, grant permissions,
# open the debug sample trip, screenshot each screen, fail on any crash.
#   bash android/scripts/smoke-test-app.sh <app-debug.apk> [out-dir]
set -euo pipefail
apk="$1"; out="${2:-screenshots}"
pkg=com.roadprint.app.debug
activity=com.rimasbac.roadprint.ui.MainActivity
mkdir -p "$out"

adb install -r "$apk"
for p in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION POST_NOTIFICATIONS; do
  adb shell pm grant "$pkg" "android.permission.$p" || true
done
adb logcat -c
# A live log, saved as it goes, so a crash that takes the emulator down still leaves its last lines.
adb logcat -v time > "$out/logcat-live.txt" 2>/dev/null &

shot() { sleep "$2"; adb exec-out screencap -p > "$out/$1.png"; echo "screenshot $1"; }
tap_text() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null
  local b
  b=$(adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep "text=\"$1\"" | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | head -1 | grep -o '[0-9]*' | tr '\n' ' ')
  [ -n "$b" ] || { echo "::error::no \"$1\" on screen"; return 1; }
  set -- $b
  adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
}
wait_text() {
  for _ in $(seq 1 "$2"); do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true
    adb shell cat /sdcard/ui.xml | grep -q "text=\"$1\"" && return 0
    sleep 1
  done
  return 1
}
count_trips() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null
  adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep -c -E 'text="[0-9.,]+ (km|mi)"' || true
}

adb shell am start -W -n "$pkg/$activity"
shot 0-first-launch 6
tap_text "Continue"
shot 1-drive 3
# The test offers (rp.fakeStore, iOS -RPFakeStore) so the paywall shows its plans and prices.
adb shell am start -W --ez rp.importSample true --ez rp.fakeStore true -n "$pkg/$activity"
shot 2-trip-detail 12
# The share sheet: Night Highway, then Road Atlas, then the system share sheet with the picture.
tap_text "Share trip card"
shot 2b-share-night-highway 6
tap_text "Road Atlas"
shot 2c-share-road-atlas 4
tap_text "Print"
shot 2c2-share-print 6
# Print Details: the card's parts, each switched off whole. The elevation graph off, then on again; then the title
# (the wordmark stays) and the stats off together, then both back.
if tap_text "Details" && tap_text "Elevation graph"; then
  adb shell input keyevent 4
  shot 2c2b-share-print-no-elevation 5
  tap_text "Details" && tap_text "Elevation graph" && adb shell input keyevent 4
  sleep 3
else
  echo "::warning::no Details item for the elevation graph"
fi
if tap_text "Details" && tap_text "Title and date" && tap_text "Distance and stats"; then
  adb shell input keyevent 4
  shot 2c2c-share-print-map-only 5
  tap_text "Details" && tap_text "Title and date" && tap_text "Distance and stats" && adb shell input keyevent 4
  sleep 3
else
  echo "::warning::no Details items for the Print parts"
fi
tap_text "Bright sky"
shot 2c3-share-print-bright 5
# Terrain without Pro: the sample, "Terrain is part of Pro" and the unlock button.
tap_text "Terrain"
shot 2c4-share-terrain-locked 4
tap_text "Road Atlas"
sleep 2
# Road Atlas Details: the same parts as Print; the title and the stats off, then back.
if tap_text "Details" && tap_text "Title and date" && tap_text "Distance and stats"; then
  adb shell input keyevent 4
  shot 2c5-share-atlas-map-only 4
  tap_text "Details" && tap_text "Title and date" && tap_text "Distance and stats" && adb shell input keyevent 4
  sleep 3
else
  echo "::warning::no Details items for the Road Atlas parts"
fi
tap_text "Share"
shot 2d-share-picture 4
adb shell input keyevent KEYCODE_BACK
sleep 2
# Video is Pro: free shows the paywall and stays on Picture; Pro (debug switch) makes the MP4 and shares it.
tap_text "Video · Pro"
wait_text "RoadPrint Pro" 15 || { echo "::error::Video · Pro opened no paywall"; exit 1; }
shot 2e-video-paywall 2
# The plans and the buy button are below the fold on this 320 × 640 emulator.
adb shell input swipe 160 560 160 120 400
wait_text "Start 7-day free trial" 15 || { echo "::error::the paywall shows no plans"; exit 1; }
shot 2e2-video-paywall-plans 1
adb shell input keyevent KEYCODE_BACK
sleep 1
adb shell am start -W --ez rp.pro true -n "$pkg/$activity"
sleep 2
tap_text "Video"
shot 2f-video-progress 2
if wait_text "Share" 180; then
  shot 2g-video-ready 1
  tap_text "Share"
  shot 2h-share-video 4
  adb shell input keyevent KEYCODE_BACK
  sleep 2
else
  shot 2g-video-failed 1
  adb logcat -d > "$out/logcat.txt"
  grep -A20 "card video failed" "$out/logcat.txt" | head -40 || true
  echo "::error::the card video was not made"; exit 1
fi
tap_text "Done"
sleep 2
adb shell am start -W --ez rp.pro false --es rp.tab alltrips -n "$pkg/$activity"
shot 3-all-trips 4
adb shell am start -W --es rp.tab you -n "$pkg/$activity"
shot 4-you 3
# My map before any recent trip: the sample is older than 30 days, so the free map has nothing to draw.
adb shell am start -W --es rp.tab map -n "$pkg/$activity"
shot 4a-my-map-outside-window 4
# Import preview of the sample, which is already here (nothing to add), then the export share sheet.
adb shell am start -W --es rp.tab you --ez rp.previewSample true -n "$pkg/$activity"
shot 4b-import-preview 4
tap_text "Cancel"
sleep 2
# Your data is below RoadPrint Pro, past the fold on this 320 × 640 emulator.
adb shell input swipe 160 500 160 150 400
sleep 1
tap_text "Export all trips"
shot 4c-export-share 4
adb shell input keyevent KEYCODE_BACK
sleep 2

# Record a short drive: tap Start Trip, feed GPS fixes about 110 m apart every 3 s (about 130 km/h),
# tap End Trip, and check that the trips list grows from 1 to 2.
adb shell am start -W --es rp.tab drive -n "$pkg/$activity"
sleep 3
tap_text "Start Trip"
sleep 3
for i in $(seq 0 24); do
  lat=$(awk -v i="$i" 'BEGIN { printf "%.6f", 39.0 + i * 0.001 }')
  adb emu geo fix -120.0 "$lat" 1500
  sleep 3
done
shot 5-recording 1
tap_text "End Trip"
shot 6-recorded-trip 10
adb shell am start -W --es rp.tab alltrips -n "$pkg/$activity"
shot 7-trips-after-recording 4
trips=$(count_trips)
echo "trips listed after recording: $trips"
[ "$trips" -ge 2 ] || { echo "::error::the recorded trip is not in the list ($trips)"; adb logcat -d > "$out/logcat.txt"; exit 1; }

# Terrain with Pro (debug switch) on the sample trip, the oldest row: downloads the area's elevation tiles
# (ADR 0006), renders, then shows the card, or the offline message when the runner has no connection.
adb shell am start -W --ez rp.pro true --es rp.tab alltrips -n "$pkg/$activity" >/dev/null
sleep 3
adb shell uiautomator dump /sdcard/ui.xml >/dev/null
row=$(adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep -E 'text="[0-9.,]+ (km|mi)"' | tail -1 | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | grep -o '[0-9]*' | tr '\n' ' ' || true)
if [ -n "$row" ]; then
  set -- $row
  adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
  sleep 4
  if tap_text "Share trip card"; then
    sleep 4
    tap_text "Terrain" || true
    shot 7b-share-terrain-loading 3
    shot 7c-share-terrain-pro 45
    adb logcat -d | grep -E "RoadPrint.*Terrain" | tail -5 || true
    tap_text "Done" || true
    sleep 2
  fi
fi
adb shell am start -W --ez rp.pro false --es rp.tab drive -n "$pkg/$activity" >/dev/null
sleep 2

# My map one section at a time first (an emulator GPU crash here was traced section by section).
for part in 128 1 2 4 8 16 32 64; do
  adb shell am start -W --es rp.tab drive -n "$pkg/$activity" >/dev/null
  sleep 1
  adb shell am start -W --ei rp.mapParts "$part" --es rp.tab map -n "$pkg/$activity" >/dev/null
  shot "8-map-part-$part" 4
done
# My map: free (last 30 days), then Pro (debug switch) with every trip and the filters.
adb shell am start -W --ei rp.mapParts 255 --es rp.tab map -n "$pkg/$activity"
shot 8-my-map 6
adb shell am start -W --ez rp.pro true --es rp.tab map -n "$pkg/$activity"
shot 9-my-map-pro 8
read -r W H < <(adb shell wm size | sed -n 's/.*: \([0-9]*\)x\([0-9]*\).*/\1 \2/p' | tail -1)
adb shell input swipe $((W / 2)) $((H * 4 / 5)) $((W / 2)) $((H / 5)) 400
shot 10-my-map-pro-below 3
adb shell input swipe $((W / 2)) $((H * 4 / 5)) $((W / 2)) $((H / 5)) 400
sleep 1
tap_text "Share my map"
shot 11-share-my-map 6
tap_text "Done"
sleep 1

# Large text (about iOS accessibility3): the sample trip's detail, scrolled to its stats, elevation and career,
# then You and Drive. The font scale is reset afterwards.
adb shell settings put system font_scale 1.8
sleep 2
adb shell am start -W --ez rp.pro false --es rp.tab alltrips -n "$pkg/$activity" >/dev/null
sleep 4
adb shell uiautomator dump /sdcard/ui.xml >/dev/null
row=$(adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep -E 'text="[0-9.,]+ (km|mi)"' | tail -1 | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | grep -o '[0-9]*' | tr '\n' ' ' || true)
if [ -n "$row" ]; then
  set -- $row
  adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
  shot 12-large-trip-detail 5
  read -r W H < <(adb shell wm size | sed -n 's/.*: \([0-9]*\)x\([0-9]*\).*/\1 \2/p' | tail -1)
  adb shell input swipe $((W / 40)) $((H * 3 / 4)) $((W / 40)) $((H / 4)) 400
  shot 12b-large-trip-detail-stats 2
  adb shell input swipe $((W / 40)) $((H * 3 / 4)) $((W / 40)) $((H / 4)) 400
  shot 12c-large-trip-detail-career 2
else
  echo "::warning::no trip row at large text"
  shot 12-large-all-trips 1
fi
adb shell am start -W --es rp.tab you -n "$pkg/$activity" >/dev/null
shot 13-large-you 3
adb shell am start -W --es rp.tab drive -n "$pkg/$activity" >/dev/null
shot 14-large-drive 3
adb shell settings put system font_scale 1.0
sleep 2

# Year Card (docs/designs/year-card.md): only in its season (Dec–Jan), with the 22-trip sample set.
month=$(date -u +%m)
if [ "$month" = "12" ] || [ "$month" = "01" ]; then
  # Pro (debug switch) so 3D renders; without Pro it reads "3D · Pro" and opens the paywall.
  adb shell am start -W --ez rp.importSampleTrips true --ez rp.pro true --es rp.tab drive -n "$pkg/$activity" >/dev/null
  shot 15-year-card-banner 8
  if tap_text "Make your year card"; then
    shot 16-year-card-sheet 10
    # 3D: the year's roads on the relief (downloads the area's elevation tiles).
    if tap_text "3D"; then shot 16b-year-card-3d 45; else echo "::warning::no 3D option on the Year Card"; fi
    tap_text "Done" || true
    sleep 1
  else
    echo "::warning::no Year Card banner on Drive"
  fi
fi

adb logcat -d > "$out/logcat.txt"
grep -E "RoadPrint|AndroidRuntime" "$out/logcat.txt" | tail -40 || true
if grep -q "FATAL EXCEPTION" "$out/logcat.txt"; then
  echo "::error::the app crashed"
  grep -A40 "FATAL EXCEPTION" "$out/logcat.txt" | head -80
  exit 1
fi
