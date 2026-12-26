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

# Prints what a failed step's Gradle log means: draft-app, version-used, declaration, permission or other.
classify() {
  local log="$2"
  # Checked first: Play reports a used version code as 403 "forbidden" too.
  if grep -qiE "Only releases with status draft may be created on draft app" "$log"; then
    echo draft-app
  elif grep -qiE "version code is too low or has already been used|version code that has already been used|apkUpgradeVersionConflict|apkNotificationMessageKeyUpgradeVersionConflict" "$log"; then
    echo version-used
  elif grep -qiE "You must let us know whether your app uses any" "$log"; then
    # Also a 403: an App content declaration is missing, not a permission.
    echo declaration
  elif grep -qE "403 Forbidden|PERMISSION_DENIED|The caller does not have permission" "$log"; then
    echo permission
  else
    echo other
  fi
}

# What a 403 on a step means, in one line. Play accepts the staged calls and refuses the edit at validate/commit, so
# the 403 says only that this account may not make that kind of change on this app. The "Play diagnose" workflow
# (scripts/play-diagnose.py) shows which kinds of change Play refuses, without a release and without committing.
explain_403() {
  local kind="$1" account
  account="$(python3 -c 'import json, os; print(json.loads(os.environ["ANDROID_PUBLISHER_CREDENTIALS"])["client_email"].split("@")[0])' 2>/dev/null || echo "the service account")"
  case "$kind" in
    bundle) echo "Play refused the release (403 PERMISSION_DENIED) for service account $account@…: in Play Console → Users and permissions, that exact account needs \"Release apps to testing tracks\" on this app." ;;
    listing) echo "Play accepted the store-listing texts but refused to commit them (403 PERMISSION_DENIED) for service account $account@…; releases still go through. Play Console → Users and permissions: open that exact account (the one whose key is PLAY_SERVICE_ACCOUNT_JSON) and check \"Manage store presence\" is on for this app, then Apply. A change can take up to 24 hours to reach the API. Run Actions → Play diagnose to check without a release, then re-run the play job." ;;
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
# A draft app (created in Play Console, never sent for review) takes only draft releases: the bundle is then
# uploaded again as a draft release on the same track, which Play Console can roll out once the app is set up.
step() {
  local kind="$1" task="$2" status=0
  shift 2
  gradle "$task" "$@" 2>&1 | tee "$log" || status=$?
  [ "$status" -eq 0 ] && return 0
  case "$(classify "$kind" "$log")" in
    draft-app)
      if [ "$kind" = bundle ] && [ "$#" -eq 0 ]; then
        echo "::notice title=$project is a draft app::Play takes only draft releases until the app is set up in Play Console; uploading version $VERSION_CODE as a draft release."
        step bundle "$task" --release-status draft
        return $?
      fi
      ;;
    version-used)
      if [ "$kind" = bundle ]; then
        echo "::notice title=$project bundle already on Play::Version code $VERSION_CODE is already uploaded (a re-run of this job); continuing with the store listing."
        return 0
      fi
      ;;
    declaration)
      echo "::error title=$project needs a Play Console declaration::$task: Play refused version $VERSION_CODE until an App content declaration is filled in: $(grep -oiE "You must let us know whether your app uses any[^\"]*" "$log" | head -1) See docs/RELEASE.md, \"Foreground service permissions\", then release again with a new tag."
      ;;
    permission)
      echo "::error title=$project refused by Play (403)::$task: $(explain_403 "$kind")"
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
