#!/usr/bin/env bash
# Puts test results in a folder of their own, cleaned (scan-artifacts-for-secrets.py): workflows upload only that folder.
# When a check fails the folder is gone and the step fails, so nothing is uploaded.
#   stage-results.sh FOLDER [--env NAME | --env-if-set NAME]... -- 'glob' ...
# `stage-results.sh --self-test` tries it with a made-up value.
set -euo pipefail
shopt -s globstar nullglob

stage() {
  local here folder args=() glob found
  here=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
  folder=$1
  shift
  while [ "$1" != -- ]; do args+=("$1"); shift; done
  shift
  rm -rf "$folder"
  mkdir -p "$folder"
  for glob in "$@"; do
    for found in $glob; do
      [ -e "$found" ] || continue # a plain path stays as it is when there is nothing there
      mkdir -p "$folder/$(dirname "$found")"
      cp -RP "${found%/}" "$folder/$(dirname "$found")/" || { rm -rf "$folder"; return 1; }
    done
  done
  if ! python3 "$here/scan-artifacts-for-secrets.py" --clean --tokens ${args[@]+"${args[@]}"} "$folder"; then
    rm -rf "$folder"
    echo "::error::The results are not uploaded"
    return 1
  fi
}

self_test() {
  local dir script
  script=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/$(basename "${BASH_SOURCE[0]}")
  dir=$(mktemp -d)
  # shellcheck disable=SC2064
  trap "rm -rf '$dir'" EXIT
  cd "$dir"
  mkdir -p app/build/reports/androidTests other
  printf 'typed Made-up-value-12345 here\n' > app/build/reports/androidTests/log.txt
  printf '\211PNG\0Made-up-value-12345' > app/build/reports/androidTests/frame.png
  printf 'not listed' > other/note.txt
  MADE_UP=Made-up-value-12345 "$script" out --env MADE_UP -- '**/build/reports/androidTests/' 'missing/*.txt' 'missing/' > said.txt
  grep -q 'typed \[removed\] here' out/app/build/reports/androidTests/log.txt
  [ ! -e out/app/build/reports/androidTests/frame.png ]
  [ ! -e out/other ]
  if grep -rq Made-up-value out said.txt; then echo "the value is still there"; exit 1; fi
  grep -q Made-up-value app/build/reports/androidTests/log.txt
  # Without the value there is nothing to look for: it fails, and no folder is left to upload
  if MADE_UP='' "$script" out --env MADE_UP -- '**/build/reports/androidTests/' > said.txt; then echo "passed without a value"; exit 1; fi
  [ ! -e out ]
  echo "self-test passed"
}

if [ "${1:-}" = --self-test ]; then self_test; else stage "$@"; fi
