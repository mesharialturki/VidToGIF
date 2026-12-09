#!/usr/bin/env bash
# Installs the debug APK on the running emulator, starts it and runs smoke-test.mjs.
set -uo pipefail
APK=android/app/build/outputs/apk/debug/app-debug.apk
OUT=test-output
mkdir -p "$OUT"

adb install -r "$APK"
adb shell am start -n com.gifstudio.app/.MainActivity
sleep 10

PID=$(adb shell pidof com.gifstudio.app | tr -d '\r')
echo "App process: $PID"
adb forward tcp:9222 "localabstract:webview_devtools_remote_${PID}"

node tests/android/smoke-test.mjs tests/android/fixtures/clip-1.mp4 tests/android/fixtures/clip-2.mp4 "$OUT"
STATUS=$?

adb shell 'ls -la "/sdcard/Pictures/GIF Studio" "/sdcard/Movies/GIF Studio"' 2>&1 | tee "$OUT/gallery.txt"
adb logcat -d | grep -iE "chromium|gifstudio|AndroidRuntime|MediaCodec" | tail -400 > "$OUT/logcat.txt"
exit $STATUS
