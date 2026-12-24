#!/usr/bin/env bash
# Isolated test instrumentation for a disposable emulator. Not included in ClearRec.
set -euo pipefail
out=build/ui
mkdir -p "$out/classes"
sdk="$ANDROID_HOME/platforms/android-35/android.jar"
tools="$ANDROID_HOME/build-tools/35.0.0"
cat > "$out/AndroidManifest.xml" <<'XML'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="org.clearrec.uitest">
    <uses-sdk android:minSdkVersion="30" android:targetSdkVersion="35"/>
    <application android:label="ClearRec emulator test" android:debuggable="true"/>
    <instrumentation android:name=".Screen" android:targetPackage="org.clearrec.uitest"/>
</manifest>
XML
javac --release 11 -cp "$sdk" -d "$out/classes" lab/Screen.java
jar cf "$out/ui.jar" -C "$out/classes" .
"$tools/d8" --lib "$sdk" --min-api 30 --output "$out" "$out/ui.jar"
"$tools/aapt2" link -I "$sdk" --manifest "$out/AndroidManifest.xml" -o "$out/ui.apk"
(cd "$out"; zip -q ui.apk classes.dex)
if [[ ! -e "$out/session.jks" ]]; then
  keytool -genkeypair -keystore "$out/session.jks" -storepass android -keypass android -alias test -keyalg RSA -dname "CN=Disposable Test Runner" -validity 2 -noprompt
fi
"$tools/apksigner" sign --ks "$out/session.jks" --ks-pass pass:android "$out/ui.apk"
