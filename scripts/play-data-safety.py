#!/usr/bin/env python3
"""Play's Data safety form for each app, as the CSV that Play Console imports and the API takes.

The answers live in store/play/data-safety.csv: one row per data type an app collects, with the source files that
prove it (audited; data-safety.md explains each one). This script turns that file into Play's own CSV, the full form
with Play's question ids (the layout of the sample CSV in Play's Help Center, answer 10787469), one file per app:

    store/play/data-safety/<package>.csv

    scripts/play-data-safety.py            write the per-app files
    scripts/play-data-safety.py --check    fail if a per-app file is not what data-safety.csv gives (CI)
    scripts/play-data-safety.py --post net.alummahnow.app net.alummahnow.tv …
                                           send each app's file to Play (applications.dataSafety; release job)

A data type listed more than once for one app (the viewer's push id and its live viewer id are both "Device or other
IDs") is answered once, as data-safety.md says: purposes joined, processed ephemerally only if every row is, and
optional if any row is.

--post needs ANDROID_PUBLISHER_CREDENTIALS (never printed). Play overwrites the whole form with each post, so sending
the same file again changes nothing.
"""
import csv
import io
import json
import os
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
SOURCE = ROOT / "store/play/data-safety.csv"
OUT = ROOT / "store/play/data-safety"
API = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications"
SCOPE = "https://www.googleapis.com/auth/androidpublisher"
HEADER = ["Question ID (machine readable)", "Response ID (machine readable)", "Response value", "Answer requirement",
          "Human-friendly question label"]

