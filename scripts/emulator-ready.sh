#!/usr/bin/env bash
# Run before the tests on a freshly started emulator: they begin only when its launcher answers.
# The emulator action presses a key as soon as Android has booted. When the launcher is still starting it cannot answer
# within five seconds, and Android puts "Pixel Launcher isn't responding" over every app until somebody closes it. Tests
# that look at the screen (WidgetHomeScreenTest) then fail. Restarting the launcher ends that report with its process.
# Error dialogs stay on, so one that a test or an app of ours causes is still seen.
set -euo pipefail

launcher=$(adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tail -1 | tr -d '\r' | cut -d/ -f1)
[ -n "$launcher" ] || { echo "::error::The emulator names no launcher"; exit 1; }

not_responding() { adb shell dumpsys window windows | grep -oE "Application Not Responding: [A-Za-z0-9._]+" | sort -u; }

# Android's own limit for an app to answer a key.
answers() {
  local start=$SECONDS
  adb shell input keyevent KEYCODE_DPAD_DOWN
  [ $((SECONDS - start)) -lt 5 ]
}

in_front() { adb shell dumpsys window | grep "mCurrentFocus" | grep -q "$launcher/"; }

echo "Launcher $launcher; before: $(not_responding || echo "no app is reported as not responding")"
adb shell am force-stop "$launcher"
adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null

deadline=$((SECONDS + 120))
until in_front && answers && in_front && ! not_responding; do
  if [ "$SECONDS" -ge "$deadline" ]; then
    echo "::error::The emulator's launcher does not answer: $(adb shell dumpsys window | grep mCurrentFocus)"
    exit 1
  fi
  sleep 2
done
echo "The launcher answers after ${SECONDS} s"
