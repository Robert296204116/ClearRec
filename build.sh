#!/usr/bin/env bash
# Linux, JDK 17, SDK platform 35 and build tools 35.0.0. No Gradle daemon required.
set -euo pipefail
cd "$(dirname "$0")"
bash tools/deps.sh android
tools="$ANDROID_HOME/build-tools/35.0.0"
sdk="$ANDROID_HOME/platforms/android-35/android.jar"
src=app/src/main
out=build/android
rm -rf "$out"
mkdir -p "$out"/{classes,dex,gen}
unzip -q .cache/ort.aar 'classes.jar' 'jni/*' -d "$out"
mv "$out/jni" "$out/lib"
"$tools/aapt2" compile --dir "$src/res" -o "$out/res.zip"
"$tools/aapt2" link --rename-manifest-package org.clearrec.offline -I "$sdk" --manifest "$src/AndroidManifest.xml" -A "$src/assets" \
   --java "$out/gen" -o "$out/init.apk" "$out/res.zip"
javac --release 11 -encoding UTF-8 -cp "$sdk:$out/classes.jar" -d "$out/classes" "$out"/gen/org/clearrec/*.java "$src"/java/org/clearrec/*.java
jar cf "$out/app.jar" -C "$out/classes" .
"$tools/d8" --release --lib "$sdk" --min-api 26 --output "$out/dex" "$out/app.jar" "$out/classes.jar"
(cd "$out"; cp dex/*.dex .; zip -q init.apk classes*.dex lib/*/*.so)
"$tools/zipalign" -P 16 -f 4 "$out/init.apk" "$out/aligned.apk"
key="${CLEARREC_KEY:-.cache/alpha.jks}"
if [[ -z "${CLEARREC_KEY:-}" ]];then
  umask 077
  if [[ ! -e .cache/key.pass ]];then (umask 077; openssl rand -hex 24 > .cache/key.pass);fi
  export CLEARREC_PASS=$(cat .cache/key.pass)
  if [[ ! -f "$key" ]];then
    keytool -genkeypair -alias clearrec -keyalg RSA -keysize 3072 -validity 3650 -keystore "$key" \
      -storepass:env CLEARREC_PASS -keypass:env CLEARREC_PASS -dname "CN=ClearRec local test" -noprompt
  fi
fi
"$tools/apksigner" sign --ks "$key" --ks-pass env:CLEARREC_PASS --out build/ClearRec-0.4.0-alpha.apk "$out/aligned.apk"
apk=build/ClearRec-0.4.0-alpha.apk
"$tools/apksigner" verify --verbose --print-certs "$apk"
"$tools/aapt" dump permissions "$apk" |tee build/permissions.txt
if grep -q INTERNET build/permissions.txt;then exit 1;fi
sha256sum "$apk"
