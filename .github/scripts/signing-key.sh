#!/usr/bin/env bash
# Restores the key that signs both apps. Android refuses an update signed with a different key.
set -euo pipefail

keystore="$HOME/.android/debug.keystore"
encrypted=signing-key.enc
cipher=(openssl enc -aes-256-cbc -pbkdf2 -iter 1000000 -pass env:SIGNING_PASSWORD)

gh release view "$RELEASE" >/dev/null 2>&1 ||
  gh release create "$RELEASE" --prerelease --target "$GITHUB_SHA" --title "Latest build" \
    --notes "The newest phone and watch apps. This page is updated after every push."

if [ -n "$SIGNING_PASSWORD" ] && [ "${#SIGNING_PASSWORD}" -lt 32 ]; then
  echo "::error::SIGNING_PASSWORD must have at least 32 characters, because the encrypted key is public."
  exit 1
fi

assets=$(gh release view "$RELEASE" --json assets --jq '.assets[].name')
if grep -qx "$encrypted" <<<"$assets"; then
  if [ -z "$SIGNING_PASSWORD" ]; then
    echo "::error::The SIGNING_PASSWORD secret is missing, so the signing key can't be opened."
    exit 1
  fi
  gh release download "$RELEASE" --pattern "$encrypted" --dir "$RUNNER_TEMP"
  mkdir -p "$(dirname "$keystore")"
  "${cipher[@]}" -d -in "$RUNNER_TEMP/$encrypted" -out "$keystore"
elif [ ! -f "$keystore" ]; then
  echo "::error::The signing key is gone. A new one would make both apps need reinstalling."
  exit 1
elif [ -z "$SIGNING_PASSWORD" ]; then
  echo "::warning::Add the SIGNING_PASSWORD secret soon. GitHub deletes the signing key after 7 unused days."
else
  "${cipher[@]}" -salt -in "$keystore" -out "$RUNNER_TEMP/$encrypted"
  "${cipher[@]}" -d -in "$RUNNER_TEMP/$encrypted" | cmp - "$keystore"
  gh release upload "$RELEASE" "$RUNNER_TEMP/$encrypted"
  gh cache delete "$KEY_CACHE"
fi
