#!/usr/bin/env bash
# Tests scripts/play-publish.sh: how a failed step's Gradle log is classified, and what the step does about it.
# No Play access: gradlew is replaced by a stub that prints a recorded log and fails. Run by CI (static checks).
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
failures=0

# Gradle output recorded from release run 49672559697 (commit of the listing edit without the permission).
cat > "$tmp/permission.log" <<'LOG'
> Task :commitEditForNetDotAlummahnowDotApp FAILED
* What went wrong:
> A failure occurred while executing com.github.triplet.gradle.play.tasks.CommitEdit$Committer
   > 403 Forbidden
       "message": "The caller does not have permission",
       "reason": "forbidden"
       "status": "PERMISSION_DENIED"
LOG
# A re-run: Play rejects the bundle's version code with 403 "forbidden"; GPP 4.1.1 wraps it in its own message.
cat > "$tmp/version-used.log" <<'LOG'
> Task :viewer-mobile:publishProdReleaseBundle FAILED
* What went wrong:
> A failure occurred while executing com.github.triplet.gradle.play.tasks.PublishBundle$BundleUploader
   > Version code is too low or has already been used for app net.alummahnow.app.
      > 403 Forbidden
          "message": "APK specifies a version code that has already been used.",
          "reason": "forbidden"
LOG
# Release run 49653262559: the 404 for a language with no listing yet.
cat > "$tmp/other.log" <<'LOG'
> Task :viewer-mobile:publishProdReleaseListing FAILED
   > 404 Not Found
     "message": "Listing for language 'ar' not found.",
LOG
# Release run 51799396857: the bundle uses a foreground service type that is not declared yet.
cat > "$tmp/declaration.log" <<'LOG'
> Task :studio-mobile:publishProdReleaseBundle FAILED
    > 403 Forbidden
        "message": "You must let us know whether your app uses any Foreground Service permissions.",
        "status": "PERMISSION_DENIED"
LOG
# A new app created in Play Console and never sent for review (Studio and TV, 2026-12-16).
cat > "$tmp/draft-app.log" <<'LOG'
> Task :studio-mobile:publishProdReleaseBundle FAILED
   > 400 Bad Request
     "message": "Only releases with status draft may be created on draft app.",
LOG

expect() { # name, expected, actual
  if [ "$2" = "$3" ]; then echo "ok   $1"; else echo "FAIL $1: expected [$2], got [$3]"; failures=$((failures + 1)); fi
}

for kind in draft-app declaration permission version-used other; do
  expect "classify $kind" "$kind" "$("$here/play-publish.sh" --classify bundle "$tmp/$kind.log")"
done

# A fake checkout: the script, a listing with graphics, and a gradlew that fails one task with a recorded log.
fake() { # task-to-fail, log
  local root="$tmp/repo-$RANDOM"
  mkdir -p "$root/scripts" "$root/app/src/main/play/listings/ar/graphics/icon"
  cp "$here/play-publish.sh" "$root/scripts/"
  touch "$root/app/src/main/play/listings/ar/graphics/icon/icon.png"
  cat > "$root/gradlew" <<STUB
#!/usr/bin/env bash
task="\$(printf '%s\\n' "\$@" | grep '^:' | tail -1)"
draft=""
case " \$* " in *" --release-status draft "*) draft=" (draft)";; esac
echo "ran \$task\$draft"
[ -n "\$draft" ] && exit 0
if [ "\$task" = "$1" ]; then cat "$2"; exit 1; fi
STUB
  chmod +x "$root/gradlew"
  echo "$root"
}
run() { # root -> output, then exit code on the last line
  local out status=0
  out="$(ANDROID_PUBLISHER_CREDENTIALS='{"client_email": "ci-release@example.iam.gserviceaccount.com"}' VERSION_CODE=34806 VERSION_NAME=2026.12.15.8 "$1/scripts/play-publish.sh" app ProdRelease 2>&1)" || status=$?
  printf '%s\nexit=%s\n' "$out" "$status"
}

out="$(run "$(fake :app:publishProdReleaseBundle "$tmp/version-used.log")")"
expect "re-run: bundle already on Play is a notice" 1 "$(grep -c '::notice title=app bundle already on Play::' <<<"$out")"
expect "re-run: both listing steps still run" 2 "$(grep -c '^ran :app:publishProdReleaseListing' <<<"$out")"
expect "re-run: succeeds" "exit=0" "$(tail -1 <<<"$out")"

out="$(run "$(fake :app:publishProdReleaseBundle "$tmp/permission.log")")"
expect "bundle 403 names the account and Release apps to testing tracks" 1 "$(grep -c '::error title=app refused by Play (403)::.*ci-release@….*"Release apps to testing tracks"' <<<"$out")"
expect "bundle 403 stops before the listing" 0 "$(grep -c '^ran :app:publishProdReleaseListing' <<<"$out")"
expect "bundle 403 fails" "exit=1" "$(tail -1 <<<"$out")"

root="$(fake :app:publishProdReleaseListing "$tmp/permission.log")"
out="$(run "$root")"
expect "listing 403 names the account, store presence and Play diagnose" 1 "$(grep -c '::error title=app refused by Play (403)::.*ci-release@….*"Manage store presence".*Play diagnose' <<<"$out")"
expect "the key itself is never printed" 0 "$(grep -c 'example.iam.gserviceaccount.com' <<<"$out")"
expect "listing 403 fails" "exit=1" "$(tail -1 <<<"$out")"
expect "listing failure puts the graphics back" yes "$([ -f "$root/app/src/main/play/listings/ar/graphics/icon/icon.png" ] && echo yes || echo no)"

out="$(run "$(fake :app:publishProdReleaseListing "$tmp/other.log")")"
expect "other failures get no permission line" 0 "$(grep -c '::error' <<<"$out")"
expect "other failures fail" "exit=1" "$(tail -1 <<<"$out")"

out="$(run "$(fake :app:publishProdReleaseBundle "$tmp/declaration.log")")"
expect "missing declaration: named as a declaration" 1 "$(grep -c '::error title=app needs a Play Console declaration::.*Foreground Service permissions' <<<"$out")"
expect "missing declaration: not called a permission" 0 "$(grep -c 'refused by Play (403)' <<<"$out" || true)"
expect "missing declaration: fails" "exit=1" "$(tail -1 <<<"$out")"
out="$(run "$(fake :app:publishProdReleaseBundle "$tmp/draft-app.log")")"
expect "draft app: a notice, then the bundle again as a draft release" 1 "$(grep -c '::notice title=app is a draft app::' <<<"$out")"
expect "draft app: the draft upload runs once" 1 "$(grep -c '^ran :app:publishProdReleaseBundle (draft)' <<<"$out")"
expect "draft app: both listing steps still run" 2 "$(grep -c '^ran :app:publishProdReleaseListing' <<<"$out")"
expect "draft app: succeeds" "exit=0" "$(tail -1 <<<"$out")"

[ "$failures" -eq 0 ] || { echo "$failures failed"; exit 1; }
echo "all passed"
