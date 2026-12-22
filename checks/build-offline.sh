#!/usr/bin/env bash
set -eu
# Local SDK build for offline machines. Requires JDK 17 and an existing Android debug key.
cd "$(dirname "$0")/.."
src="$PWD/app/src/main"
code="$(awk '/^[[:space:]]*versionCode / {print $2}' app/build.gradle)"
name="$(awk '/^[[:space:]]*versionName / {print $2}' app/build.gradle | tr -d "'")"
test -n "$code" && test -n "$name"
output="$PWD/build/standalone"
mkdir -p "$output"
output="$(mktemp -d "$output"/run.XXXXXXXX)"
mkdir -p "$output"/{classes,gen,dex}
cd "$output"
bt="$ANDROID_HOME/build-tools/36.0.0"
sdk="$ANDROID_HOME/platforms/android-36/android.jar"
sed 's/<manifest xmlns/<manifest package="cn.step.learn" xmlns/' "$src/AndroidManifest.xml" >AndroidManifest.xml
"$bt/aapt2" compile --dir "$src/res" -o compiled.zip
"$bt/aapt2" link --manifest AndroidManifest.xml --min-sdk-version 26 --target-sdk-version 36 --version-code "$code" --version-name "$name" -I "$sdk" -A "$src/assets" --java gen -o bare.apk compiled.zip
javac -encoding UTF-8 --release 17 -cp "$sdk" -d classes "$src"/java/cn/step/learn/*.java gen/cn/step/learn/R.java
"$bt/d8" --release --min-api 26 --lib "$sdk" --output dex classes/cn/step/learn/*.class
cp bare.apk unsigned.apk
(cd dex && zip -q ../unsigned.apk classes.dex)
"$bt/zipalign" -p -f 4 unsigned.apk aligned.apk
"$bt/apksigner" sign --ks "$HOME/.android/debug.keystore" --ks-pass pass:android --ks-key-alias androiddebugkey --key-pass pass:android --out step.apk aligned.apk
"$bt/apksigner" verify --verbose step.apk
echo "$output/step.apk"
