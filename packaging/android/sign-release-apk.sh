#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 2 || ! -f "$1" ]]; then
  echo "Usage: $0 <unsigned.apk> <signed.apk>" >&2
  exit 2
fi

: "${ANDROID_RELEASE_KEYSTORE_BASE64:?Missing release keystore}"
: "${ANDROID_RELEASE_KEYSTORE_PASSWORD:?Missing keystore password}"
: "${ANDROID_RELEASE_KEY_ALIAS:?Missing key alias}"
: "${ANDROID_RELEASE_KEY_PASSWORD:?Missing key password}"

tools="${ANDROID_HOME:?Set ANDROID_HOME}/build-tools/37.0.0"
# Gradle aligns the APK during assembly. Changing it after signing breaks the signature.
"$tools/zipalign" -c -P 16 4 "$1"
keystore="$(mktemp)"
trap 'rm -f "$keystore"' EXIT
printf '%s' "$ANDROID_RELEASE_KEYSTORE_BASE64" | base64 --decode > "$keystore"

"$tools/apksigner" sign \
  --ks "$keystore" \
  --ks-key-alias "$ANDROID_RELEASE_KEY_ALIAS" \
  --ks-pass env:ANDROID_RELEASE_KEYSTORE_PASSWORD \
  --key-pass env:ANDROID_RELEASE_KEY_PASSWORD \
  --v4-signing-enabled false \
  --out "$2" "$1"
"$tools/apksigner" verify --verbose --print-certs "$2"