# Play's data types, in the form's order: (question id, response id, category, type), with the category and type
# names data-safety.csv uses where they differ from Play's labels.
TYPES = [
    ("PSL_DATA_TYPES_PERSONAL", "PSL_NAME", "Personal info", "Name"),
    ("PSL_DATA_TYPES_PERSONAL", "PSL_EMAIL", "Personal info", "Email address"),
    ("PSL_DATA_TYPES_PERSONAL", "PSL_USER_ACCOUNT", "Personal info", "User IDs"),
    ("PSL_DATA_TYPES_PERSONAL", "PSL_ADDRESS", "Personal info", "Address"),
    ("PSL_DATA_TYPES_PERSONAL", "PSL_PHONE", "Personal info", "Phone number"),
    ("PSL_DATA_TYPES_PERSONAL", "PSL_RACE_ETHNICITY", "Personal info", "Race and ethnicity"),
    ("PSL_DATA_TYPES_PERSONAL", "PSL_POLITICAL_RELIGIOUS", "Personal info", "Political or religious beliefs"),
    ("PSL_DATA_TYPES_PERSONAL", "PSL_SEXUAL_ORIENTATION_GENDER_IDENTITY", "Personal info", "Sexual orientation or gender identity"),
    ("PSL_DATA_TYPES_PERSONAL", "PSL_OTHER_PERSONAL", "Personal info", "Other info"),
    ("PSL_DATA_TYPES_FINANCIAL", "PSL_PURCHASE_HISTORY", "Financial info", "Purchase history"),
    ("PSL_DATA_TYPES_FINANCIAL", "PSL_CREDIT_SCORE", "Financial info", "Credit info"),
    ("PSL_DATA_TYPES_FINANCIAL", "PSL_CREDIT_DEBIT_BANK_ACCOUNT_NUMBER", "Financial info", "Credit card, debit card, or bank account number"),
    ("PSL_DATA_TYPES_FINANCIAL", "PSL_OTHER", "Financial info", "Other financial info"),
    ("PSL_DATA_TYPES_LOCATION", "PSL_APPROX_LOCATION", "Location", "Approximate location"),
    ("PSL_DATA_TYPES_LOCATION", "PSL_PRECISE_LOCATION", "Location", "Precise location"),
    ("PSL_DATA_TYPES_SEARCH_AND_BROWSING", "PSL_WEB_BROWSING_HISTORY", "Web browsing", "Web browsing history"),
    ("PSL_DATA_TYPES_EMAIL_AND_TEXT", "PSL_EMAILS", "Messages", "Emails"),
    ("PSL_DATA_TYPES_EMAIL_AND_TEXT", "PSL_SMS_CALL_LOG", "Messages", "SMS or MMS messages"),
    ("PSL_DATA_TYPES_EMAIL_AND_TEXT", "PSL_OTHER_MESSAGES", "Messages", "Other in-app messages"),
    ("PSL_DATA_TYPES_PHOTOS_AND_VIDEOS", "PSL_PHOTOS", "Photos and videos", "Photos"),
    ("PSL_DATA_TYPES_PHOTOS_AND_VIDEOS", "PSL_VIDEOS", "Photos and videos", "Videos"),
    ("PSL_DATA_TYPES_AUDIO", "PSL_AUDIO", "Audio files", "Voice or sound recordings"),
    ("PSL_DATA_TYPES_AUDIO", "PSL_MUSIC", "Audio files", "Music files"),
    ("PSL_DATA_TYPES_AUDIO", "PSL_OTHER_AUDIO", "Audio files", "Other audio files"),
    ("PSL_DATA_TYPES_HEALTH_AND_FITNESS", "PSL_HEALTH", "Health and fitness", "Health information"),
    ("PSL_DATA_TYPES_HEALTH_AND_FITNESS", "PSL_FITNESS", "Health and fitness", "Fitness information"),
    ("PSL_DATA_TYPES_CONTACTS", "PSL_CONTACTS", "Contacts", "Contacts"),
    ("PSL_DATA_TYPES_CALENDAR", "PSL_CALENDAR", "Calendar", "Calendar events"),
    ("PSL_DATA_TYPES_APP_PERFORMANCE", "PSL_CRASH_LOGS", "App info and performance", "Crash logs"),
    ("PSL_DATA_TYPES_APP_PERFORMANCE", "PSL_PERFORMANCE_DIAGNOSTICS", "App info and performance", "Diagnostics"),
    ("PSL_DATA_TYPES_APP_PERFORMANCE", "PSL_OTHER_PERFORMANCE", "App info and performance", "Other app performance data"),
    ("PSL_DATA_TYPES_FILES_AND_DOCS", "PSL_FILES_AND_DOCS", "Files and docs", "Files and docs"),
    ("PSL_DATA_TYPES_APP_ACTIVITY", "PSL_USER_INTERACTION", "App activity", "App interactions"),
    ("PSL_DATA_TYPES_APP_ACTIVITY", "PSL_IN_APP_SEARCH_HISTORY", "App activity", "In-app search history"),
    ("PSL_DATA_TYPES_APP_ACTIVITY", "PSL_APPS_ON_DEVICE", "App activity", "Installed apps"),
    ("PSL_DATA_TYPES_APP_ACTIVITY", "PSL_USER_GENERATED_CONTENT", "App activity", "Other user-generated content"),
    ("PSL_DATA_TYPES_APP_ACTIVITY", "PSL_OTHER_APP_ACTIVITY", "App activity", "Other actions"),
    ("PSL_DATA_TYPES_IDENTIFIERS", "PSL_DEVICE_ID", "Device or other IDs", "Device or other IDs"),
]

# Play's labels where they differ from the names above.
PLAY_LABELS = {"PSL_USER_ACCOUNT": "Personal identifiers", "PSL_OTHER_PERSONAL": "Other personal info",
               "PSL_USER_INTERACTION": "Page views and taps in app", "PSL_DEVICE_ID": "Device or other identifiers"}
PLAY_CATEGORIES = {"Device or other IDs": "Device or other identifiers"}

