#!/usr/bin/env bash
# Publishes both apps where they look for their own updates.
set -euo pipefail

mkdir apks
cp app/build/outputs/apk/debug/app-debug.apk apks/wrist-gestures-watch.apk
cp phone/build/outputs/apk/debug/phone-debug.apk apks/wrist-gestures-phone.apk

fingerprint=$(keytool -list -v -keystore "$ANDROID_USER_HOME/debug.keystore" -storepass android |
  sed -n 's/.*SHA256: //p' | tr -d ':' | tr 'A-F' 'a-f')
apksigner=$(printf '%s\n' "$ANDROID_HOME"/build-tools/*/apksigner | sort -V | tail -1)
for apk in apks/*.apk; do
  certificates=$("$apksigner" verify --print-certs "$apk")
  if [ -z "$fingerprint" ] || ! grep -qF "$fingerprint" <<<"$certificates"; then
    echo "::error::$apk isn't signed with the saved key, so it couldn't update the installed app."
    exit 1
  fi
done

hash() { sha256sum "$1" | cut -d' ' -f1; }
cat > apks/release.txt <<END
build=$GITHUB_RUN_NUMBER
phone=$(hash apks/wrist-gestures-phone.apk)
watch=$(hash apks/wrist-gestures-watch.apk)
END

gh release upload "$RELEASE" apks/*.apk --clobber
# Last, because this file tells the apps that a new build is ready.
gh release upload "$RELEASE" apks/release.txt --clobber
