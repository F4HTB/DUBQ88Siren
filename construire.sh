#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
sdk="$HOME/Android/Sdk"
bt="$sdk/build-tools/36.0.0"
api="$sdk/platforms/android-36/android.jar"
if ! command -v javac >/dev/null; then
  echo "Installe le JDK avec sudo apt install openjdk-17-jdk puis relance ce script."
  exit 1
fi
[[ -f "$api" && -x "$bt/d8" ]] || { echo "SDK Android 36 ou Build Tools 36.0.0 absent"; exit 1; }
d=$(mktemp -d)
trap 'rm -rf "$d"' EXIT
mkdir "$d/classes" "$d/dex" "$d/test"
javac --release 8 -encoding UTF-8 -d "$d/test" Synth.java Test.java
java -cp "$d/test" fr.dub.q88.Test
javac --release 8 -encoding UTF-8 -cp "$api" -d "$d/classes" Main.java Synth.java
"$bt/d8" --min-api 17 --lib "$api" --output "$d/dex" "$d/classes/fr/dub/q88/"*.class
"$bt/aapt2" compile --dir res -o "$d/res.zip"
"$bt/aapt2" link -I "$api" --manifest AndroidManifest.xml "$d/res.zip" -o "$d/app.apk"
jar uf "$d/app.apk" -C "$d/dex" classes.dex
"$bt/zipalign" -f 4 "$d/app.apk" "$d/aligned.apk"
key="$HOME/.android/dubq88-local.jks"
mkdir -p "$HOME/.android"
if [[ ! -f "$key" ]]; then
  (umask 077; keytool -genkeypair -keystore "$key" -storepass android -keypass android -alias dubq88 -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=DubQ88 Local")
fi
"$bt/apksigner" sign --ks "$key" --ks-pass pass:android --key-pass pass:android --min-sdk-version 17 --v1-signing-enabled true --out "$d/DubQ88.apk" "$d/aligned.apk"
"$bt/apksigner" verify --verbose --min-sdk-version 17 "$d/DubQ88.apk"
cp "$d/DubQ88.apk" DubQ88.apk
echo "APK vérifié et prêt à installer."
if [[ "${1:-}" == "--installer" ]]; then
  adb=(/usr/bin/adb)
  "${adb[@]}" install -r DubQ88.apk
  "${adb[@]}" shell am start -n fr.dub.q88/.Main
fi
