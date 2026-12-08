#!/usr/bin/env bash
# Build and test the Android app on this machine (board, 2026-12-07: Android builds run locally, GitHub Actions
# builds iOS only). The same steps the android-app workflow ran: JVM unit tests (the core contract first), the
# shared Swift core for arm64-v8a and x86_64, the debug APK, and the signed Google Play bundle.
# Set the tools up once with android/scripts/setup-local.sh. Outputs go to android/build/local/.
#
#   bash android/scripts/build-local.sh                         unit tests and the debug APK
#   bash android/scripts/build-local.sh --test                  unit tests only (quick)
#   bash android/scripts/build-local.sh --release --tester-pro --upload alpha
#                                                               closed-testing bundle, uploaded to Google Play
#
# --release needs the board's upload key: ANDROID_UPLOAD_KEYSTORE (path to roadprint-upload.jks),
# ANDROID_UPLOAD_KEYSTORE_PASSWORD, and optionally ANDROID_UPLOAD_KEY_ALIAS (default "upload") and
# ANDROID_UPLOAD_KEY_PASSWORD (default: the keystore password); REVENUECAT_ANDROID_KEY (goog_…) so Pro can be sold.
# --upload needs PLAY_SERVICE_ACCOUNT_JSON (docs/release/AGENT_STORE_ACCESS.md). Keys stay in environment variables.
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"
TOOLS=${RP_ANDROID_TOOLS:-$HOME/roadprint-android-tools}
[ -f "$TOOLS/env.sh" ] && . "$TOOLS/env.sh"

TEST=0 DEBUG=0 RELEASE=0 TESTER_PRO=0 TRACK="" VERSION_CODE=${ROADPRINT_VERSION_CODE:-}
while [ $# -gt 0 ]; do
  case "$1" in
    --test) TEST=1 ;;
    --debug) DEBUG=1 ;;
    --release) RELEASE=1 ;;
    --tester-pro) TESTER_PRO=1 ;;
    --version-code) VERSION_CODE=$2; shift ;;
    --upload) TRACK=$2; shift ;;
    -h|--help) sed -n '2,19p' "$0"; exit 0 ;;
    *) echo "build-local: unknown option $1 (see --help)"; exit 2 ;;
  esac
  shift
done
[ $((TEST + DEBUG + RELEASE)) -gt 0 ] || { TEST=1; DEBUG=1; }
[ -z "$TRACK" ] || [ "$RELEASE" = 1 ] || { echo "build-local: --upload needs --release"; exit 2; }

fail() { echo "build-local: $*" >&2; exit 1; }
for tool in gradle java python3; do command -v "$tool" >/dev/null || fail "$tool not found: run android/scripts/setup-local.sh"; done
OUT=android/build/local
mkdir -p "$OUT"

if [ "$TEST" = 1 ]; then
  echo "== Unit tests (the contract fixtures first)"
  gradle -p android :app:testDebugUnitTest
fi

