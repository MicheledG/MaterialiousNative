#!/usr/bin/env bash
# Builds the release APK and signs it with the owner's release key, the way .github/workflows/fork-android.yml
# does (zipalign 16 KB, apksigner, no v4 file). The key alias and passwords come from
# ~/.materialious/android-release.env and the keystore from ~/.materialious/android-release.jks; nothing is
# printed, and the signed APK lands in app/build/outputs/signed/.
set -euo pipefail
cd "$(dirname "$0")/.."

env_file="${MATERIALIOUS_RELEASE_ENV:-$HOME/.materialious/android-release.env}"
keystore="${MATERIALIOUS_RELEASE_KEYSTORE:-$HOME/.materialious/android-release.jks}"
[ -r "$env_file" ] && [ -r "$keystore" ] || { echo "release key files are missing" >&2; exit 1; }

set -a; . "$env_file"; set +a
export ANDROID_KEY_PASSWORD="${ANDROID_KEY_PASSWORD:-${ANDROID_KEYSTORE_PASSWORD:-}}"
for v in ANDROID_KEY_ALIAS ANDROID_KEYSTORE_PASSWORD ANDROID_KEY_PASSWORD; do
  [ -n "${!v:-}" ] || { echo "$v is not set in the env file" >&2; exit 1; }
done

./gradlew :app:assembleRelease --max-workers="${GRADLE_WORKERS:-2}"

sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
tools="$(ls -d "$sdk"/build-tools/* | sort -V | tail -1)"
unsigned="$(ls app/build/outputs/apk/release/*-unsigned.apk | head -1)"
out=app/build/outputs/signed
mkdir -p "$out"
tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT

"$tools/zipalign" -f -P 16 4 "$unsigned" "$tmp/aligned.apk"
"$tools/apksigner" sign \
  --ks "$keystore" --ks-key-alias "$ANDROID_KEY_ALIAS" \
  --ks-pass env:ANDROID_KEYSTORE_PASSWORD --key-pass env:ANDROID_KEY_PASSWORD \
  --v4-signing-enabled false --out "$out/materialious-native.apk" "$tmp/aligned.apk"
"$tools/apksigner" verify "$out/materialious-native.apk"
echo "signed: $out/materialious-native.apk"
