#!/bin/sh
# Builds the Test Drive (testdrive/), a storage provider that misbehaves on request, into build/testdrive.apk.
# Needs the Android SDK (ANDROID_HOME, or ~/Android/Sdk), a JDK, and the Android debug key, which any Android build makes.
set -eu
here=$(cd "$(dirname "$0")" && pwd)
sdk=${ANDROID_HOME:-$HOME/Android/Sdk}
tools=$(ls -d "$sdk"/build-tools/*/ | sort -V | tail -1)
jar=$(ls -d "$sdk"/platforms/android-*/android.jar | sort -V | tail -1)
key=$HOME/.android/debug.keystore
[ -f "$key" ] || { echo "No debug key at $key: build the app once first" >&2; exit 1; }
out=$here/../../build/testdrive
rm -rf "$out"
mkdir -p "$out/classes"
javac --release 11 -d "$out/classes" -classpath "$jar" "$here"/testdrive/src/dev/testdrive/*.java
"${tools}d8" --output "$out" --lib "$jar" --min-api 26 "$out"/classes/dev/testdrive/*.class
"${tools}aapt2" link -o "$out/unsigned.apk" --manifest "$here/testdrive/AndroidManifest.xml" -I "$jar"
(cd "$out" && zip -qj unsigned.apk classes.dex)
"${tools}zipalign" -f 4 "$out/unsigned.apk" "$out/aligned.apk"
# The debug key's password is the Android SDK's published default.
"${tools}apksigner" sign --ks "$key" --ks-pass pass:android --out "$out/testdrive.apk" "$out/aligned.apk"
echo "APK: $(cd "$out" && pwd)/testdrive.apk"
