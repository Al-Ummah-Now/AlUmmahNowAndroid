#!/usr/bin/env python3
"""What's new for one app, in English and Arabic, from the pull requests merged since its last release.

Every pull request says what changed for people who use the app, in its description:

    Release note: Studio now checks the free space on your phone before it prepares a video.
    Release note (ar): يتحقق الاستوديو الآن من المساحة الفارغة على هاتفك قبل تجهيز المرئي.

or only `Release note: none`. A note goes to the apps in `Release note apps: studio, viewer` when the description has
that line, else to the app in the title's scope (`fix(studio): …`), else to every app that contains a changed module.

    release-notes.py write --app studio --since v2026.12.21 --until v2026.12.22 --play-dir studio-mobile/src/main/play
        writes release-notes/{en-US,ar}/internal.txt, newest first, whole notes only, at most 500 characters each
    release-notes.py check        checks one pull request description (PR_BODY in the environment; CI)

`write` reads pull requests with the gh CLI (GH_TOKEN) and commits from the local clone (needs full history).
"""
import argparse
import json
import os
import pathlib
import re
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
MODULES = {"viewer": "viewer-mobile", "studio": "studio-mobile", "tv": "viewer-tv"}
PLAY_MAX = 500
FALLBACK = {"en": "Fixes and improvements.", "ar": "إصلاحات وتحسينات."}
LINE = re.compile(r"^\s*Release note(?P<kind> \(ar\)| apps)?:\s*(?P<text>.*?)\s*$", re.IGNORECASE)


def parse(body: str) -> dict:
    """The note lines of a description: {en, ar, apps}, each absent when there is no such line."""
    found = {}
    for line in re.sub(r"<!--.*?-->", "", body or "", flags=re.DOTALL).splitlines():
        if m := LINE.match(line):
            kind = (m["kind"] or "").strip().lower()
            found.setdefault({"": "en", "(ar)": "ar", "apps": "apps"}[kind], m["text"])
    return found


def problems(body: str) -> list[str]:
    note = parse(body)
    en, ar = note.get("en"), note.get("ar")
    if not en:
        return ["Add `Release note: …` and `Release note (ar): …`, or `Release note: none` when nobody will notice."]
    if en.lower().rstrip(".") == "none":
        return ["`Release note: none` takes no Arabic note."] if ar else []
    errors = []
    if not ar:
        errors.append("Add `Release note (ar): …`, the same note in Arabic.")
    elif re.search(r"[A-Za-z0-9·]", ar):
        errors.append("The Arabic note has Latin letters, ASCII digits or a middle dot.")
    for name, text in (("English", en), ("Arabic", ar or "")):
        if len(text) > PLAY_MAX:
            errors.append(f"The {name} note is {len(text)} characters; Google Play takes {PLAY_MAX}.")
    unknown = [a for a in apps_line(note) if a not in MODULES]
    if unknown:
        errors.append(f"`Release note apps:` takes {', '.join(MODULES)}; not {', '.join(unknown)}.")
    return errors


def apps_line(note: dict) -> list[str]:
    return [a.strip().lower() for a in note.get("apps", "").split(",") if a.strip()]


def closure(module: str, root: pathlib.Path = ROOT) -> set[str]:
    """The module and every module it is built from."""
    seen, queue = set(), [module]
    while queue:
        name = queue.pop()
        build = root / name / "build.gradle.kts"
        if name in seen or not build.exists():
            continue
        seen.add(name)
        queue += re.findall(r'project\(":([\w-]+)"\)', build.read_text(encoding="utf-8"))
    return seen


def concerns(pull: dict, app: str, modules: set[str]) -> bool:
    if named := apps_line(parse(pull["body"])):
        return app in named
    scope = re.match(r"^\w+\(([^)]*)\)", pull["title"])
    scoped = {s.strip().lower() for s in scope[1].split(",")} & set(MODULES) if scope else set()
    if scoped:
        return app in scoped
    parts = [f["path"].split("/") for f in pull["files"]]
    return any(p[0] in modules and p[1:2] == ["src"] and "test" not in p[2].lower() for p in parts if len(p) > 3)


def compose(pulls: list[dict], app: str, modules: set[str], limit: int = PLAY_MAX) -> dict[str, str]:
    """Whole notes in the given order while both languages fit; the same notes in both."""
    chosen = {"en": [], "ar": []}
    for pull in pulls:
        if problems(pull["body"]) or not concerns(pull, app, modules):
            continue
        note = parse(pull["body"])
        if note["en"].lower().rstrip(".") == "none" or note["en"] in chosen["en"]:
            continue
        # Two characters for the bullet and one for the line break
        if all(sum(len(n) + 3 for n in chosen[lang] + [note[lang]]) <= limit for lang in chosen):
            for lang in chosen:
                chosen[lang].append(note[lang])
    return {lang: "\n".join(f"• {n}" for n in notes) if len(notes) > 1 else (notes or [FALLBACK[lang]])[0]
            for lang, notes in chosen.items()}


def run(*args: str) -> str:
    return subprocess.run(args, cwd=ROOT, check=True, capture_output=True, text=True).stdout


def merged(since: str, until: str) -> list[dict]:
    """The pull requests merged after `since`, up to `until`, newest first."""
    order = {sha: i for i, sha in enumerate(run("git", "rev-list", f"{since}..{until}").split())}
    if not order:
        return []
    start = run("git", "log", "-1", "--format=%cs", since).strip()
    pulls = json.loads(run("gh", "pr", "list", "--state", "merged", "--base", "main", "--limit", "300",
                           "--search", f"merged:>={start}", "--json", "number,title,body,files,mergeCommit"))
    pulls = [p for p in pulls if (p["mergeCommit"] or {}).get("oid") in order]
    return sorted(pulls, key=lambda p: order[p["mergeCommit"]["oid"]])


def previous(until: str) -> str:
    """The release tag before `until` on the same history."""
    return run("git", "describe", "--tags", "--abbrev=0", "--match", "v[0-9]*", f"{until}^").strip()


def notes(app: str, since: str, until: str) -> dict[str, str]:
    pulls = merged(since, until)
    result = compose(pulls, app, closure(MODULES[app]))
    silent = [f"#{p['number']}" for p in pulls if problems(p["body"])]
    print(f"{app} {since}..{until}: {len(pulls)} pull requests"
          + (f", without a usable note: {', '.join(silent)}" if silent else ""), file=sys.stderr)
    return result


def write(text: dict[str, str], play: pathlib.Path) -> None:
    for lang, folder in (("en", "en-US"), ("ar", "ar")):
        file = play / "release-notes" / folder / "internal.txt"
        file.write_text(text[lang] + "\n", encoding="utf-8")
        print(f"{file}:\n{text[lang]}")


def main() -> int:
    parser = argparse.ArgumentParser()
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("check")
    writer = commands.add_parser("write")
    writer.add_argument("--app", choices=MODULES, required=True)
    writer.add_argument("--since", help="default: the release tag before --until")
    writer.add_argument("--until", required=True)
    writer.add_argument("--play-dir", type=pathlib.Path, required=True)
    args = parser.parse_args()
    if args.command == "check":
        errors = problems(os.environ.get("PR_BODY", ""))
        for error in errors:
            print(f"::error title=Release note::{error}")
        return 1 if errors else 0
    write(notes(args.app, args.since or previous(args.until), args.until), args.play_dir)
    return 0


if __name__ == "__main__":
    sys.exit(main())
