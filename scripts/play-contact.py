#!/usr/bin/env python3
"""Sets each app's Play contact details (Store settings → Store listing contact details) from the repo.

store/play/contact.json gives each package's public contact fields that Play's API can set (edits.details: contactWebsite,
contactPhone, contactEmail). Play's API has no privacy policy field: that URL is set once in Play Console
(docs/RELEASE.md). The contact email is not kept in this public repo: an app with none gets the source app's (the viewer
app's), because Play refuses to commit any edit of an app with no contact email ("This app does not have a contact email
address set.").

Idempotent: an app whose details already match is left alone (no edit is committed). Values are never printed, only
which fields were set.

    python3 scripts/play-contact.py net.alummahnow.app net.alummahnow.app net.alummahnow.studio net.alummahnow.tv
                                    (source of the contact email)  (apps to set)

Needs ANDROID_PUBLISHER_CREDENTIALS (never printed).
"""
import json
import os
import pathlib
import sys

from google.auth.transport.requests import AuthorizedSession
from google.oauth2 import service_account

API = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications"
SCOPE = "https://www.googleapis.com/auth/androidpublisher"
CONTACT = pathlib.Path(__file__).resolve().parent.parent / "store/play/contact.json"
FIELDS = ("contactEmail", "contactWebsite", "contactPhone")


def main() -> int:
    source, *targets = sys.argv[1:]
    repo = json.loads(CONTACT.read_text(encoding="utf-8"))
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

    source_email = details(source).get("contactEmail")
    failed = 0
    for package in targets:
        try:
            wanted = {k: v for k, v in repo.get(package, {}).items() if k in FIELDS and v}
            current = details(package)
            if not current.get("contactEmail") and "contactEmail" not in wanted:
                if not source_email:
                    print(f"::warning title=Play contact {package}::no contact email, and {source} has none to copy")
                else:
                    wanted["contactEmail"] = source_email
            patch = {k: v for k, v in wanted.items() if current.get(k) != v}
            if not patch:
                print(f"{package}: contact details already as in the repo")
                continue
            edit = call("POST", f"{package}/edits")["id"]
            call("PATCH", f"{package}/edits/{edit}/details", patch)
            call("POST", f"{package}/edits/{edit}:commit")
            print(f"{package}: set {', '.join(sorted(patch))}")
        except RuntimeError as error:
            failed += 1
            print(f"::error title=Play contact {package}::{error}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
