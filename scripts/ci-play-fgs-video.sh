#!/usr/bin/env bash
# Runs inside android-emulator-runner for play-fgs-video.yml: records Studio (QA) uploading a video in the dataSync
# foreground service, for Google Play's FOREGROUND_SERVICE_DATA_SYNC declaration. Sign-in is not recorded; the network
# is throttled only for the recorded part so the progress notification has time to show; the clip is deleted afterwards.
set -euo pipefail
[ -n "${QA_SEED_PASSWORD:-}" ] || { echo "::error::QA_SEED_PASSWORD is not set"; exit 1; }
PKG=net.alummahnow.studio.qa
RUNNER=$PKG.test/androidx.test.runner.AndroidJUnitRunner
CLS=net.alummahnow.studio.PlayFgsDemoTest
OUT=play-fgs-video
mkdir -p "$OUT"

adb install -r studio-mobile/build/outputs/apk/qa/debug/studio-mobile-qa-debug.apk
adb install -r studio-mobile/build/outputs/apk/androidTest/qa/debug/studio-mobile-qa-debug-androidTest.apk
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS || true
adb shell settings put global window_animation_scale 1
adb shell settings put global transition_animation_scale 1

# A small, neutral sample clip: colour bars with a tone, 12 s, about 1.4 MB.
ffmpeg -loglevel error -y -f lavfi -i "smptehdbars=size=1280x720:rate=30" -f lavfi -i "sine=frequency=440:sample_rate=44100" \
  -t 12 -c:v libx264 -pix_fmt yuv420p -b:v 850k -c:a aac -b:a 64k "$OUT/qa-video-sample.mp4"
ls -l "$OUT/qa-video-sample.mp4"
adb push "$OUT/qa-video-sample.mp4" /sdcard/Movies/qa-video-sample.mp4
adb shell content call --uri content://media --method scan_volume --arg external_primary || true
adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Movies/qa-video-sample.mp4 || true

run() { # one test method; fails when it fails or errors
  local log="$OUT/$1.txt"
  adb shell am instrument -w -r -e class "$CLS#$1" -e playFgsDemo true "${@:2}" "$RUNNER" > "$log" 2>&1 || true
  grep -E "INSTRUMENTATION_STATUS: (test|stack)=|INSTRUMENTATION_CODE|OK \(|FAILURES" "$log" | grep -v qaPassword || true
  grep -q "^OK (1 test)" "$log"
}

rc=0
run signIn -e qaEmail qa-creator@delivered.resend.dev -e qaPassword "$QA_SEED_PASSWORD" || rc=1
if [ $rc -eq 0 ]; then
  adb emu network speed "${UPLOAD_KBPS:-400}:20000" || true
  adb emu network delay umts || true
  start=$(date +%s)
  run recordUpload || rc=1
  echo "recordUpload took $(( $(date +%s) - start )) s"
  adb emu network speed full || true
  adb emu network delay none || true
  adb pull /data/local/tmp/studio-upload-dataSync.mp4 "$OUT/studio-upload-dataSync.mp4" || rc=1
fi
run cleanUp || rc=1
adb logcat -d -s AUN/PlayFgsDemo:* > "$OUT/logcat.txt" || true
cat "$OUT/logcat.txt"
adb pull /sdcard/Download "$OUT/failures" >/dev/null 2>&1 || true
# Belt and braces: the password is never echoed, but no file leaves the runner with it.
find "$OUT" -name '*.txt' -exec perl -0pi -e 's/\Q$ENV{QA_SEED_PASSWORD}\E/***/g' {} +
exit $rc
