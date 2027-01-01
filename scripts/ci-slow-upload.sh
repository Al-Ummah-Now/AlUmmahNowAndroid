#!/usr/bin/env bash
# Runs on the emulator, called by ci-emulator.sh: an upload through a slow line that breaks (AlUmmahNow's
# scripts/slow-line, SLOW_LINE is its path) to a stand-in server. The app is killed on the way and started again.
# Needs no account and no internet. The line is 20 times faster and its breaks 20 times closer than the real one.
set -euo pipefail
: "${SLOW_LINE:?path of slow-line.mjs}"
HERE=$(cd "$(dirname "$0")" && pwd)
PKG=net.alummahnow.studio.qa
CLS=net.alummahnow.studio.SlowUploadTest
RUNNER=$PKG.test/androidx.test.runner.AndroidJUnitRunner
OUT=slow-upload
LINE_PORT=9400
CONTROL=http://127.0.0.1:9401
SERVER_PORT=9402
mkdir -p "$OUT"
pids=()
stop_all() { for pid in ${pids[@]+"${pids[@]}"}; do kill "$pid" 2>/dev/null || true; done; pids=(); }
finish() { stop_all; adb shell settings delete global captive_portal_mode > /dev/null 2>&1 || true; }
trap finish EXIT

adb install -r studio-mobile/build/outputs/apk/qa/debug/studio-mobile-qa-debug.apk
adb install -r studio-mobile/build/outputs/apk/androidTest/qa/debug/studio-mobile-qa-debug-androidTest.apk
adb reverse "tcp:$LINE_PORT" "tcp:$LINE_PORT"

# The app uploads only on a network that Android calls validated, and Android decides that by reaching Google. Now and then
# an emulator starts without a working name server: then nothing is validated, and the app rightly waits for the internet
# for ever. The line here needs no internet, so Android is told not to ask Google. It reads that as a network comes up.
validated() {
  local all id
  all=$(adb shell dumpsys connectivity | tr -d '\r') || return 1
  id=$(sed -n 's/^Active default network: \([0-9][0-9]*\)$/\1/p' <<< "$all" | head -1)
  [ -n "$id" ] && grep -E "NetworkAgentInfo\{network\{$id\}.*&VALIDATED" <<< "$all" > /dev/null
}
network_without_google() {
  local deadline=$((SECONDS + 90))
  adb shell settings put global captive_portal_mode 0
  adb shell cmd connectivity airplane-mode enable
  sleep 3
  adb shell cmd connectivity airplane-mode disable
  until validated; do
    if [ "$SECONDS" -ge "$deadline" ]; then
      adb shell dumpsys connectivity | grep -E "Active default network|NetworkAgentInfo\{" || true
      echo "::error::the emulator has no network that Android calls validated, so the app would not upload"
      return 1
    fi
    sleep 1
  done
  echo "The emulator's network is up after $((SECONDS - deadline + 90)) s"
}
network_without_google

# Now and then the emulator's adb connection drops ("device offline"). That ends the running step without a result,
# and the connection comes back without the port mapping. Nothing the app does removes the mapping, so a missing one
# tells such a drop from a failure of the app.
connected() { adb reverse --list 2> /dev/null | grep -q "tcp:$LINE_PORT"; }
reconnect() {
  timeout 120 adb wait-for-device
  adb shell am force-stop "$PKG"
  adb shell pm clear "$PKG"
  adb reverse "tcp:$LINE_PORT" "tcp:$LINE_PORT"
}

step() { adb shell am instrument -w -r -e class "$CLS#$1" -e slowUpload true -e bytes "$2" "$RUNNER" > "$3" 2>&1 || echo "$1: adb ended with $?"; }

# name, bytes, the biggest piece, then the line's options.
# The line is 20 times faster, but the engine's own times are real: up to 10 s of sending in a piece, 45 s until a line
# that says nothing is dead. The server caps a piece at what 10 s of the real line are, and silent breaks come less often.
run_over() {
  local name=$1 bytes=$2 piece=$3 log state stats
  shift 3
  log="$OUT/$name"
  node "$HERE/slow-upload-server.mjs" "$SERVER_PORT" "$piece" > "$log-server.txt" 2>&1 &
  pids+=($!)
  node "$SLOW_LINE" "$@" --scale 20 --port "$LINE_PORT" --control 9401 --target "127.0.0.1:$SERVER_PORT" > "$log-line.txt" 2>&1 &
  pids+=($!)
  curl --retry 20 --retry-connrefused --retry-delay 1 -sf "$CONTROL/stats" > /dev/null || return 1
  curl --retry 20 --retry-connrefused --retry-delay 1 -sf "http://127.0.0.1:$SERVER_PORT/state" > /dev/null || return 1

  # This one kills its own app part way, so it never reports an end.
  step startThenDie "$bytes" "$log-1.txt"
  state=$(curl -sf "http://127.0.0.1:$SERVER_PORT/state")
  echo "$name, app killed: $state"
  jq -e '.stored > 0 and .stored < .size' <<< "$state" > /dev/null || {
    cat "$log-1.txt"
    if jq -e '.initiates == 0' <<< "$state" > /dev/null; then
      echo "::error::$name: the upload never started; the line: $(curl -sf "$CONTROL/stats")"
    else
      echo "::error::$name: the app was not killed part way"
    fi
    return 1
  }
  step goOn "$bytes" "$log-2.txt"
  state=$(curl -sf "http://127.0.0.1:$SERVER_PORT/state")
  stats=$(curl -sf "$CONTROL/stats")
  echo "$name, done: $state; line: $stats"
  grep -q "^OK (1 test)" "$log-2.txt" || { cat "$log-2.txt"; echo "::error::$name: the upload did not go on"; return 1; }
  # One video, every byte right, and at most 1.15 times the file sent
  jq -e --argjson n "$bytes" '.initiates == 1 and .creates == 1 and .wrong == 0 and .stored == $n' <<< "$state" > /dev/null ||
    { echo "::error::$name: the server has something else"; return 1; }
  jq -e --argjson n "$bytes" '.up <= $n * 1.15' <<< "$stats" > /dev/null ||
    { echo "::error::$name: too much was sent"; return 1; }
}

# A case whose adb connection dropped is run again from the start, at most twice. Any other failure is one.
upload_over() {
  local try
  for try in 1 2 3; do
    connected || reconnect
    if run_over "$@"; then
      stop_all
      sleep 1
      return 0
    fi
    stop_all
    if connected; then return 1; fi
    echo "::warning::$1: the emulator's adb connection dropped (try $try of 3), the case starts again"
    sleep 1
  done
  echo "::error::$1: the adb connection dropped three times"
  return 1
}

upload_over broken 6000000 160000 --line slow-broken
upload_over silent 6000000 160000 --line slow-broken --cut-mode silent --cut 80-140
upload_over comes-and-goes 20000000 1250000 --line comes-and-goes
