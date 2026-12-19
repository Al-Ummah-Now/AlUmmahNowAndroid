#!/usr/bin/env python3
"""Prints the SHA-256 of the certificate Google Play signs installs with (Play App Signing), per package.

Read only: opens an edit to read the internal track, deletes it without committing, then downloads the universal APK
Play generated for that version code and leaves the certificate check to apksigner (the workflow). Passkeys and App
Links need this hash in assetlinks.json and in Auth's ANDROID_APP_CERTS, and Play Console no longer shows it in one
obvious place. Hashes are public; the credentials are never printed.

    python3 scripts/play-signing-certs.py OUT_DIR net.alummahnow.studio net.alummahnow.app ...

Needs ANDROID_PUBLISHER_CREDENTIALS.
"""
import json
import os
import pathlib
import sys

from google.auth.transport.requests import AuthorizedSession
from google.oauth2 import service_account

API = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications"
SCOPE = "https://www.googleapis.com/auth/androidpublisher"


def main() -> int:
    out, *packages = sys.argv[1:]
    creds = service_account.Credentials.from_service_account_info(
        json.loads(os.environ["ANDROID_PUBLISHER_CREDENTIALS"]), scopes=[SCOPE])
    http = AuthorizedSession(creds)
    failed = 0
    for pkg in packages:
        try:
            edit = http.post(f"{API}/{pkg}/edits", json={}, timeout=60)
            edit.raise_for_status()
            edit_id = edit.json()["id"]
            try:
                track = http.get(f"{API}/{pkg}/edits/{edit_id}/tracks/internal", timeout=60)
                track.raise_for_status()
                codes = [int(c) for r in track.json().get("releases", []) for c in r.get("versionCodes", [])]
            finally:
                http.delete(f"{API}/{pkg}/edits/{edit_id}", timeout=60)
            if not codes:
                print(f"::warning::{pkg}: no build on the internal track")
                failed += 1
                continue
            code = max(codes)
            apks = http.get(f"{API}/{pkg}/generatedApks/{code}", timeout=60)
            apks.raise_for_status()
            download_id = None
            for group in apks.json().get("generatedApks", []):
                universal = group.get("generatedUniversalApk")
                if universal:
                    download_id = universal["downloadId"]
                    break
            if not download_id:
                print(f"::warning::{pkg}: Play generated no universal APK for {code}")
                failed += 1
                continue
            apk = http.get(f"{API}/{pkg}/generatedApks/{code}/downloads/{download_id}:download",
                           params={"alt": "media"}, timeout=300)
            apk.raise_for_status()
            path = pathlib.Path(out) / f"{pkg}.apk"
            path.write_bytes(apk.content)
            print(f"{pkg}: version {code} -> {path}")
        except Exception as e:  # report and go on with the other packages
            status = getattr(getattr(e, "response", None), "status_code", "")
            print(f"::error::{pkg}: {type(e).__name__} {status}")
            failed += 1
    return 1 if failed == len(packages) else 0


if __name__ == "__main__":
    sys.exit(main())
