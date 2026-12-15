#!/usr/bin/env bash
# Uploads one app to the Play internal track from the release job: bundle, then store listing, each in its own edit.
#
#   scripts/play-publish.sh <gradle-project> <variant>     e.g. scripts/play-publish.sh viewer-mobile ProdRelease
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
# Needs ANDROID_PUBLISHER_CREDENTIALS (never printed), VERSION_CODE and VERSION_NAME in the environment.
set -euo pipefail

project="$1"
variant="$2"
root="$(cd "$(dirname "$0")/.." && pwd)"
listings="$root/$project/src/main/play/listings"
aside="$(mktemp -d)"

gradle() { "$root/gradlew" -p "$root" -PversionCode="$VERSION_CODE" -PversionName="$VERSION_NAME" "$@"; }

restore() {
  for saved in "$aside"/*; do
    [ -d "$saved/graphics" ] || continue
    rm -rf "$listings/$(basename "$saved")/graphics"
    mv "$saved/graphics" "$listings/$(basename "$saved")/graphics"
  done
  rm -rf "$aside"
}
trap restore EXIT

echo "::group::$project: bundle"
gradle ":$project:publish${variant}Bundle"
echo "::endgroup::"

echo "::group::$project: listing texts (creates missing languages)"
for dir in "$listings"/*/; do
  locale="$(basename "$dir")"
  if [ -d "$dir/graphics" ]; then mkdir -p "$aside/$locale" && mv "$dir/graphics" "$aside/$locale/graphics"; fi
done
gradle ":$project:publish${variant}Listing"
restore
trap - EXIT
echo "::endgroup::"

echo "::group::$project: listing graphics"
gradle ":$project:publish${variant}Listing"
echo "::endgroup::"
