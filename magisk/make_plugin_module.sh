#!/usr/bin/env bash
# Builds a systemless Magisk module that only drops the (unmodified) plugin APK at /system/etc/hyperos_cc/.
# Usage: put MIUISystemUIPlugin.apk in inputs/ then run ./magisk/make_plugin_module.sh   (needs: zip)
set -euo pipefail
cd "$(dirname "$0")/.."
APK=inputs/MIUISystemUIPlugin.apk
[ -f "$APK" ] || { echo "missing $APK"; exit 1; }
rm -rf build/mod && mkdir -p build/mod/system/etc/hyperos_cc
cp -r magisk/template/. build/mod/
cp "$APK" build/mod/system/etc/hyperos_cc/MIUISystemUIPlugin.apk
OUT="$PWD/build/HyperCC-plugin-payload.zip"
rm -f "$OUT"; (cd build/mod && zip -qr "$OUT" .)
echo "built $OUT"; unzip -l "$OUT" | tail -n +4 | head -10
