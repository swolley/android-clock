#!/usr/bin/env bash
# Builds the signed release APK. Creates release.jks + keystore.properties on first run (both git-ignored).
set -euo pipefail
cd "$(dirname "$0")/.."

if [ ! -f release.jks ] || [ ! -f keystore.properties ]; then
  if [ -f release.jks ]; then
    echo "release.jks exists but keystore.properties is missing: cannot recover the password." >&2
    exit 1
  fi
  PASS="$(head -c 48 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' | head -c 32)"
  keytool -genkeypair -v -keystore release.jks -alias sveglia -keyalg RSA -keysize 4096 \
    -validity 10000 -dname "CN=Sveglia" -storepass "$PASS" -keypass "$PASS" >/dev/null
  umask 077
  cat > keystore.properties <<EOP
storeFile=release.jks
storePassword=$PASS
keyAlias=sveglia
keyPassword=$PASS
EOP
  echo "Created release.jks and keystore.properties. BACK THEM UP: needed for every future update."
fi

./gradlew assembleRelease
echo "APK: app/build/outputs/apk/release/app-release.apk"
