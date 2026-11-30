#!/usr/bin/env bash
# Phase 0c: run the aarch64 core tests (CI artifact `core-tests-arm64`, unzipped) on a phone over adb.
# Runs in Git Bash on Windows too. docs/designs/android-phase0-spike.md, item 27.
#   bash android/spike/scripts/run-core-tests-on-device.sh path/to/core-tests-arm64
export MSYS_NO_PATHCONV=1   # keep /data/local/tmp paths as they are under Git Bash
set -euo pipefail
dir="${1:?usage: run-core-tests-on-device.sh <core-tests-arm64 folder>}"
remote=/data/local/tmp/rp-core
# Swift 6.4 (swift-build) names the runner <Target>-test-runner; older toolchains <Package>PackageTests.xctest.
bin=$(cd "$dir" && ls -- *-test-runner *.xctest 2>/dev/null | head -1 || true)
[ -n "$bin" ] || { echo "no test runner in $dir"; exit 1; }

adb shell mkdir -p "$remote"
adb push "$dir/." "$remote/"
adb shell chmod 755 "$remote/$bin"

status=0
echo "== XCTest"
adb shell "cd $remote && LD_LIBRARY_PATH=. ./$bin; echo EXIT=\$?" | tee xctest.log
grep -q 'EXIT=0' xctest.log || status=1
echo "== Swift Testing"
adb shell "cd $remote && LD_LIBRARY_PATH=. ./$bin --testing-library swift-testing; echo EXIT=\$?" | tee swift-testing.log
grep -q -E 'EXIT=(0|69)' swift-testing.log || status=1   # 69: no Swift Testing tests found
exit $status
