#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
bash tools/deps.sh desktop
mkdir -p build/lab
javac --release 11 -encoding utf-8 -cp .cache/ort.jar -d build/lab app/src/main/java/org/clearrec/{Wav,Engine,Monitor,Condition,Stereo,Session}.java lab/{Check,Render,Regression,FieldCheck}.java
java -cp build/lab:.cache/ort.jar org.clearrec.Check
java -cp build/lab:.cache/ort.jar org.clearrec.Regression
java -cp build/lab:.cache/ort.jar org.clearrec.FieldCheck
