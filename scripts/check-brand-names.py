#!/usr/bin/env python3
"""Guard: no brand's name, domain, URL scheme, app ID or user agent is written in the apps' code, resources or build.

The apps are built once per brand (docs/BRANDS.md). What differs comes from brands/: text that names the brand goes in
src/main/brand with {brand}, code reads BuildBrand or BuildConfig, and manifests use placeholders. This fails on a new
hard-coded one, for Al Ummah Now and for every brand in brands/brands.json. Comments, tests, docs, store listings and
the net.alummahnow code packages are not checked. A line that is not about the brand (a repository name) carries the
marker `brand-name: not shown` on it or on the line above.

Usage: scripts/check-brand-names.py [repo root]
       scripts/check-brand-names.py --self-test
"""
import json
import pathlib
import re
import subprocess
import sys
import tempfile

MARKER = "brand-name: not shown"
SUFFIXES = {".kt", ".java", ".kts", ".gradle", ".xml", ".pro", ".toml", ".properties", ".json", ".html", ".txt"}
# brands/ is where brand values live. The rest belongs to one brand by its path, is made by a tool, or never ships.
SKIP = re.compile(
    r"^(brands|docs|store|scripts|art|review-shots|\.github|config)/|(^|/)src/(test|androidTest|testFixtures)[^/]*/"
    r"|(^|/)src/brand-[^/]+/|(^|/)src/main/play/|(^|/)design/src/main/kotlin/net/alummahnow/fanous/"
)
# The code's own package, in every brand's build: net.alummahnow.player, net/alummahnow/…, and the Core artifact.
PACKAGE = re.compile(r"\bnet([./])alummahnow(?=\1\w)|\bnet\.alummahnow(?=[:\"]\W)|\bnet\.alummahnow(?=:aun-core)")
APP_ID = re.compile(r"applicationId\s*=\s*\"")

# Al Ummah Now in any spelling. Other brands' names and domains are added from the brand file.
OURS = [r"al[ _-]?ummah[ _-]?now", r"\bummah now\b", r"(?:ال|لل)أمة الآن"]

KOTLIN = re.compile(r'"""[\s\S]*?"""|"(?:\\.|[^"\\\n])*"|/\*[\s\S]*?\*/|//[^\n]*')
XML = re.compile(r"<!--[\s\S]*?-->")
HASH = re.compile(r"(?m)^\s*#.*$")


def without_comments(text: str, suffix: str) -> str:
    """[text] with its comments blank and every line where it was. The marker is read from the original."""
    def blank(match):
        found = match[0]
        return found if found.startswith('"') else "\n" * found.count("\n")

    if suffix in {".kt", ".java", ".kts", ".gradle"}:
        return KOTLIN.sub(blank, text)
    if suffix in {".xml", ".html"}:
        return XML.sub(blank, text)
    if suffix in {".pro", ".toml", ".properties"}:
        return HASH.sub("", text)
    return text


def brand_words(root: pathlib.Path) -> re.Pattern:
    words = list(OURS)
    brands = root / "brands/brands.json"
    for brand in json.loads(brands.read_text(encoding="utf-8"))["brands"] if brands.is_file() else []:
        if brand["id"] == "default":
            continue
        words += [re.escape(name) for name in brand["name"].values()]
        for env in brand["environments"].values():
            words += [re.escape(domain) for domain in {*env["hosts"].values(), *env["linkDomains"]}]
        words += [re.escape(app) for app in brand["apps"].get("android", {}).values()]
    return re.compile("|".join(words), re.IGNORECASE)


def files(root: pathlib.Path):
    listed = subprocess.run(
        ["git", "-C", str(root), "ls-files", "-z", "--cached", "--others", "--exclude-standard"], check=True, capture_output=True
    ).stdout.decode().split("\0")
    for path in sorted(set(listed)):
        if path and pathlib.PurePath(path).suffix in SUFFIXES and not SKIP.search(path) and (root / path).is_file():
            yield path


