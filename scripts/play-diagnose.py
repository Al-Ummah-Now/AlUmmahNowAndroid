#!/usr/bin/env python3
"""Read-only Google Play diagnostic for one app (workflow "Play diagnose"; docs/RELEASE.md).

Uses the release service account (ANDROID_PUBLISHER_CREDENTIALS, never printed) to open edits, read what Play has,
stage changes that match what the release job sends, and ask Play to validate them. Every edit is deleted at the end:
nothing is ever committed, so nothing on Play changes.

    python3 scripts/play-diagnose.py net.alummahnow.app viewer-mobile

Checks, each in its own edit:
  baseline         validate an edit with no changes
  track no-op      internal track updated with its current content (the bundle path, which commits fine)
  en-US no-op      en-US listing patched with its current text
  listings (repo)  every locale folder's texts, as the release job sends them (listings.update)
  details no-op    app details patched with their current values
"""
import hashlib
import json
import os
import pathlib
import re
import sys

from google.auth.transport.requests import AuthorizedSession
from google.oauth2 import service_account

SERVICE_ACCOUNT_EMAIL = re.compile(r"@[\w-]+\.iam\.gserviceaccount\.com$", re.IGNORECASE)

API = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications"
SCOPE = "https://www.googleapis.com/auth/androidpublisher"
TEXTS = {"title": "title.txt", "shortDescription": "short-description.txt", "fullDescription": "full-description.txt"}


def grants(http, me: str, package: str, developer: str) -> None:
    """Play's own record of this account's permissions (users.list), so a Console screenshot can be checked against
    the identity the release job actually uses. Other users are only counted, never named (public logs)."""
    print(f"-- grants as Play's API sees them (users.list, developer {developer})")
    r = http.get(f"https://androidpublisher.googleapis.com/androidpublisher/v3/developers/{developer}/users",
                 params={"pageSize": -1})
    if r.status_code >= 300:
        print(f"    users.list -> {r.status_code} {r.text[:400]}")
        return
    data = r.json()
    users = data.get("users", [])
    if data.get("partial"):
        print("    (partial list: Play returned only what this account may see)")
    mine = [u for u in users if u.get("email", "").lower() == me.lower()]
    if not mine:
        print(f"    this account is NOT in the user list ({len(users)} users visible)")
    for u in mine:
        print(f"    this account: accessState={u.get('accessState')} expires={u.get('expirationTime', 'never')}")
        print(f"    account-level: {sorted(u.get('developerAccountPermissions', []))}")
        for g in u.get("grants", []):
            app = g.get("packageName") or g.get("name", "?")
            print(f"    app {app}: {sorted(g.get('appLevelPermissions', []))}")
        if not u.get("grants"):
            print("    app-level grants: none")
    listing = "CAN_MANAGE_PUBLIC_LISTING"
    others = [u for u in users if u not in mine and (
        listing + "_GLOBAL" in u.get("developerAccountPermissions", [])
        or any(g.get("packageName") == package and listing in g.get("appLevelPermissions", []) for g in u.get("grants", [])))]
    kinds = sorted("service account" if SERVICE_ACCOUNT_EMAIL.search(u.get("email", "")) else "Google account" for u in others)
    print(f"    other users with Manage store presence on {package}: {len(others)} {kinds}")