PURPOSES = [
    ("PSL_APP_FUNCTIONALITY", "App functionality"),
    ("PSL_ANALYTICS", "Analytics"),
    ("PSL_DEVELOPER_COMMUNICATIONS", "Developer communications"),
    ("PSL_FRAUD_PREVENTION_SECURITY", "Fraud prevention, security, and compliance"),
    ("PSL_ADVERTISING", "Advertising or marketing"),
    ("PSL_PERSONALIZATION", "Personalization"),
    ("PSL_ACCOUNT_MANAGEMENT", "Account management"),
]

# Answers every app shares (data-safety.md "Answers shared by every app"): https everywhere, and a way to ask for
# deletion (the Auth account-deletion page, and Delete account in the apps with accounts).
ENCRYPTED_IN_TRANSIT = True
USER_CAN_REQUEST_DELETION = True

TRUE, FALSE = "TRUE", "FALSE"


def answers() -> dict[str, dict[str, dict]]:
    """package -> Play response id -> merged answer, from data-safety.csv."""
    by_type = {(category, kind): response for _, response, category, kind in TYPES}
    apps: dict[str, dict[str, dict]] = {}
    with SOURCE.open(encoding="utf-8", newline="") as f:
        for row in csv.DictReader(f):
            if row["collected"] != "yes":
                continue
            if row["shared"] != "no":
                raise ValueError(f"{row['package']} {row['data_type']}: shared data needs sharing purposes, not written yet")
            response = by_type.get((row["data_category"], row["data_type"]))
            if response is None:
                raise ValueError(f"{row['package']}: unknown data type {row['data_category']} / {row['data_type']}")
            purposes = {p.strip() for p in row["purposes"].split(";")}
            unknown = purposes - {label for _, label in PURPOSES}
            if unknown:
                raise ValueError(f"{row['package']} {row['data_type']}: unknown purposes {sorted(unknown)}")
            current = apps.setdefault(row["package"], {}).get(response)
            ephemeral, optional = row["ephemeral"] == "yes", row["required_or_optional"] == "optional"
            if current:
                purposes |= current["purposes"]
                ephemeral = ephemeral and current["ephemeral"]
                optional = optional or current["optional"]
            apps[row["package"]][response] = {"purposes": purposes, "ephemeral": ephemeral, "optional": optional}
    return apps


