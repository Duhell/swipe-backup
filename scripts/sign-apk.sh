#!/usr/bin/env bash
set -euo pipefail
umask 077
cd "$(dirname "$0")/.."
: "${ANDROID_KEYSTORE_BASE64:?Missing Android signing key}"
: "${ANDROID_KEYSTORE_PASSWORD:?Missing Android signing password}"
: "${ANDROID_HOME:?Set ANDROID_HOME}"
: "${GITHUB_REF_NAME:?Set GITHUB_REF_NAME to the version tag}"
node scripts/release.mjs notes "$GITHUB_REF_NAME" >/dev/null
tools="$ANDROID_HOME/build-tools/35.0.0"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
printf '%s' "$ANDROID_KEYSTORE_BASE64" | base64 -d > "$work/release.p12"
unset ANDROID_KEYSTORE_BASE64
input=mobile/android/app/build/outputs/apk/release/app-release-unsigned.apk
mkdir -p dist-release
output="dist-release/Swipe-Backup-$GITHUB_REF_NAME-android.apk"
"$tools/zipalign" -P 16 -f 4 "$input" "$work/aligned.apk"
"$tools/apksigner" sign --ks "$work/release.p12" --ks-key-alias swipe-backup --v4-signing-enabled false \
  --ks-pass env:ANDROID_KEYSTORE_PASSWORD --key-pass env:ANDROID_KEYSTORE_PASSWORD \
  --out "$output" "$work/aligned.apk"
"$tools/apksigner" verify --verbose "$output"