def main() -> int:
    package, project = sys.argv[1], sys.argv[2]
    info = json.loads(os.environ["ANDROID_PUBLISHER_CREDENTIALS"])
    creds = service_account.Credentials.from_service_account_info(info, scopes=[SCOPE])
    http = AuthorizedSession(creds)
    base = f"{API}/{package}"
    results: dict[str, bool] = {}

    def call(method: str, path: str, body=None, quiet=False):
        r = http.request(method, base + path, json=body)
        try:
            data = r.json() if r.content else {}
        except ValueError:
            data = {"raw": r.text[:500]}
        ok = r.status_code < 300
        if not ok:
            print(f"    {method} {path} -> {r.status_code} {json.dumps(data.get('error', data), ensure_ascii=False)}")
        elif not quiet:
            print(f"    {method} {path} -> {r.status_code}")
        return ok, data

    # Play keeps one open edit per app for this caller: opening a new one discards the last, so each check opens
    # its own edit, validates it and deletes it before the next.
    def new_edit() -> str | None:
        ok, data = call("POST", "/edits", {}, quiet=True)
        return data["id"] if ok else None

    def validate(name: str, edit: str):
        ok, _ = call("POST", f"/edits/{edit}:validate", quiet=True)
        call("DELETE", f"/edits/{edit}", quiet=True)
        results[name] = ok
        print(f"==> {name}: validate {'OK' if ok else 'REFUSED (above)'}")

    # The name only (before the @), so the owner can match it in Play Console → Users and permissions.
    email = info.get("client_email", "?")
    # Name and a fingerprint only: compare with `printf %s '<address from Play Console>' | shasum -a 256`.
    print(f"Service account {email.split('@')[0]}@… sha256(address)={hashlib.sha256(email.encode()).hexdigest()[:16]} "
          "(key in PLAY_SERVICE_ACCOUNT_JSON)")
    if os.environ.get("PLAY_DEVELOPER_ID"):
        grants(http, info.get("client_email", ""), package, os.environ["PLAY_DEVELOPER_ID"])
    try:
        print(f"Package {package}")
        edit = new_edit()
        if edit is None:
            print("==> could not open an edit: the service account has no access to this app")
            return 1

        print("-- state")
        _, details = call("GET", f"/edits/{edit}/details", quiet=True)
        # Contact fields are only named, not printed (public repo logs).
        print(f"    details: defaultLanguage={details.get('defaultLanguage')!r}, set: {sorted(k for k in details if k != 'kind')}")
        _, listings = call("GET", f"/edits/{edit}/listings", quiet=True)
        current = {l["language"]: l for l in listings.get("listings", [])}
        for lang, l in current.items():
            print(f"    listing {lang}: title={l.get('title')!r} short={len(l.get('shortDescription', ''))} chars "
                  f"full={len(l.get('fullDescription', ''))} chars")
        if not current:
            print("    listings: none")
        _, tracks = call("GET", f"/edits/{edit}/tracks", quiet=True)
        state_edit = edit
        for t in tracks.get("tracks", []):
            rel = [(r.get("status"), r.get("versionCodes"), r.get("name")) for r in t.get("releases", [])]
            print(f"    track {t['track']}: {rel}")
        for lang in current:
            for kind in ("icon", "featureGraphic", "phoneScreenshots"):
                _, imgs = call("GET", f"/edits/{edit}/listings/{lang}/{kind}", quiet=True)
                print(f"    images {lang}/{kind}: {len(imgs.get('images', []))}")

        print("-- baseline (no changes)")
        validate("baseline", state_edit)

        print("-- track no-op (internal, current content)")
        e = new_edit()
        internal = next((t for t in tracks.get("tracks", []) if t["track"] == "internal"), None)
        if e and internal:
            call("PUT", f"/edits/{e}/tracks/internal", internal)
            validate("track no-op", e)
        else:
            print("==> track no-op: skipped (no internal track)")

        print("-- en-US no-op (current text)")
        e = new_edit()
        if e and "en-US" in current:
            body = {k: current["en-US"].get(k, "") for k in TEXTS}
            call("PATCH", f"/edits/{e}/listings/en-US", body)
            validate("en-US no-op", e)
        else:
            print("==> en-US no-op: skipped (no en-US listing on Play)")

        print(f"-- listings from {project}/src/main/play/listings (what the release job sends)")
        e = new_edit()
        root = pathlib.Path(project) / "src/main/play/listings"
        if e:
            for folder in sorted(p for p in root.iterdir() if p.is_dir()):
                body = {k: (folder / f).read_text(encoding="utf-8").strip() for k, f in TEXTS.items() if (folder / f).exists()}
                call("PUT", f"/edits/{e}/listings/{folder.name}", body)
            validate("listings (repo)", e)
        for folder in sorted(p for p in root.iterdir() if p.is_dir()):
            e = new_edit()
            if e:
                body = {k: (folder / f).read_text(encoding="utf-8").strip() for k, f in TEXTS.items() if (folder / f).exists()}
                call("PUT", f"/edits/{e}/listings/{folder.name}", body)
                validate(f"listing {folder.name} alone (repo)", e)

        print("-- details no-op (current values)")
        e = new_edit()
        if e and details:
            call("PATCH", f"/edits/{e}/details", {k: v for k, v in details.items() if k != "kind"})
            validate("details no-op", e)
    finally:
        print("Every edit was deleted; nothing was committed.")

    listing = [ok for name, ok in results.items() if name.startswith("listing") or name == "details no-op"]
    if results.get("track no-op") and listing and not any(listing):
        print("::error title=Play refuses store-presence changes::Releases validate, but every change to the store "
              "listing or app details is refused with 403 PERMISSION_DENIED. Play Console → Users and permissions → "
              "this service account → App permissions → this app: \"Manage store presence\" must be on for this "
              "exact account (or granted under Account permissions), then Apply. Permission changes can take up to "
              "24 hours to reach the API: run this workflow again to check, no release needed.")
        return 1
    if results and all(results.values()):
        print("All checks validate: the release job's listing upload should commit.")
    return 0 if all(results.values()) else 1


if __name__ == "__main__":
    sys.exit(main())
