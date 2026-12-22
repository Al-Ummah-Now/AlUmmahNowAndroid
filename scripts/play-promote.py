#!/usr/bin/env python3
"""Moves an app's newest internal-testing release to its closed test on Google Play, with its release notes.

    play-promote.py viewer            validates the change with Play and commits it
    play-promote.py viewer --dry-run  the same, then deletes the edit: nothing changes on Play

The closed track of each app is in store/play/closed-tracks.json; no other track can be written. Nothing happens when
the closed track already has that version or a newer one. The notes cover every pull request since the version the
testers have now (scripts/release-notes.py). A draft release someone started on the closed track is replaced.

Needs ANDROID_PUBLISHER_CREDENTIALS (never printed), and GH_TOKEN and full git history for the notes.
"""
import argparse
import importlib.util
import json
import os
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
API = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications"
SCOPE = "https://www.googleapis.com/auth/androidpublisher"

spec = importlib.util.spec_from_file_location("release_notes", ROOT / "scripts/release-notes.py")
release_notes = importlib.util.module_from_spec(spec)
spec.loader.exec_module(release_notes)


def newest(releases: list[dict]) -> dict | None:
    """The newest release people can install: drafts and halted releases do not count."""
    live = [r for r in releases if r.get("status") in ("completed", "inProgress") and r.get("versionCodes")]
    return max(live, key=code, default=None)


def code(release: dict | None) -> int:
    return max((int(c) for c in release["versionCodes"]), default=0) if release else 0


def promote(app: str, package: str, track: str, call, write_notes, dry_run: bool) -> bool:
    """True when the closed track was (or, in a dry run, would be) changed."""
    if track in ("production", "beta", "internal"):
        raise RuntimeError(f"{track} is not a closed track")
    edit = f"{package}/edits/{call('POST', f'{package}/edits', {})['id']}"
    committed = False
    try:
        source = newest(call("GET", f"{edit}/tracks/internal").get("releases", []))
        target = call("GET", f"{edit}/tracks/{track}").get("releases", [])
        current = newest(target)
        if source is None:
            print(f"::notice title={app} not promoted::Internal testing has no finished release.")
            return False
        if code(source) <= code(current):
            print(f"::notice title={app} already promoted::The closed test has {current['name']}.")
            return False
        for draft in (r for r in target if r.get("status") == "draft"):
            print(f"Replaces the draft {draft.get('name')} {draft.get('versionCodes')}: "
                  f"{json.dumps(draft.get('releaseNotes', []), ensure_ascii=False)}")
        text = write_notes(app, current["name"] if current else None, source["name"])
        release = {
            "name": source["name"], "versionCodes": source["versionCodes"], "status": "completed",
            "releaseNotes": [{"language": "en-US", "text": text["en"]}, {"language": "ar", "text": text["ar"]}],
        }
        call("PUT", f"{edit}/tracks/{track}", {"track": track, "releases": [release]})
        call("POST", f"{edit}:validate")
        was = current["name"] if current else "nothing"
        print(f"{app}: closed test ({track}) {was} -> {source['name']}\n{text['en']}\n{text['ar']}")
        if not dry_run:
            call("POST", f"{edit}:commit")
            committed = True
            print(f"::notice title={app} promoted::The closed test gets {source['name']} once Google has reviewed it.")
        return True
    finally:
        if not committed:
            call("DELETE", edit)


def notes_between(app: str, since: str | None, until: str) -> dict[str, str]:
    until = f"v{until}"
    return release_notes.notes(app, f"v{since}" if since else release_notes.previous(until), until)


def play_call(credentials: dict):
    from google.auth.transport.requests import AuthorizedSession
    from google.oauth2 import service_account

    http = AuthorizedSession(service_account.Credentials.from_service_account_info(credentials, scopes=[SCOPE]))

    def call(method: str, path: str, body=None) -> dict:
        r = http.request(method, f"{API}/{path}", json=body, timeout=60)
        if r.status_code >= 300:
            raise RuntimeError(f"{method} {path.split('/')[-1]} -> {r.status_code} {r.text[:600]}")
        return r.json() if r.content else {}

    return call


def main() -> int:
    tracks = json.loads((ROOT / "store/play/closed-tracks.json").read_text(encoding="utf-8"))
    parser = argparse.ArgumentParser()
    parser.add_argument("app", choices=tracks)
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()
    call = play_call(json.loads(os.environ["ANDROID_PUBLISHER_CREDENTIALS"]))
    try:
        promote(args.app, tracks[args.app]["package"], tracks[args.app]["track"], call, notes_between, args.dry_run)
    except RuntimeError as error:
        print(f"::error title={args.app} not promoted::{' '.join(str(error).split())}")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
