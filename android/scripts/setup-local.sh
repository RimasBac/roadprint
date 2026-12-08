#!/usr/bin/env bash
# One-time setup of the Android build tools on the board's PC (board, 2026-12-07: Android builds run locally,
# GitHub Actions builds iOS only). Ubuntu 24.04 on x86_64: WSL2 on Windows ("wsl --install -d Ubuntu-24.04"),
# or a Linux PC. The same versions as the old android-app.yml: Swift 6.4.3 with its Swift SDK for Android,
# NDK 30, JDK 21, Gradle 9.6.0. About 4 GB of downloads, all from swift.org, Google and gradle.org.
#
#   bash android/scripts/setup-local.sh        then, in every new shell: source ~/roadprint-android-tools/env.sh
set -euo pipefail

SWIFT_VERSION=${SWIFT_VERSION:-6.4.3}
GRADLE_VERSION=${GRADLE_VERSION:-9.6.0}
CMDLINE_TOOLS=${CMDLINE_TOOLS:-13114758}
TOOLS=${RP_ANDROID_TOOLS:-$HOME/roadprint-android-tools}

[ "$(uname -m)" = x86_64 ] || { echo "setup-local: needs an x86_64 Linux (WSL2 Ubuntu 24.04 on Windows)"; exit 1; }
. /etc/os-release
[ "${VERSION_ID:-}" = 24.04 ] || echo "setup-local: tested on Ubuntu 24.04, this is ${PRETTY_NAME:-unknown}; carrying on"

echo "== System packages (JDK 21 and what the Swift toolchain needs)"
sudo apt-get update -q
sudo apt-get install -y -q openjdk-21-jdk-headless unzip curl jq python3 git binutils gnupg2 libc6-dev \
  libcurl4-openssl-dev libedit2 libgcc-13-dev libncurses-dev libpython3-dev libsqlite3-0 libstdc++-13-dev \
  libxml2-dev libz3-dev pkg-config tzdata zlib1g-dev

mkdir -p "$TOOLS"
cd "$TOOLS"

echo "== Android command-line tools, platform tools and NDK 30"
SDK=$TOOLS/android-sdk
SDKM=$SDK/cmdline-tools/latest/bin/sdkmanager
if [ ! -x "$SDKM" ]; then
  curl -fsSL "https://dl.google.com/android/repository/commandlinetools-linux-${CMDLINE_TOOLS}_latest.zip" -o cmdline-tools.zip
  rm -rf "$SDK/cmdline-tools" && mkdir -p "$SDK/cmdline-tools"
  unzip -q cmdline-tools.zip -d "$SDK/cmdline-tools" && mv "$SDK/cmdline-tools/cmdline-tools" "$SDK/cmdline-tools/latest"
  rm cmdline-tools.zip
fi
yes | "$SDKM" --sdk_root="$SDK" --licenses >/dev/null || true
NDK=$("$SDKM" --sdk_root="$SDK" --list 2>/dev/null | grep -o 'ndk;30\.[0-9.]*' | sort -V | tail -1)
[ -n "$NDK" ] || { echo "setup-local: no NDK 30 offered by sdkmanager"; exit 1; }
"$SDKM" --sdk_root="$SDK" --install platform-tools "$NDK"
NDK_HOME=$SDK/ndk/${NDK#ndk;}
# Gradle downloads the compile platform and build tools itself on the first build (licences accepted above).

echo "== Gradle $GRADLE_VERSION"
if [ ! -x "$TOOLS/gradle-$GRADLE_VERSION/bin/gradle" ]; then
  curl -fsSL "https://services.gradle.org/distributions/gradle-$GRADLE_VERSION-bin.zip" -o gradle.zip
  unzip -q gradle.zip && rm gradle.zip
fi

echo "== Swift $SWIFT_VERSION toolchain"
ID=swift-$SWIFT_VERSION-RELEASE
BRANCH=swift-$SWIFT_VERSION-release
SWIFT_DIR=$TOOLS/$ID-ubuntu24.04
if [ ! -x "$SWIFT_DIR/usr/bin/swift" ]; then
  curl -fsSL "https://download.swift.org/$BRANCH/ubuntu2404/$ID/$ID-ubuntu24.04.tar.gz" | tar xz -C "$TOOLS"
fi
SWIFT=$SWIFT_DIR/usr/bin/swift

echo "== Swift SDK for Android"
if ! "$SWIFT" sdk list | grep -qi android; then
  curl -fsSL "https://download.swift.org/$BRANCH/android-sdk/$ID/${ID}_android.artifactbundle.tar.gz" -o android-sdk.tar.gz
  "$SWIFT" sdk install android-sdk.tar.gz
  rm android-sdk.tar.gz
fi
# The bundle links the NDK's sysroot with its own setup script (as skiptools/swift-android-action runs it).
for root in "$HOME/.swiftpm/swift-sdks" "$HOME/.config/swiftpm/swift-sdks"; do
  find "$root" -path '*android*' -name setup-android-sdk.sh 2>/dev/null | while read -r script; do
    ANDROID_NDK_HOME=$NDK_HOME bash "$script"
  done
done

cat > "$TOOLS/env.sh" <<EOF
# RoadPrint Android build tools (android/scripts/setup-local.sh). Source this in every new shell.
export RP_ANDROID_TOOLS="$TOOLS"
export ANDROID_HOME="$SDK"
export ANDROID_SDK_ROOT="$SDK"
export ANDROID_NDK_HOME="$NDK_HOME"
export ANDROID_NDK_ROOT="$NDK_HOME"
export JAVA_HOME="\$(dirname "\$(dirname "\$(readlink -f "\$(command -v java)")")")"
export PATH="$SWIFT_DIR/usr/bin:$TOOLS/gradle-$GRADLE_VERSION/bin:$SDK/platform-tools:\$PATH"
EOF

echo
echo "Done. Swift SDKs: $("$SWIFT" sdk list | tr '\n' ' ')"
echo "Next: source $TOOLS/env.sh && bash android/scripts/build-local.sh"
