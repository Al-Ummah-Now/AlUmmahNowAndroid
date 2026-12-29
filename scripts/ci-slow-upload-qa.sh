#!/usr/bin/env bash
# Runs on the emulator, called by slow-upload.yml (by hand): a real file to QA over a slow line that breaks, in real time.
# The emulator's connections all go through slow-line.mjs. While the file uploads the screen is off, the app is killed as
# the system would, and there is no internet at all for two minutes. The clip is deleted afterwards.
set -euo pipefail
: "${SLOW_LINE:?}" "${QA_SEED_PASSWORD:?}"
FILE_MB=${FILE_MB:-30}
LINE=${LINE:-slow-broken}
CUT_MODE=${CUT_MODE:-reset}
LIMIT_MIN=${LIMIT_MIN:-75}
PKG=net.alummahnow.studio.qa
RUNNER=$PKG.test/androidx.test.runner.AndroidJUnitRunner
CONTROL=http://127.0.0.1:9401
OUT=slow-upload
mkdir -p "$OUT"

say() { echo "$(date -u +%H:%M:%S) $*" | tee -a "$OUT/story.txt"; }

line() { # the emulator keeps its proxy address, so another line takes the same port
  curl -s -X POST "$CONTROL/quit" > /dev/null || true
  sleep 2
  nohup node "$SLOW_LINE" --port 9400 --control 9401 "$@" >> "$OUT/line.txt" 2>&1 &
  curl --retry 20 --retry-connrefused --retry-delay 1 -sf "$CONTROL/stats" > /dev/null
  say "line: $*"
}

run() { # class#method, then arguments
  local log="$OUT/${1#*#}.txt"
  adb shell am instrument -w -r -e class "net.alummahnow.studio.$1" "${@:2}" "$RUNNER" > "$log" 2>&1 || true
  grep -E "INSTRUMENTATION_STATUS: stack=|INSTRUMENTATION_CODE|OK \(|FAILURES" "$log" | grep -v qaPassword || true
  if grep -q "^OK (1 test)" "$log"; then say "$1 ok"; else say "$1 FAILED"; return 1; fi
}

# What the person sees while the app is closed; nothing when adb does not answer for a moment, which must not end the run
told() {
  adb shell dumpsys notification --noredact 2>/dev/null | tr -d '\r' |
    awk -v p="$PKG" '/NotificationRecord\(/ {ours = index($0, "pkg=" p " ") > 0} ours && /android\.(title|text)=/ {sub(/^ +/, ""); print}' |
    sort -u | paste -sd' ' - || true
}
picture() {
  adb shell cmd statusbar expand-notifications || true
  sleep 3
  adb exec-out screencap -p > "$OUT/$1.png" || true
  adb shell cmd statusbar collapse || true
}

seconds=12
kbps=$((FILE_MB * 8000 / seconds - 64))
ffmpeg -loglevel error -y -f lavfi -i "smptehdbars=size=1280x720:rate=30" -f lavfi -i "sine=frequency=440:sample_rate=44100" \
  -vf "noise=alls=12:allf=t" -t $seconds -c:v libx264 -pix_fmt yuv420p -b:v "${kbps}k" -minrate "${kbps}k" -maxrate "${kbps}k" \
  -bufsize "${kbps}k" -x264-params nal-hrd=cbr -c:a aac -b:a 64k "$RUNNER_TEMP/clip.mp4"
bytes=$(stat -c %s "$RUNNER_TEMP/clip.mp4")
say "file: $bytes bytes"

adb install -r studio-mobile/build/outputs/apk/qa/debug/studio-mobile-qa-debug.apk
adb install -r studio-mobile/build/outputs/apk/androidTest/qa/debug/studio-mobile-qa-debug-androidTest.apk
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
adb shell settings put global hide_error_dialogs 1
adb push "$RUNNER_TEMP/clip.mp4" /data/local/tmp/slow-upload.mp4
adb shell chmod 644 /data/local/tmp/slow-upload.mp4
adb shell run-as "$PKG" mkdir -p files
adb shell run-as "$PKG" cp /data/local/tmp/slow-upload.mp4 files/slow-upload.mp4

# Signing in is not what is tested: it has a good line.
if ! run PlayFgsDemoTest#signIn -e playFgsDemo true -e qaEmail qa-creator@delivered.resend.dev -e qaPassword "$QA_SEED_PASSWORD"; then
  adb exec-out screencap -p > "$RUNNER_TEMP/sign-in.png" || true
  exit 1
fi
rm -f "$OUT/signIn.txt"

adb logcat -c
line --line "$LINE" --cut-mode "$CUT_MODE"
began=$SECONDS
rc=0
run SlowUploadQaTest#start -e slowUpload true || rc=1

if [ $rc = 0 ]; then
  # The end of a test run closes the app. The person opens it once more and puts the phone away.
  adb shell am start -W -n "$PKG/net.alummahnow.studio.MainActivity" > /dev/null
  sleep 15
  adb shell input keyevent KEYCODE_HOME || true
  picture going
  adb shell input keyevent KEYCODE_SLEEP || true
  say "screen off; $(told)"
  sleep 120

  adb root > /dev/null && adb wait-for-device
  pid=$(adb shell pidof "$PKG" | tr -d '\r' || true)
  [ -n "$pid" ] || { say "FAILED: the app did not run with the screen off"; rc=1; }
  if [ -n "$pid" ]; then
    adb shell kill -9 "$pid"
    say "app killed"
    back=
    for _ in $(seq 60); do
      sleep 5
      back=$(adb shell pidof "$PKG" | tr -d '\r' || true)
      [ -n "$back" ] && [ "$back" != "$pid" ] && break
      back=
    done
    if [ -n "$back" ]; then say "the system started it again; $(told)"; else say "FAILED: not started again within 5 minutes"; rc=1; fi
  fi

  sleep 60
  curl -s -X POST "$CONTROL/cut" > /dev/null
  adb shell cmd connectivity airplane-mode enable
  say "no internet"
  sleep 20
  adb shell input keyevent KEYCODE_WAKEUP || true
  adb shell wm dismiss-keyguard || true
  picture offline
  say "$(told)"
  adb shell input keyevent KEYCODE_SLEEP || true
  sleep 100
  adb shell cmd connectivity airplane-mode disable
  say "internet is back"

  ended=
  while [ $((SECONDS - began)) -lt $((LIMIT_MIN * 60)) ]; do
    sleep 60
    now=$(told)
    say "$(curl -s "$CONTROL/stats"); ${now:-adb did not answer}"
    case "$now" in *"is uploaded"*) ended=1; break ;; *"An upload stopped"*) break ;; esac
  done
  took=$((SECONDS - began))
  stats=$(curl -s "$CONTROL/stats")
  say "after $took s: $stats"
  adb shell input keyevent KEYCODE_WAKEUP || true
  adb shell wm dismiss-keyguard || true
  picture uploaded
  [ -n "$ended" ] || { say "FAILED: not uploaded in time"; rc=1; }
  jq -e --argjson n "$bytes" '.up >= $n and .up <= $n * 1.15' <<< "$stats" > /dev/null ||
    { say "FAILED: $(jq .up <<< "$stats") bytes sent for $bytes"; rc=1; }
fi

line --line good
run SlowUploadQaTest#done -e slowUpload true || rc=1
run PlayFgsDemoTest#cleanUp -e playFgsDemo true || rc=1
adb logcat -d -s AUN/upload:* > "$OUT/logcat.txt" || true
adb pull /sdcard/Download "$OUT/screens" > /dev/null 2>&1 || true
curl -s -X POST "$CONTROL/quit" > /dev/null || true
exit $rc
