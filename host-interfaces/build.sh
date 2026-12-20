#!/usr/bin/env bash
# Compile-check the generated host interfaces against the public Android 10 SDK.
set -euo pipefail
cd "$(dirname "$0")"
JAR=../build/android29.jar
[ -s "$JAR" ] || { mkdir -p ../build; curl -fsSL -o "$JAR" https://raw.githubusercontent.com/Sable/android-platforms/master/android-29/android.jar; }
rm -rf out && mkdir out
javac -d out -cp "$JAR" $(find src compile-only -name '*.java')
echo "OK: $(find out -name '*.class' | wc -l) classes"
