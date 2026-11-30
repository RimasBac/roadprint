#!/usr/bin/env bash
# Install and start the spike app, wait for its one RPSPIKE line, and write metrics.json.
# docs/designs/android-phase0-spike.md, item 24.
set -euo pipefail
apk="$1"
adb install -r "$apk"
adb logcat -c
adb shell am start -W -n com.rimasbac.roadprint.spike/.SpikeActivity
for _ in $(seq 1 90); do
  line=$(adb logcat -d -s RPSPIKE | grep -m1 'RPSPIKE {' || true)
  if [ -n "$line" ]; then
    # logcat pads the tag ("I RPSPIKE : RPSPIKE {...}"): keep from the JSON's opening brace.
    printf '{%s\n' "${line#*RPSPIKE \{}" > metrics.json
    cat metrics.json
    exit 0
  fi
  sleep 2
done
echo "::error::no RPSPIKE line within 180 s"
adb logcat -d > logcat.txt || true
exit 1
