#!/usr/bin/env bash
# Uploads one app to the Play internal track from the release job: bundle, then store listing, each in its own edit.
#
#   scripts/play-publish.sh <gradle-project> <variant>     e.g. scripts/play-publish.sh viewer-mobile ProdRelease
#   scripts/play-publish.sh --classify <bundle|listing> <gradle-log>   (what a failed step's log means; tested in CI)
#
# Three Gradle invocations, so three Play edits, each committed on its own:
#   1. publish<Variant>Bundle: the release is committed even if the listing fails afterwards.
#   2. publish<Variant>Listing with the graphics folders moved aside: texts only. listings.update (PUT) creates a
#      language the app does not have yet (for example ar on a new app).
#   3. publish<Variant>Listing with the graphics back: icon, feature graphic, screenshots.
# Step 2 exists because Gradle Play Publisher 4.x runs the text upload and every image upload of one listing task as
# parallel workers in the same edit. Each image worker first lists the language's images, and Play answers 404
# "Listing for language 'ar' not found." when that language's listing is not in the edit yet.
#
# Re-running the play job is safe: a bundle whose version code Play already has (the first run uploaded it) is
# logged and skipped, and the listing steps still run. A 403 names the Play Console permission the step needs.
#
# Needs ANDROID_PUBLISHER_CREDENTIALS (never printed), VERSION_CODE and VERSION_NAME in the environment.
set -euo pipefail

# Prints what a failed step's Gradle log means: version-used, permission or other.
classify() {
  local log="$2"
  # Checked first: Play reports a used version code as 403 "forbidden" too.
  if grep -qiE "version code is too low or has already been used|version code that has already been used|apkUpgradeVersionConflict|apkNotificationMessageKeyUpgradeVersionConflict" "$log"; then
    echo version-used
  elif grep -qE "403 Forbidden|PERMISSION_DENIED|The caller does not have permission" "$log"; then
    echo permission
  else
    echo other
  fi
}

# The Play Console permission (Users and permissions → the service account → app permissions) a step needs.
permission_for() {
  case "$1" in
    bundle) echo "Release to testing tracks" ;;
    listing) echo "Manage store presence" ;;
  esac
}

if [ "${1:-}" = "--classify" ]; then
  classify "$2" "$3"
  exit 0
fi

project="$1"
variant="$2"
root="$(cd "$(dirname "$0")/.." && pwd)"
listings="$root/$project/src/main/play/listings"
aside="$(mktemp -d)"
log="$(mktemp)"

gradle() { "$root/gradlew" -p "$root" -PversionCode="$VERSION_CODE" -PversionName="$VERSION_NAME" "$@"; }

# Runs one publish step (kind bundle or listing), keeping its output; explains a failure in one line.
step() {
  local kind="$1" task="$2" status=0
  gradle "$task" 2>&1 | tee "$log" || status=$?
  [ "$status" -eq 0 ] && return 0
  case "$(classify "$kind" "$log")" in
    version-used)
      if [ "$kind" = bundle ]; then
        echo "::notice title=$project bundle already on Play::Version code $VERSION_CODE is already uploaded (a re-run of this job); continuing with the store listing."
        return 0
      fi
      ;;
    permission)
      echo "::error title=$project Play permission missing::$task got 403 PERMISSION_DENIED. Play Console → Users and permissions → the service account → $project's app: grant \"$(permission_for "$kind")\", then re-run the play job."
      ;;
  esac
  return "$status"
}

restore() {
  for saved in "$aside"/*; do
    [ -d "$saved/graphics" ] || continue
    rm -rf "$listings/$(basename "$saved")/graphics"
    mv "$saved/graphics" "$listings/$(basename "$saved")/graphics"
  done
  rm -rf "$aside"
}
trap 'restore; rm -f "$log"' EXIT

echo "::group::$project: bundle"
step bundle ":$project:publish${variant}Bundle"
echo "::endgroup::"

echo "::group::$project: listing texts (creates missing languages)"
for dir in "$listings"/*/; do
  locale="$(basename "$dir")"
  if [ -d "$dir/graphics" ]; then mkdir -p "$aside/$locale" && mv "$dir/graphics" "$aside/$locale/graphics"; fi
done
step listing ":$project:publish${variant}Listing"
restore
echo "::endgroup::"

echo "::group::$project: listing graphics"
step listing ":$project:publish${variant}Listing"
echo "::endgroup::"