def problems(root: pathlib.Path) -> list[str]:
    words = brand_words(root)
    found = []
    for path in files(root):
        original = (root / path).read_text(encoding="utf-8")
        before = original.split("\n")
        for index, line in enumerate(without_comments(original, pathlib.PurePath(path).suffix).split("\n")):
            if MARKER in before[index] or (index and MARKER in before[index - 1]):
                continue
            hit = words.search(line if APP_ID.search(line) else PACKAGE.sub("", line))
            if hit:
                found.append(f"{path}:{index + 1}: {hit[0]!r} is one brand's: {line.strip()[:140]}")
    return found


def self_test() -> None:
    bad = {
        "a/src/main/kotlin/A.kt": 'val host = "videos.alummahnow.net"',
        "a/src/main/kotlin/B.kt": 'val link = "https://alummahnow.link/v/1" // a link',
        "a/src/main/kotlin/C.kt": 'val agent = "AlUmmahNow/1"',
        "a/src/main/res/values/strings.xml": "<string name=\"a\">Welcome to Al Ummah Now</string>",
        "a/src/main/res/values-ar/strings.xml": "<string name=\"a\">مرحبًا بك في الأمة الآن</string>",
        "a/src/main/res/values-ar/more.xml": "<string name=\"a\">حسابك للأمة الآن</string>",
        "a/src/main/AndroidManifest.xml": '<data android:scheme="alummahnow-studio" />',
        "a/build.gradle.kts": 'applicationId = "net.alummahnow.app"',
        "a/src/main/kotlin/D.kt": 'val other = "api.second.example"',
        "a/src/main/kotlin/E.kt": 'val name = "Second"',
    }
    good = {
        "b/src/main/kotlin/A.kt": 'package net.alummahnow.b\nimport net.alummahnow.core.X\n// Al Ummah Now\n/* alummahnow.net\n */\nval url = "https://$host"',
        "b/src/main/kotlin/B.kt": 'const val EXTRA = "net.alummahnow.b.EXTRA"',
        "b/src/main/AndroidManifest.xml": '<!-- alummahnow.net --><service android:name="net.alummahnow.player.Service" />',
        "b/build.gradle.kts": 'android { namespace = "net.alummahnow.b" }\napi("net.alummahnow:aun-core:1")',
        "b/src/main/brand/values/strings.xml": '<string name="a">Welcome to {brand}</string>',
        "b/src/test/kotlin/T.kt": 'val host = "videos.alummahnow.net"',
        "settings.gradle.kts": '// brand-name: not shown\nrootProject.name = "AlUmmahNowAndroid"\nincludeModule("net.alummahnow", "aun-core")',
    }
    second = {
        "id": "second", "name": {"en": "Second", "ar": "الثانية"}, "apps": {"android": {"viewer": "example.second.app"}},
        "environments": {"production": {"hosts": {"api": "api.second.example"}, "linkDomains": ["second.example"]}},
    }
    with tempfile.TemporaryDirectory() as folder:
        root = pathlib.Path(folder)
        subprocess.run(["git", "init", "-q", folder], check=True)
        for path, text in {**bad, **good, "brands/brands.json": json.dumps({"brands": [second]})}.items():
            (root / path).parent.mkdir(parents=True, exist_ok=True)
            (root / path).write_text(text + "\n", encoding="utf-8")
        flagged = {line.split(":")[0] for line in problems(root)}
    assert flagged == set(bad), f"missed {set(bad) - flagged}, wrong {flagged - set(bad)}"
    print(f"check-brand-names: {len(bad)} hard-coded names found, {len(good)} fine files passed.")


def main() -> None:
    if sys.argv[1:] == ["--self-test"]:
        return self_test()
    root = pathlib.Path(sys.argv[1]) if len(sys.argv) > 1 else pathlib.Path(__file__).resolve().parent.parent
    found = problems(root)
    if found:
        print("\n".join(found), file=sys.stderr)
        sys.exit(f"{len(found)} hard-coded brand value(s). See docs/BRANDS.md, \"Write nothing about one brand\".")
    print("No brand is hard-coded.")


if __name__ == "__main__":
    main()