def form(collected: dict[str, dict]) -> str:
    """Play's CSV for one app: every question of the form, with this app's answers."""
    rows = [HEADER,
            ["PSL_DATA_COLLECTION_COLLECTS_PERSONAL_DATA", "", TRUE if collected else FALSE, "REQUIRED",
             "Does your app collect or share any of the required user data types?"],
            ["PSL_DATA_COLLECTION_ENCRYPTED_IN_TRANSIT", "", TRUE if ENCRYPTED_IN_TRANSIT else FALSE, "MAYBE_REQUIRED",
             "Is all of the user data collected by your app encrypted in transit?"],
            ["PSL_DATA_COLLECTION_USER_REQUEST_DELETE", "", TRUE if USER_CAN_REQUEST_DELETION else FALSE, "MAYBE_REQUIRED",
             "Do you provide a way for users to request that their data is deleted?"]]
    for question, response, category, kind in TYPES:
        label = f"{PLAY_CATEGORIES.get(category, category)}\n{PLAY_LABELS.get(response, kind)}"
        rows.append([question, response, TRUE if response in collected else "", "MULTIPLE_CHOICE", label])
    for _, response, _, kind in TYPES:
        answer = collected.get(response)
        head = f"PSL_DATA_USAGE_RESPONSES:{response}"
        label = f"Data usage and handling ({PLAY_LABELS.get(response, kind)})"

        def mark(on: bool) -> str:
            return TRUE if answer and on else ""

        rows += [
            [f"{head}:PSL_DATA_USAGE_COLLECTION_AND_SHARING", "PSL_DATA_USAGE_ONLY_COLLECTED", mark(True), "MULTIPLE_CHOICE",
             f"{label}\nIs this data collected, shared, or both?\nCollected"],
            [f"{head}:PSL_DATA_USAGE_COLLECTION_AND_SHARING", "PSL_DATA_USAGE_ONLY_SHARED", "", "MULTIPLE_CHOICE",
             f"{label}\nIs this data collected, shared, or both?\nShared"],
            [f"{head}:PSL_DATA_USAGE_EPHEMERAL", "", (TRUE if answer["ephemeral"] else FALSE) if answer else "",
             "MAYBE_REQUIRED", f"{label}\nIs this data processed ephemerally?"],
        ]
        control = f"{label}\nIs this data required for your app, or can users choose whether it's collected?\n"
        rows += [
            [f"{head}:DATA_USAGE_USER_CONTROL", "PSL_DATA_USAGE_USER_CONTROL_OPTIONAL", mark(bool(answer and answer["optional"])),
             "SINGLE_CHOICE", control + "Users can choose whether this data is collected"],
            [f"{head}:DATA_USAGE_USER_CONTROL", "PSL_DATA_USAGE_USER_CONTROL_REQUIRED", mark(bool(answer and not answer["optional"])),
             "SINGLE_CHOICE", control + "Data collection is required (users can't turn off this data collection)"],
        ]
        for purpose, name in PURPOSES:
            rows.append([f"{head}:DATA_USAGE_COLLECTION_PURPOSE", purpose, mark(bool(answer and name in answer["purposes"])),
                         "MULTIPLE_CHOICE", f"{label}\nWhy is this user data collected? Select all that apply.\n{name}"])
        for purpose, name in PURPOSES:
            rows.append([f"{head}:DATA_USAGE_SHARING_PURPOSE", purpose, "", "MULTIPLE_CHOICE",
                         f"{label}\nWhy is this user data shared? Select all that apply.\n{name}"])
    out = io.StringIO()
    csv.writer(out, lineterminator="\n").writerows(rows)
    return out.getvalue()


def files() -> dict[pathlib.Path, str]:
    return {OUT / f"{package}.csv": form(collected) for package, collected in sorted(answers().items())}


def post(packages: list[str]) -> int:
    from google.auth.transport.requests import AuthorizedSession
    from google.oauth2 import service_account

    creds = service_account.Credentials.from_service_account_info(
        json.loads(os.environ["ANDROID_PUBLISHER_CREDENTIALS"]), scopes=[SCOPE])
    http = AuthorizedSession(creds)
    failed = 0
    for package in packages:
        path = OUT / f"{package}.csv"
        if not path.is_file():
            print(f"::error title=Data safety {package}::no {path.relative_to(ROOT)}")
            failed += 1
            continue
        r = http.post(f"{API}/{package}/dataSafety", json={"safetyLabels": path.read_text(encoding="utf-8")}, timeout=60)
        if r.status_code >= 300:
            failed += 1
            print(f"::error title=Data safety {package}::Play answered {r.status_code}: {r.text[:500]}")
        else:
            print(f"{package}: data safety form sent ({path.relative_to(ROOT)})")
    return 1 if failed else 0


def main() -> int:
    if "--post" in sys.argv:
        return post([a for a in sys.argv[1:] if not a.startswith("--")])
    expected = files()
    if "--check" in sys.argv:
        stale = [p for p, text in expected.items() if not p.is_file() or p.read_text(encoding="utf-8") != text]
        extra = sorted(set(OUT.glob("*.csv")) - set(expected))
        for p in stale:
            print(f"{p.relative_to(ROOT)} is not what store/play/data-safety.csv gives: run scripts/play-data-safety.py")
        for p in extra:
            print(f"{p.relative_to(ROOT)} has no app in store/play/data-safety.csv: delete it")
        return 1 if stale or extra else 0
    OUT.mkdir(parents=True, exist_ok=True)
    for path, text in expected.items():
        path.write_text(text, encoding="utf-8")
    print(f"{len(expected)} data safety forms in {OUT.relative_to(ROOT)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
