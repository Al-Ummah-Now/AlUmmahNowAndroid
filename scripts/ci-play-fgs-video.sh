#!/usr/bin/env bash
# Play FGS recordings on the QA emulator. Viewer needs only public playback. Studio uploads in the dataSync
# foreground service, for Google Play's FOREGROUND_SERVICE_DATA_SYNC declaration. Sign-in is not recorded; the network
# is throttled only for the recorded part so the progress notification has time to show; the clip is deleted afterwards.
set -euo pipefail
APP=${APP:-studio}
case "$APP" in
  viewer)
    PKG=net.alummahnow.app.qa
    CLS=net.alummahnow.viewer.ViewerFlowTest
    ;;
  studio|studio-live)
    [ -n "${QA_SEED_PASSWORD:-}" ] || { echo "::error::QA_SEED_PASSWORD is not set"; exit 1; }
    PKG=net.alummahnow.studio.qa
    CLS=net.alummahnow.studio.PlayFgsDemoTest
    ;;
  *) exit 2 ;;
esac
RUNNER=$PKG.test/androidx.test.runner.AndroidJUnitRunner
OUT=play-fgs-video
mkdir -p "$OUT"

adb install -r "${APP%-live}-mobile/build/outputs/apk/qa/debug/${APP%-live}-mobile-qa-debug.apk"
adb install -r "${APP%-live}-mobile/build/outputs/apk/androidTest/qa/debug/${APP%-live}-mobile-qa-debug-androidTest.apk"
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS || true
# A slow CI emulator's launcher raises "isn't responding" dialogs; none may cover the recording.
adb shell settings put global hide_error_dialogs 1 || true
adb shell settings put global anr_show_background 0 || true
adb shell settings put global window_animation_scale 1
adb shell settings put global transition_animation_scale 1

# The emulator's own system notifications (serial console, keyboard) would share the shade with the app.
quiet_system_notifications() { # best effort: never stops the script (set -e, pipefail)
  local keys
  keys=$(adb shell dumpsys notification --noredact 2>/dev/null | grep -oE "key=-?[0-9]+\|android\|[^ ,:]+" | sed 's/^key=//' | sort -u) || true
  echo "snoozing $(printf '%s' "$keys" | grep -c . || true) system notification(s)"
  for key in $keys; do adb shell cmd notification snooze --for 3600000 "'$key'" >/dev/null 2>&1 || true; done
}

run() { # one test method; fails when it fails or errors
  local log="$OUT/$1.txt"
  adb shell am instrument -w -r -e class "$CLS#$1" -e playFgsDemo true "${@:2}" "$RUNNER" > "$log" 2>&1 || true
  grep -E "INSTRUMENTATION_STATUS: (test|stack)=|INSTRUMENTATION_CODE|OK \(|FAILURES" "$log" | grep -v qaPassword || true
  grep -q "^OK (1 test)" "$log"
}

if [ "$APP" = viewer ]; then
  # Keep software rendering and encoding responsive on the CI emulator, at the same phone layout.
  adb shell wm size 720x1600
  adb shell wm density 280
  adb shell cmd locale set-app-locales "$PKG" --locales en
  quiet_system_notifications
  adb shell 'cat > /data/local/tmp/record-viewer.sh' <<'RECORD'
echo $$ > /data/local/tmp/viewer-recorder.pid
exec screenrecord --bit-rate 8000000 --time-limit 75 /data/local/tmp/viewer-mediaPlayback.mp4
RECORD
  adb shell 'cat > /data/local/tmp/stop-viewer.sh' <<'STOP'
kill -INT "$(cat /data/local/tmp/viewer-recorder.pid)"
STOP
  if ! run recordPlayback; then
    adb pull /sdcard/Download "$OUT/failures" || true
    echo "::error::Viewer playback recording failed"
    exit 1
  fi
  clip="$OUT/unchecked.mp4.tmp"
  adb pull /data/local/tmp/viewer-mediaPlayback.mp4 "$clip"
  duration=$(ffprobe -v error -show_entries format=duration -of csv=p=0 "$clip")
  echo "Recorded $duration seconds"
  awk -v d="$duration" 'BEGIN {exit !(d >= 30 && d <= 60)}' || { echo "::error::Unexpected recording length"; exit 1; }
  ffmpeg -hide_banner -i "$clip" -vf blackdetect=d=2 -an -f null - 2>"$OUT/frames.txt"
  if grep black_start "$OUT/frames.txt"; then
    echo "::error::Black frames in viewer recording"
    exit 1
  fi
  mv "$clip" "$OUT/viewer-mediaPlayback.mp4"
  exit 0
fi

# The Studio recordings have a dedicated process so only this take receives SIGINT.
adb shell 'cat > /data/local/tmp/record-studio.sh' <<'RECORD'
echo $$ > /data/local/tmp/studio-recorder.pid
exec screenrecord --bit-rate 8000000 --time-limit 180 "/data/local/tmp/$1.mp4"
RECORD
adb shell 'cat > /data/local/tmp/stop-studio.sh' <<'STOP'
kill -INT "$(cat /data/local/tmp/studio-recorder.pid)"
STOP

sign_in() {
  run signIn -e qaEmail qa-creator@delivered.resend.dev -e qaPassword "$QA_SEED_PASSWORD" "$@"
}

