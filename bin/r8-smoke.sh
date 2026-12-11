#!/usr/bin/env bash
# R8 smoke on a running emulator or device: builds the minified releaseLocal variant (release rules, debug key),
# installs it and runs the in-app probe, which exercises what minification can break: the generated JSON
# serializers and libsodium's Argon2id through JNA. Passes only when the log shows every step "ok".
set -euo pipefail
cd "$(dirname "$0")/.."
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
adb="$sdk/platform-tools/adb"

./gradlew :app:assembleReleaseLocal --max-workers="${GRADLE_WORKERS:-2}"
apk="$(ls app/build/outputs/apk/releaseLocal/*.apk | head -1)"
"$adb" install -r "$apk" >/dev/null
"$adb" logcat -c
"$adb" shell am start -n it.micheledg.materialious.local/it.micheledg.materialious.app.MainActivity --ez argon_probe true >/dev/null

for _ in $(seq 1 60); do
  "$adb" logcat -d -s ArgonProbe:I | grep -q "sensitive" && break
  sleep 2
done
log="$("$adb" logcat -d -s ArgonProbe:I)"
echo "$log"
for step in "json: ok" "interactive (2 passes, 64 MiB): ok" "sensitive (4 passes, 1 GiB): ok"; do
  grep -qF "$step" <<<"$log" || { echo "R8 smoke FAILED at: $step" >&2; exit 1; }
done
if "$adb" logcat -d -b crash | grep -q "it.micheledg.materialious.local"; then echo "R8 smoke FAILED: the app crashed" >&2; exit 1; fi
echo "R8 smoke passed"
