#!/usr/bin/env bash
# Runs beside the emulator's tests, after emulator-ready.sh. On a busy emulator the launcher can also stop answering later,
# and "Pixel Launcher isn't responding" then lies over every app until somebody closes it. Restarting the launcher ends
# that report. Only the launcher's: a report about a test or an app of ours stays on the screen, and its test fails.
set -uo pipefail
# One loop on the emulator itself, so that no adb is started each second.
exec adb shell '
home=$(cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tail -1 | cut -d/ -f1)
echo "Watching the launcher $home"
while sleep 1; do
  if dumpsys window windows | grep -qF "Application Not Responding: $home"; then
    am force-stop "$home"
    echo "$(date +%T) the launcher $home did not answer: restarted"
  fi
done'