if [ "$DEBUG" = 1 ] || [ "$RELEASE" = 1 ]; then
  echo "== libRoadPrintCoreJNI.so (the shared core, Swift for Android)"
  command -v swift >/dev/null || fail "swift not found: run android/scripts/setup-local.sh"
  [ -n "${ANDROID_NDK_HOME:-}" ] || fail "ANDROID_NDK_HOME is not set: source $TOOLS/env.sh"
  SDK=$(swift sdk list | grep -i android | head -1)
  [ -n "$SDK" ] || fail "no Swift SDK for Android: run android/scripts/setup-local.sh"
  NDK_BIN=$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin
  rm -rf "$OUT/jniLibs"
  for spec in aarch64:arm64-v8a x86_64:x86_64; do
    arch=${spec%%:*}; abi=${spec#*:}; triple=$arch-unknown-linux-android29
    swift build -c release --package-path android/core-android --swift-sdk "$SDK" --triple "$triple" --static-swift-stdlib --product RoadPrintCoreJNI
    BIN=$(swift build -c release --package-path android/core-android --swift-sdk "$SDK" --triple "$triple" --show-bin-path)
    SEARCH="$BIN $(find ~/.swiftpm ~/.config/swiftpm -path '*swift-sdks*' -path "*$arch*" -name '*.so' -printf '%h\n' 2>/dev/null | sort -u) $ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/$arch-linux-android"
    # shellcheck disable=SC2086
    python3 android/scripts/collect-native-libs.py "$NDK_BIN" "$abi" "$BIN/libRoadPrintCoreJNI.so" "$OUT/jniLibs/$abi" "$OUT/libs-$abi.txt" $SEARCH
  done
  rm -rf android/app/src/main/jniLibs && mkdir -p android/app/src/main/jniLibs
  cp -R "$OUT/jniLibs/"* android/app/src/main/jniLibs/
fi

if [ "$DEBUG" = 1 ]; then
  echo "== Debug APK (com.roadprint.app.debug, with the sample trips)"
  mkdir -p android/app/src/debug/sampleAssets
  cp RoadPrintCore/Tests/RoadPrintCoreTests/Fixtures/i80-slc-sac.gpx android/app/src/debug/sampleAssets/
  python3 Tools/fixtures/make-sample-trips.py android/app/src/debug/sampleAssets/sample-trips.gpx
  gradle -p android :app:assembleDebug
  cp android/app/build/outputs/apk/debug/app-debug.apk "$OUT/roadprint-debug.apk"
  echo "Debug APK: $OUT/roadprint-debug.apk   (adb install -r $OUT/roadprint-debug.apk)"
fi

if [ "$RELEASE" = 1 ]; then
  echo "== Release bundle for Google Play"
  [ -n "${ANDROID_UPLOAD_KEYSTORE:-}" ] && [ -f "$ANDROID_UPLOAD_KEYSTORE" ] \
    || fail "set ANDROID_UPLOAD_KEYSTORE to the path of roadprint-upload.jks (docs/android/PLAY_RELEASE.md §1)"
  [ -n "${ANDROID_UPLOAD_KEYSTORE_PASSWORD:-}" ] || fail "set ANDROID_UPLOAD_KEYSTORE_PASSWORD"
  export ANDROID_UPLOAD_KEY_ALIAS=${ANDROID_UPLOAD_KEY_ALIAS:-upload}
  export ANDROID_UPLOAD_KEY_PASSWORD=${ANDROID_UPLOAD_KEY_PASSWORD:-$ANDROID_UPLOAD_KEYSTORE_PASSWORD}
  [ -n "${REVENUECAT_ANDROID_KEY:-}" ] || echo "build-local: warning: no REVENUECAT_ANDROID_KEY, this build can't sell Pro"
  # Play rejects a version code it has seen. The UTC hour as yymmddhh always beats the old CI run numbers.
  export ROADPRINT_VERSION_CODE=${VERSION_CODE:-$(date -u +%y%m%d%H)}
  export RP_TESTER_PRO=$([ "$TESTER_PRO" = 1 ] && echo YES || echo NO)
  gradle -p android :app:bundleRelease
  NAME=$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' android/app/build.gradle.kts | head -1)
  AAB=$OUT/roadprint-$NAME-$ROADPRINT_VERSION_CODE$([ "$TESTER_PRO" = 1 ] && echo -testerpro).aab
  cp android/app/build/outputs/bundle/release/app-release.aab "$AAB"
  jarsigner -verify "$AAB" | tail -1
  [ "$TESTER_PRO" = 1 ] && echo "Tester Pro build: every install gets Pro free for 90 days. Closed testing only, never production."
  echo "Release bundle: $AAB"
  if [ -n "$TRACK" ]; then
    [ -n "${PLAY_SERVICE_ACCOUNT_JSON:-}" ] || fail "set PLAY_SERVICE_ACCOUNT_JSON to upload (docs/release/AGENT_STORE_ACCESS.md)"
    python3 Tools/stores/play_upload.py "$AAB" --track "$TRACK"
  fi
fi
