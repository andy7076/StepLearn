#!/usr/bin/env bash
set -euo pipefail
# Requires cached Gradle release dependencies, the local U-App key and the original signing key.
cd "$(dirname "$0")/.."
bt="$ANDROID_HOME/build-tools/36.0.0"
test -f "$HOME/.android/debug.keystore" || { echo "Original signing key required" >&2; exit 1; }
./gradlew --offline :app:assembleRelease
unsigned="$PWD/app/build/outputs/apk/release/app-release-unsigned.apk"
test -s "$unsigned"
output="$PWD/build/standalone"
mkdir -p "$output"
output="$(mktemp -d "$output"/run.XXXXXXXX)"
"$bt/zipalign" -P 16 -f 4 "$unsigned" "$output/aligned.apk"
"$bt/apksigner" sign --ks "$HOME/.android/debug.keystore" --ks-pass pass:android --ks-key-alias androiddebugkey --key-pass pass:android --out "$output/step.apk" "$output/aligned.apk"
"$bt/apksigner" verify --verbose "$output/step.apk"
./checks/verify-signature.sh "$bt/apksigner" "$output/step.apk"
python3 checks/check-shortcuts.py "$output/step.apk"
echo "$output/step.apk"
