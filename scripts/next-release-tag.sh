#!/usr/bin/env bash
# Prints the next release tag for the commit HEAD_SHA (default: origin/main), or nothing when that commit has
# nothing new since the last release tag. Used by .github/workflows/daily-release.yml; run it locally to see what the
# next tag would be. Tags are vYYYY.MM.DD (US Eastern date); the second release of a day is .2, the third .3.
set -euo pipefail

head="${1:-$(git rev-parse origin/main)}"
today="${TODAY:-$(TZ=America/New_York date +%Y.%m.%d)}"
tags=$(git tag -l 'v*' | grep -E '^v[0-9]{4}\.[0-9]{2}\.[0-9]{2}(\.[0-9]{1,2})?$' || true)
last=$(echo "$tags" | sed '/^$/d' | sort -t. -k1,1 -k2,2n -k3,3n -k4,4n | tail -n 1)

if [ -n "$last" ] && [ "$(git rev-list --count "$last..$head")" -eq 0 ]; then
  echo "nothing new on $head since $last" >&2
  exit 0
fi

if ! echo "$tags" | grep -qx "v$today"; then
  echo "v$today"
  exit 0
fi
n=$(echo "$tags" | sed -n "s/^v${today//./\\.}\.\([0-9]*\)$/\1/p" | sort -n | tail -n 1)
n=${n:-1}
if [ "$n" -ge 99 ]; then echo "already 99 releases on $today" >&2; exit 1; fi
echo "v$today.$(( n + 1 ))"
