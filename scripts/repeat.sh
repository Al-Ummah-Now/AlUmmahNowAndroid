#!/usr/bin/env bash
set -uo pipefail
here=$(dirname "$0")
"$here/emulator-ready.sh"
mkdir -p emulator-screenshots
"$here/emulator-launcher-watch.sh" > emulator-screenshots/watch.txt 2>&1 &
watch=$!
failed=0
case "$RUN" in fixed*) times=4 ;; *) times=2 ;; esac
for i in $(seq $times); do
  ./gradlew :viewer-mobile:connectedQaDebugAndroidTest --rerun -Pandroid.testInstrumentationRunnerArguments.class=net.alummahnow.viewer.BackThenPlayAnotherDeviceTest || failed=$((failed + 1))
  mkdir -p "emulator-screenshots/$i"
  find viewer-mobile/build/outputs/androidTest-results -name 'TEST-*.xml' -exec cp {} "emulator-screenshots/$i/" \;
  cat "emulator-screenshots/$i/"*.xml | grep -E "<testsuite |<testcase|AssertionError|ComparisonFailure|IllegalState" | cut -c1-260 | sed "s/^/REPEAT $i /"
done
echo "REPEATS failed: $failed of $times"
sed 's/^/WATCH /' emulator-screenshots/watch.txt
kill $watch
# The launcher is frozen on purpose: Android reports it, and the watch must end that.
adb root; sleep 5; adb wait-for-device
"$here/emulator-launcher-watch.sh" > emulator-screenshots/watch-frozen.txt 2>&1 &
watch=$!
adb shell input keyevent KEYCODE_HOME; sleep 5
adb shell 'kill -STOP $(pidof com.google.android.apps.nexuslauncher)'
adb shell input keyevent KEYCODE_DPAD_DOWN & adb shell input keyevent KEYCODE_DPAD_DOWN &
for i in $(seq 25); do
  adb shell dumpsys window windows | grep -oE "Application Not Responding: [A-Za-z0-9._]+" | sort -u | sed "s/^/FROZEN $i /"
  sleep 1
done
sed 's/^/FROZEN watch: /' emulator-screenshots/watch-frozen.txt
kill $watch
[ "$failed" = 0 ]
