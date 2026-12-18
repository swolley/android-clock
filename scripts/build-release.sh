#!/usr/bin/env bash
# Builds the signed release APK. Creates release.jks + keystore.properties on first run (both git-ignored).
set -euo pipefail
cd "$(dirname "$0")/.."

if [ -f release.jks ] && [ ! -f keystore.properties ]; then
  echo "ERROR: release.jks exists but keystore.properties is missing: the password cannot be recovered. Restore keystore.properties (or remove release.jks only if you accept losing update compatibility)." >&2
  exit 1
fi
if [ -f keystore.properties ] && [ ! -f release.jks ]; then
  echo "ERROR: keystore.properties exists but release.jks is missing. Restore release.jks from backup (a new key would break updates)." >&2
  exit 1
fi

if [ ! -f release.jks ]; then
  umask 077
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
