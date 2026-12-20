#!/usr/bin/env python3
"""Fails when another brand's APK or bundle still carries Al Ummah Now's name, domains, links or user agent.

Usage: check-brand-apk.py <file.apk> [...]

Reads every file in the archive: code, the manifest, compiled resources and assets. Code packages are named
net.alummahnow in every brand's build, so a package or class name is no finding.
"""
import re
import sys
import zipfile

NAMES = ["Ummah Now", "الأمة الآن", "للأمة الآن"]
# Domains, URL schemes and the user agent. A package name has "net" before the word, never after it.
TEXT = re.compile(r"alummahnow\.(?:net|org|com)\b|alumm\.ah\b|alummahnow(?:-studio|-admin)?://|AlUmmahNow(?:-?Android)?/\d", re.IGNORECASE)
# The Core library holds Al Ummah Now's hosts until it takes them from the app (docs/BRANDS.md).
CORE = re.compile(r"^(lib|base/lib)/[^/]+/.*\.so$")


def texts(data):
    """The entry as ASCII-safe text: UTF-8 (code, resource pools), then UTF-16 (binary XML) with its zero bytes gone."""
    yield data
    yield data.replace(b"\0", b"")


def hits(data):
    found = set()
    for name in NAMES:
        if name.encode("utf-8") in data or name.encode("utf-16-le") in data:
            found.add(name)
    for text in texts(data):
        for match in TEXT.finditer(text.decode("latin-1")):
            found.add(match[0])
    return found


def problems(path):
    app, core = set(), set()
    with zipfile.ZipFile(path) as archive:
        for entry in archive.namelist():
            (core if CORE.match(entry) else app).update((entry, hit) for hit in hits(archive.read(entry)))
    return sorted(app), sorted(core)


def main(paths):
    if not paths:
        sys.exit(__doc__)
    failed = False
    for path in paths:
        app, core = problems(path)
        for entry, hit in app:
            print(f"{path}: {entry} has {hit!r}", file=sys.stderr)
        if core:
            print(f"{path}: the native libraries still have {sorted({hit for _, hit in core})} (docs/BRANDS.md, Core)")
        if not app:
            print(f"{path}: nothing of Al Ummah Now's in the app.")
        failed |= bool(app)
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main(sys.argv[1:])
