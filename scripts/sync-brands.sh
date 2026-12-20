#!/usr/bin/env bash
# Copies the brand file from the monorepo (packages/tenancy/brands.json) at the commit pinned in brands.lock.
#   scripts/sync-brands.sh                 write brands/brands.json
#   scripts/sync-brands.sh --pin <commit>  pin another commit first
#   scripts/sync-brands.sh --check         fail if the copy differs from the pinned commit (CI)
# The file is generated there from the tenant registry; never edit it here. What only Android needs is in
# brands/<id>/android.json (docs/BRANDS.md).
set -euo pipefail
cd "$(dirname "$0")/.."
read -r REPO SHA < brands.lock
if [[ "${1:-}" == "--pin" ]]; then
  SHA="${2:?--pin needs a full commit SHA}"
  [[ "$SHA" =~ ^[0-9a-f]{40}$ ]] || { echo "--pin needs a full commit SHA" >&2; exit 1; }
fi
WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT
# No automatic gc in this throwaway clone (see sync-fanous.sh).
export GIT_CONFIG_COUNT=2 GIT_CONFIG_KEY_0=gc.auto GIT_CONFIG_VALUE_0=0 GIT_CONFIG_KEY_1=maintenance.auto GIT_CONFIG_VALUE_1=false
git init -q "$WORK/src"
git -C "$WORK/src" remote add origin "https://github.com/$REPO.git"
git -C "$WORK/src" config remote.origin.promisor true
git -C "$WORK/src" config remote.origin.partialclonefilter blob:none
# By commit, not by branch: the commit may no longer be on one after a rebase merge.
git -C "$WORK/src" fetch -q --depth 1 --filter=blob:none origin "$SHA"
git -C "$WORK/src" show "$SHA:packages/tenancy/brands.json" > "$WORK/brands.json"
TARGET=brands/brands.json
if [[ "${1:-}" == "--check" ]]; then
  diff -q "$WORK/brands.json" "$TARGET" >/dev/null || { echo "$TARGET differs from $REPO@$SHA. Run scripts/sync-brands.sh." >&2; exit 1; }
  echo "Brand file matches $REPO@$SHA."
  exit 0
fi
cp "$WORK/brands.json" "$TARGET"
echo "$REPO $SHA" > brands.lock
echo "Copied the brand file from $REPO@$SHA."
