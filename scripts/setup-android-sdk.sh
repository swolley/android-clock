#!/usr/bin/env bash
# Installs the Android SDK command-line tools and required packages into
# $HOME/android-sdk and writes local.properties. Idempotent.
set -euo pipefail

SDK_DIR="${ANDROID_SDK_ROOT:-$HOME/android-sdk}"
REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TOOLS_ZIP="commandlinetools-linux-9862592_latest.zip"
TOOLS_URL="https://dl.google.com/android/repository/${TOOLS_ZIP}"
SDKMANAGER="$SDK_DIR/cmdline-tools/latest/bin/sdkmanager"

mkdir -p "$SDK_DIR"

if [ ! -x "$SDKMANAGER" ]; then
  tmp="$(mktemp -d)"
  trap 'rm -rf "$tmp"' EXIT
  curl -fsSL -o "$tmp/$TOOLS_ZIP" "$TOOLS_URL"
  unzip -q "$tmp/$TOOLS_ZIP" -d "$tmp/extract"
  mkdir -p "$SDK_DIR/cmdline-tools"
  rm -rf "$SDK_DIR/cmdline-tools/latest"
  mv "$tmp/extract/cmdline-tools" "$SDK_DIR/cmdline-tools/latest"
fi

yes | "$SDKMANAGER" --sdk_root="$SDK_DIR" --licenses >/dev/null || true
"$SDKMANAGER" --sdk_root="$SDK_DIR" "platform-tools" "platforms;android-36" "build-tools;36.0.0"

echo "sdk.dir=$SDK_DIR" > "$REPO_ROOT/local.properties"
echo "Android SDK ready in $SDK_DIR"
