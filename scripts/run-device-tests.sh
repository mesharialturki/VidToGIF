#!/usr/bin/env bash
# Runs the instrumented tests on the connected emulator and collects screenshots/frames.
set -uo pipefail
OUT=device-test-output
mkdir -p "$OUT"
PKG=com.videoeditor.app

adb install -r -g app/build/outputs/apk/debug/app-debug.apk
adb install -r -g app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0

adb logcat -c
adb shell am instrument -w -r ${INSTRUMENT_ARGS:-} "$PKG.test/androidx.test.runner.AndroidJUnitRunner" | tee "$OUT/instrumentation.txt"

adb pull "/sdcard/Android/data/$PKG/files/test-output" "$OUT/" || true
adb logcat -d > "$OUT/logcat.txt"

# Human-readable summary
grep -E "INSTRUMENTATION_STATUS: (class|test)=|INSTRUMENTATION_STATUS_CODE: -?[0-9]" "$OUT/instrumentation.txt" \
  | paste - - - | sed -E 's/INSTRUMENTATION_STATUS: class=com.videoeditor.app.//; s/INSTRUMENTATION_STATUS: test=/./; s/INSTRUMENTATION_STATUS_CODE: //' \
  | awk '{ code=$NF; if (code=="1") next; status = (code=="0") ? "PASS" : "FAIL"; print status, $1 $2 }' > "$OUT/summary.txt"
cat "$OUT/summary.txt"

if grep -q "FAILURES!!!\|INSTRUMENTATION_FAILED\|Process crashed" "$OUT/instrumentation.txt"; then exit 1; fi
grep -q "^OK (" "$OUT/instrumentation.txt"
