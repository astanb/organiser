#!/usr/bin/env bash
# Build a debug APK with the Android SDK and a JDK.
set -eu
cd "$(dirname "$0")"
sdk=${ANDROID_HOME:-"$HOME/Library/Android/sdk"}
bt="$sdk/build-tools/${BUILD_TOOLS_VERSION:-35.0.0}"
api="$sdk/platforms/android-${ANDROID_API:-35}/android.jar"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/classes" "$tmp/dex" build
javac -source 8 -target 8 -cp "$api" -d "$tmp/classes" src/uk/jenis/organiser/*.java
"$bt/d8" --min-api 26 --lib "$api" --output "$tmp/dex" "$tmp"/classes/uk/jenis/organiser/*.class
"$bt/aapt2" link -I "$api" --manifest AndroidManifest.xml -A assets -o "$tmp/base.apk"
(cd "$tmp/dex" && zip -q "$tmp/base.apk" classes.dex)
"$bt/zipalign" -f 4 "$tmp/base.apk" "$tmp/aligned.apk"
key="$HOME/.android/debug.keystore"
if [[ ! -f "$key" ]]; then
    mkdir -p "$(dirname "$key")"
    keytool -genkeypair -keystore "$key" -storepass android -keypass android -alias androiddebugkey -dname "CN=Android Debug" -keyalg RSA -validity 10000
fi
"$bt/apksigner" sign --ks "$key" --ks-pass pass:android --out build/organiser.apk "$tmp/aligned.apk"
"$bt/apksigner" verify build/organiser.apk
