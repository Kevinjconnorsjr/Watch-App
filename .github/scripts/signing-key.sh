#!/usr/bin/env bash
# Gets the one key that signs both apps. Android refuses an update signed with a different key.
set -euo pipefail

export ANDROID_USER_HOME="$HOME/.android"
keystore="$ANDROID_USER_HOME/debug.keystore"
encrypted=signing-key.enc
cipher=(openssl enc -aes-256-cbc -pbkdf2 -iter 1000000 -pass env:SIGNING_PASSWORD)

if [ "${#SIGNING_PASSWORD}" -lt 32 ]; then
  echo "::error::Add a repository secret named SIGNING_PASSWORD with at least 32 random characters."
  exit 1
fi

mkdir -p "$ANDROID_USER_HOME"
# GitHub sets XDG_CONFIG_HOME, which would make the build look for the key in another folder.
echo "ANDROID_USER_HOME=$ANDROID_USER_HOME" >> "$GITHUB_ENV"

gh release view "$RELEASE" >/dev/null 2>&1 ||
  gh release create "$RELEASE" --prerelease --target "$GITHUB_SHA" --title "Latest build" \
    --notes "The newest phone and watch apps. This page is updated after every push."

assets=$(gh release view "$RELEASE" --json assets --jq '.assets[].name')
if grep -qx "$encrypted" <<<"$assets"; then
  gh release download "$RELEASE" --pattern "$encrypted" --dir "$RUNNER_TEMP"
  "${cipher[@]}" -d -in "$RUNNER_TEMP/$encrypted" -out "$keystore"
else
  echo "::warning::Made a new signing key. Apps from earlier builds have to be uninstalled first."
  keytool -genkeypair -keystore "$keystore" -storepass android -alias androiddebugkey \
    -keyalg RSA -keysize 2048 -validity 10950 -dname "CN=Wrist Gestures"
  "${cipher[@]}" -salt -in "$keystore" -out "$RUNNER_TEMP/$encrypted"
  "${cipher[@]}" -d -in "$RUNNER_TEMP/$encrypted" | cmp - "$keystore"
  gh release upload "$RELEASE" "$RUNNER_TEMP/$encrypted"
fi
