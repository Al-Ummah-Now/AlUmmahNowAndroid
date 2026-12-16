#!/usr/bin/env python3
"""Copies the viewer app's Play contact details (email, website) to apps that have none yet.

Play refuses to commit any edit of an app with no contact email ("This app does not have a contact email address
set."). Studio and TV were created in Play Console without one; the viewer app has them. The release job runs this
before uploading, so a new app gets the same public contact as the viewer. Apps that already have a contact email are
left alone, and the values are never printed (only which fields were set).

    python3 scripts/play-contact.py net.alummahnow.app net.alummahnow.studio net.alummahnow.tv

Needs ANDROID_PUBLISHER_CREDENTIALS (never printed).
"""
import json
import os
import sys

from google.auth.transport.requests import AuthorizedSession
from google.oauth2 import service_account

API = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications"
SCOPE = "https://www.googleapis.com/auth/androidpublisher"
FIELDS = ("contactEmail", "contactWebsite")


def main() -> int:
    source, *targets = sys.argv[1:]
    creds = service_account.Credentials.from_service_account_info(
        json.loads(os.environ["ANDROID_PUBLISHER_CREDENTIALS"]), scopes=[SCOPE])
    http = AuthorizedSession(creds)

    def call(method, path, body=None):
        r = http.request(method, f"{API}/{path}", json=body, timeout=60)
        if r.status_code >= 300:
            raise RuntimeError(f"{method} {path.split('/')[0]}/… -> {r.status_code} {r.text[:300]}")
        return r.json() if r.content else {}

    def details(package):
        edit = call("POST", f"{package}/edits")["id"]
        try:
            return call("GET", f"{package}/edits/{edit}/details")
        finally:
            http.request("DELETE", f"{API}/{package}/edits/{edit}", timeout=60)

    wanted = {k: v for k, v in details(source).items() if k in FIELDS and v}
    if "contactEmail" not in wanted:
        print(f"::warning title=Play contact::{source} has no contact email to copy")
        return 0
    failed = 0
    for package in targets:
        try:
            current = details(package)
            if current.get("contactEmail"):
                print(f"{package}: contact email already set")
                continue
            patch = {k: v for k, v in wanted.items() if not current.get(k)}
            edit = call("POST", f"{package}/edits")["id"]
            call("PATCH", f"{package}/edits/{edit}/details", patch)
            call("POST", f"{package}/edits/{edit}:commit")
            print(f"{package}: set {', '.join(sorted(patch))} from {source}")
        except RuntimeError as error:
            failed += 1
            print(f"::error title=Play contact {package}::{error}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
