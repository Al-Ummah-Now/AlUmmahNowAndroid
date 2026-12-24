#!/usr/bin/env bash
# Run before the tests on a freshly started emulator: they begin only when its launcher answers.
# The emulator action presses a key as soon as Android has booted. When the launcher is still starting it cannot answer
# within five seconds, and Android puts "Pixel Launcher isn't responding" over every app until somebody closes it. Tests
# that look at the screen (WidgetHomeScreenTest) then fail. Restarting the launcher ends that report with its process.
# Error dialogs stay on, so one that a test or an app of ours causes is still seen.
set -euo pipefail

setting() { adb shell settings get "$1" "$2" | tr -d '\r'; }

# The app Android opens as home now. During the first start that is the setup app, which gives way to the launcher.
home_app() {
  adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME |
    tail -1 | tr -d '\r' | cut -d/ -f1
}

set_up() {
  [ "$(setting global device_provisioned)" = 1 ] && [ "$(setting secure user_setup_complete)" = 1 ] || return 1
  case "$1" in '' | *setup* | *provision* | android) return 1 ;; esac
}

not_responding() { adb shell dumpsys window windows | grep -oE "Application Not Responding: [A-Za-z0-9._]+" | sort -u; }

# Android's own limit for an app to answer a key.
answers() {
  local start=$SECONDS
  adb shell input keyevent KEYCODE_DPAD_DOWN
  [ $((SECONDS - start)) -lt 5 ]
}

in_front() { adb shell dumpsys window | grep "mCurrentFocus" | grep -q "$1/"; }

restarted=
deadline=$((SECONDS + 120))
while true; do
  launcher=$(home_app || true)
  if set_up "$launcher"; then
    if [ "$launcher" != "$restarted" ]; then
      echo "Launcher $launcher after ${SECONDS} s; before: $(not_responding || echo "no app is reported as not responding")"
      adb shell am force-stop "$launcher"
      adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null
      restarted=$launcher
    fi
    if in_front "$launcher" && answers && in_front "$launcher" && ! not_responding; then break; fi
  fi
  if [ "$SECONDS" -ge "$deadline" ]; then
    echo "::error::The emulator's launcher does not answer: home app '$launcher'," \
      "device_provisioned=$(setting global device_provisioned), user_setup_complete=$(setting secure user_setup_complete)," \
      "$(adb shell dumpsys window | grep mCurrentFocus)"
    exit 1
  fi
  sleep 2
done
echo "$launcher answers after ${SECONDS} s"
