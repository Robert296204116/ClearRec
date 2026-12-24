#!/usr/bin/env bash
set -eu
mkdir -p .cache
fetch() {
  local dest=$1 hash=$2 url=$3
  if ! test -e "$dest"; then
    curl --fail --location --retry 2 "$url" -o "$dest.part"
    mv "$dest.part" "$dest"
  fi
  echo "$hash  $dest" | sha256sum --check -
}
ort=https://repo.maven.apache.org/maven2/com/microsoft/onnxruntime
if test "$1" = android;then
  fetch .cache/ort.aar 04a4617a9c797cf49225595e45b5546081cb34c86ac817581141577d3b7dbfe2 "$ort/onnxruntime-android/1.22.0/onnxruntime-android-1.22.0.aar"
else
  fetch .cache/ort.jar 41bb3b51b6a2e489cd39f538d5a1c74e4333845ab1ccad63e752b6f19ebeee45 "$ort/onnxruntime/1.22.0/onnxruntime-1.22.0.jar"
fi
echo "b4718df6228e7bdf1a8a435cf98f838636eb2fd331acabf86ba87c5192ebcb87  app/src/main/assets/gtcrn.onnx"|sha256sum --check -
