#!/usr/bin/env bash
set -euo pipefail
"$(dirname "$0")/emulator-ready.sh"
adb logcat -G 16M
./gradlew :viewer-mobile:connectedQaDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=net.alummahnow.viewer.BackThenPlayAnotherDeviceTest#lateSurface || true
adb logcat -d -s BLACKTEST > black.txt || true
grep -rh BLACKTEST viewer-mobile/build/outputs/androidTest-results | sort -u || cat black.txt