if [ "$APP" = studio-live ]; then
  adb shell wm size 540x1200
  adb shell wm density 210
  adb shell settings put secure show_ime_with_hard_keyboard 0
  adb shell settings put global animator_duration_scale 0
  adb shell settings put global window_animation_scale 0
  adb shell settings put global transition_animation_scale 0
  adb shell cmd locale set-app-locales "$PKG" --locales en
  # Compile ahead of time so JIT work does not compete with two video encoders and software rendering.
  adb shell cmd package compile -m speed -f "$PKG"
  adb shell cmd package compile -m speed -f "$PKG.test"
  # Keep sign-in UI, screenshots and instrumentation arguments out of the artifact.
  mkdir -p "$OUT/failures"
  if ! sign_in -e liveDemo true; then
    rm -f "$OUT/signIn.txt"
    exit 1
  fi
  rm -f "$OUT/signIn.txt"
  quiet_system_notifications
  adb logcat -c
  rc=0
  # Decode the private playback sample while the service is on air. Only media bytes
  # leave the app, never the signed playback URL. Keep the sample out of artifacts.
  (
    deadline=$((SECONDS + 180))
    until adb shell run-as "$PKG" ls cache/live-sample-1.mp4 >/dev/null 2>&1; do
      [ "$SECONDS" -lt "$deadline" ] || exit 1
      sleep 1
    done
    for index in 0 1; do
      sample="$RUNNER_TEMP/live-$index.mp4"
      adb exec-out run-as "$PKG" cat "cache/live-sample-$index.mp4" > "$sample"
      ffmpeg -nostdin -hide_banner -xerror -i "$sample" -map 0:v -map 0:a -f null - 2>>"$OUT/decode.txt"
      ffprobe -v error -count_frames -show_streams -of json "$sample" |
        jq -e '[.streams[] | select((.nb_read_frames | tonumber) > 1) | .codec_name] | sort == ["aac","h264"]'
      rm -f "$sample"
    done
    adb shell run-as "$PKG" touch cache/live-decoded
  ) &
  decoder=$!
  run recordLive || rc=1
  if [ "$rc" = 0 ]; then
    wait "$decoder" || rc=1
  else
    kill "$decoder" 2>/dev/null || true
  fi
  run cleanUp -e liveDemo true || rc=1
  adb logcat -d -s AUN/PlayFgsDemo:I AUN/studio.live:W > "$OUT/logcat.txt" || true
  cat "$OUT/logcat.txt"
  if [ "$rc" = 0 ]; then
    clip="$OUT/studio-go-live.mp4"
    raw="$RUNNER_TEMP/take.mp4"
    adb pull /data/local/tmp/studio-go-live.mp4 "$raw"
    # screenrecord stops emitting frames on a static screen. Preserve two seconds of the
    # final 2.5 s hold on Stream ended without cutting, re-encoding or retiming earlier frames.
    frames=$(ffprobe -v error -select_streams v:0 -show_entries stream=nb_frames -of csv=p=0 "$raw")
    ffmpeg -v error -i "$raw" -c:v copy -bsf:v "setts=duration='if(eq(N,$((frames - 1))),2/TB,DURATION)'" "$clip"
    duration=$(ffprobe -v error -show_entries format=duration -of csv=p=0 "$clip")
    echo "Recorded $duration seconds"
    awk -v d="$duration" 'BEGIN {exit !(d >= 30 && d <= 90)}' || { echo "::error::Unexpected recording length"; exit 1; }
  else
    adb pull /sdcard/Download/recordLive-failure.png "$OUT/failures/recordLive.png" || true
  fi
  exit "$rc"
fi

# A neutral sample clip: colour bars with a tone, 12 s, about ${CLIP_KB} kB. Uploads go in 5 MB chunks and progress moves
# per chunk, so ~16 MB shows several steps. Constant bitrate with light grain: plain bars compress to ~130 kB.
CLIP_KB=${CLIP_KB:-16000}
VKBPS=$(( CLIP_KB * 8 / 12 - 64 ))
ffmpeg -loglevel error -y -f lavfi -i "smptehdbars=size=1280x720:rate=30" -f lavfi -i "sine=frequency=440:sample_rate=44100" \
  -vf "noise=alls=12:allf=t" -t 12 -c:v libx264 -pix_fmt yuv420p -b:v "${VKBPS}k" -minrate "${VKBPS}k" -maxrate "${VKBPS}k" \
  -bufsize "${VKBPS}k" -x264-params nal-hrd=cbr -c:a aac -b:a 64k "$OUT/qa-video-sample.mp4"
ls -l "$OUT/qa-video-sample.mp4"
adb push "$OUT/qa-video-sample.mp4" /sdcard/Movies/qa-video-sample.mp4
adb shell content call --uri content://media --method scan_volume --arg external_primary || true
adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Movies/qa-video-sample.mp4 || true

rc=0
sign_in || rc=1
if [ $rc -eq 0 ]; then
  quiet_system_notifications || true
  # Slow the upload only once the test is about to tap Upload: loading the app at that speed timed out.
  adb logcat -c || true
  ( timeout 180 adb logcat -s AUN/PlayFgsDemo:I | grep -m1 -q "throttle now" &&
      adb emu network speed "${UPLOAD_KBPS:-6000}:20000" && echo "upload throttled to ${UPLOAD_KBPS:-6000} kbit/s" ) &
  watcher=$!
  start=$(date +%s)
  run recordUpload || rc=1
  echo "recordUpload took $(( $(date +%s) - start )) s"
  kill "$watcher" 2>/dev/null || true
  adb emu network speed full || true
  adb pull /data/local/tmp/studio-upload-dataSync.mp4 "$OUT/studio-upload-dataSync.mp4" || rc=1
fi
run cleanUp || rc=1
adb logcat -d -s AUN/PlayFgsDemo:* > "$OUT/logcat.txt" || true
cat "$OUT/logcat.txt"
adb pull /sdcard/Download "$OUT/failures" >/dev/null 2>&1 || true
# Belt and braces: the password is never echoed, but no file leaves the runner with it.
find "$OUT" -name '*.txt' -exec perl -0pi -e 's/\Q$ENV{QA_SEED_PASSWORD}\E/***/g' {} +
exit $rc
