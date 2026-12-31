#!/usr/bin/env python3
"""Tests release-notes.py and play-promote.py without GitHub or Play (CI static checks)."""
import contextlib
import importlib.util
import io
import itertools
import json
import pathlib
import unittest
from unittest import mock

HERE = pathlib.Path(__file__).resolve().parent


def load(name):
    spec = importlib.util.spec_from_file_location(name.replace("-", "_"), HERE / f"{name}.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


notes, play = load("release-notes"), load("play-promote")
AR = "صار التشغيل أسرع."
TWO = """Text

Release note: The time left for an upload is right on slow connections.
Release note (ar): الوقت المتبقي للرفع صار صحيحًا حتى مع الاتصال البطيء.
Release note apps: studio

Release note: When you sign in again, you stay signed in.
Release note (ar): عند تسجيل الدخول من جديد، تبقى مسجّل الدخول.
Release note apps: %s
"""


def pull(title="fix: x", en="Playback is faster.", ar=AR, files=("player/src/main/A.kt",), extra=""):
    return {"title": title, "body": f"Text\n\nRelease note: {en}\nRelease note (ar): {ar}\n{extra}",
            "files": [{"path": f} for f in files]}


class Notes(unittest.TestCase):
    def test_check(self):
        self.assertEqual(notes.problems(pull()["body"]), [])
        self.assertEqual(notes.problems("Release note: none"), [])
        self.assertTrue(notes.problems("No note"))
        self.assertTrue(notes.problems("Release note: Faster."))
        self.assertTrue(notes.problems("Release note: none\nRelease note (ar): شيء"))
        self.assertTrue(notes.problems(pull(ar="صار 10 مرات")["body"]))
        self.assertTrue(notes.problems(pull(en="x" * 501)["body"]))
        self.assertTrue(notes.problems(pull(extra="Release note apps: phone")["body"]))
        self.assertTrue(notes.problems("<!-- Release note: none -->"))

    def test_the_check_takes_one_note_or_more(self):
        two = TWO % "studio, viewer"
        self.assertEqual(notes.problems(two), [])
        self.assertEqual(notes.split("No note"), [""])
        # One note, whatever the order of its lines, stays one note
        lines = ["Release note: Faster.", "Release note (ar): أسرع.", "Release note apps: viewer"]
        for order in itertools.permutations(lines):
            self.assertEqual(len(notes.split("\n".join(order))), 1)
            self.assertEqual(notes.problems("\n".join(order)), [])
        for wrong, told in ((two.replace("Release note (ar): عند", "عند"), "Note 2: Add `Release note (ar)"),
                            (two.replace("بطيء", "بطيء 3"), "Note 1: The Arabic note has"),
                            (two.replace("apps: studio, viewer", "apps: phone"), "Note 2: `Release note apps:` takes"),
                            ("Release note: none\n" + two, "stands alone"),
                            (two + "Release note: none\n", "stands alone")):
            self.assertTrue(any(told in e for e in notes.problems(wrong)), (told, notes.problems(wrong)))

    def test_two_notes_go_to_their_own_apps(self):
        both = [{**pull(files=("gradle/libs.versions.toml",)), "body": TWO % "studio, viewer, tv"}]
        got = {app: notes.compose(both, app, notes.closure(module)) for app, module in notes.MODULES.items()}
        self.assertEqual(got["studio"]["en"], "• The time left for an upload is right on slow connections.\n"
                                              "• When you sign in again, you stay signed in.")
        self.assertEqual(got["studio"]["ar"], "• الوقت المتبقي للرفع صار صحيحًا حتى مع الاتصال البطيء.\n"
                                              "• عند تسجيل الدخول من جديد، تبقى مسجّل الدخول.")
        for app in ("viewer", "tv"):
            self.assertEqual(got[app], {"en": "When you sign in again, you stay signed in.",
                                        "ar": "عند تسجيل الدخول من جديد، تبقى مسجّل الدخول."})

    def test_which_app(self):
        modules = {"viewer-mobile", "player"}
        self.assertTrue(notes.concerns(pull(), "viewer", modules))
        self.assertFalse(notes.concerns(pull(files=("feature-studio/src/main/A.kt",)), "viewer", modules))
        self.assertFalse(notes.concerns(pull(files=("player/src/test/A.kt",)), "viewer", modules))
        self.assertFalse(notes.concerns(pull(title="fix(studio): x"), "viewer", modules))
        self.assertTrue(notes.concerns(pull(title="fix(studio): x", extra="Release note apps: viewer, tv"), "viewer", modules))

    def test_a_note_about_studio_stays_in_studio(self):
        # As in #255: Studio's screen, and shared modules that every app is built from
        shared = pull(title="Sheets", en="In Studio's bulk edit, Apply stays in view.",
                      files=("feature-studio/src/main/A.kt", "design/src/main/A.kt", "viewer-mobile/src/main/A.kt"))
        got = {app: notes.compose([shared], app, notes.closure(module))["en"] for app, module in notes.MODULES.items()}
        self.assertEqual(got.pop("studio"), "In Studio's bulk edit, Apply stays in view.")
        self.assertEqual(got, dict.fromkeys(("viewer", "tv"), "Fixes and improvements."))
        # The apps line and the title still decide, and a viewer change may mention Studio
        for change in ({"extra": "Release note apps: viewer, studio"}, {"title": "fix(viewer): x"},
                       {"files": ("viewer-mobile/src/main/A.kt",)}):
            told = pull(**{"title": "x", "en": "The menu opens Studio.", "files": ("design/src/main/A.kt",), **change})
            self.assertTrue(notes.concerns(told, "viewer", notes.closure("viewer-mobile")), change)

    def test_an_app_without_a_change_of_its_own_gets_the_neutral_line(self):
        for app, module in notes.MODULES.items():
            other = "viewer" if app != "viewer" else "studio"
            for change in ([], [pull(title=f"fix({other}): x")], [pull(extra=f"Release note apps: {other}")],
                           [pull(en="none")], [pull(files=(f"{module}/src/test/A.kt",))]):
                self.assertEqual(notes.compose(change, app, notes.closure(module)),
                                 {"en": "Fixes and improvements.", "ar": "إصلاحات وتحسينات."}, (app, change))
            for lang, folder in (("en", "en-US"), ("ar", "ar")):
                file = notes.ROOT / module / "src/main/play/release-notes" / folder / "internal.txt"
                self.assertEqual(file.read_text(encoding="utf-8").strip(), notes.FALLBACK[lang])

    def test_an_admin_change_reaches_no_other_app(self):
        shared = ("admin-mobile/src/main/A.kt", "design/src/main/A.kt")
        for app, module in notes.MODULES.items():
            modules = notes.closure(module)
            self.assertFalse(notes.concerns(pull(title="fix(admin): x", files=shared), app, modules))
            self.assertTrue(notes.concerns(pull(title=f"fix(admin, {app}): x", files=shared), app, modules))
            self.assertTrue(notes.concerns(pull(title="fix(admin): x", extra=f"Release note apps: {app}"), app, modules))

    def test_modules_follow_the_build(self):
        self.assertIn("core-bridge", notes.closure("studio-mobile"))
        self.assertNotIn("feature-studio", notes.closure("viewer-mobile"))

    def test_compose(self):
        self.assertEqual(notes.compose([], "viewer", {"player"}), notes.FALLBACK)
        self.assertEqual(notes.compose([pull(), pull(en="none")], "viewer", {"player"}),
                         {"en": "Playback is faster.", "ar": AR})
        many = notes.compose([pull(en=f"{i} " + "x" * 200, ar="ب" * 200) for i in range(4)], "viewer", {"player"})
        self.assertEqual(len(many["en"].splitlines()), 2)
        self.assertEqual(len(many["ar"].splitlines()), 2)
        self.assertLessEqual(max(map(len, many.values())), notes.PLAY_MAX)


class Unaccounted(unittest.TestCase):
    """main has c1 (old release), then c2 to c4 from #7, rebased, and c5 with its subject."""

    def told(self, c5=(), pages=1, broken=False):
        def link(state="MERGED", base="main", commit="c4"):
            return {"state": state, "baseRefName": base, "mergeCommit": commit and {"oid": commit}}

        links = {"c5": [link(**p) for p in c5], "c4": [link()], "c3": [link()], "c2": [link("CLOSED", commit=None), link()], "c1": []}
        self.asked = 0

        def run(*args):
            if args[:3] == ("gh", "pr", "list"):
                return json.dumps([{**pull(), "number": 7, "mergeCommit": {"oid": "c4"}}])
            if args[0] == "gh":
                if broken:
                    raise RuntimeError("no answer")
                at = next((int(a[6:]) for a in args if a.startswith("after=")), 0)
                size = -(-len(links) // pages)
                self.asked += 1
                nodes = [{"oid": c, "associatedPullRequests": {"nodes": p}} for c, p in links.items()][at:at + size]
                page = {"hasNextPage": at + size < len(links), "endCursor": str(at + size)}
                history = {"pageInfo": page, "nodes": nodes}
                return json.dumps({"data": {"repository": {"object": {"history": history}}}})
            if args[1] == "rev-list":
                return "c5\nc4\nc3\nc2\n"
            if args[1] == "log" and "--format=%H %s" in args:
                return "c5 100% faster\nc4 Three\nc3 Two\nc2 One\n"
            return "2026-12-29\n"

        out = io.StringIO()
        with mock.patch.object(notes, "run", run), contextlib.redirect_stdout(out):
            self.assertEqual(notes.notes("viewer", "v1", "v2")["en"], "Playback is faster.")
        return out.getvalue()

    def test_every_commit_of_a_rebased_pull_request_is_accounted_for(self):
        self.assertEqual(self.told(c5=[{"commit": "c5"}]), "")

    def test_names_the_commits_without_a_merged_pull_request(self):
        for c5 in ([], [{"state": "OPEN", "commit": None}], [{"base": "other"}], [{"commit": None}]):
            told = self.told(c5)
            self.assertTrue(told.startswith("::warning title=Release notes v1..v2::"), told)
            self.assertTrue(told.endswith(": c5 100%25 faster\n"), told)

    def test_reads_as_many_pages_as_the_range_needs(self):
        self.assertIn("c5", self.told(pages=5))
        self.assertEqual(self.asked, 4)

    def test_a_failed_check_does_not_stop_the_release(self):
        self.assertIn("::warning", self.told(broken=True))


def release(name, number, status="completed"):
    return {"name": name, "versionCodes": [str(number)], "status": status}


class Promote(unittest.TestCase):
    def run_with(self, internal, closed, dry_run=False, refuse=None):
        self.calls = []

        def call(method, path, body=None):
            self.calls.append((method, path.split("/edits")[-1], body))
            if refuse and path.endswith(refuse):
                raise RuntimeError("refused")
            if path.endswith("/edits"):
                return {"id": "7"}
            return {"releases": internal if path.endswith("internal") else closed} if method == "GET" else {}

        return play.promote("viewer", "app", "Testing", call, lambda *a: {"en": str(a), "ar": AR}, dry_run)

    def did(self):
        return [f"{m} {p}" for m, p, _ in self.calls]

    def test_replaces_the_draft_and_commits(self):
        self.assertTrue(self.run_with([release("1.3", 30)], [release("1.3", 30, "draft"), release("1.1", 10)]))
        body = next(b for m, _, b in self.calls if m == "PUT")
        self.assertEqual([(r["name"], r["status"]) for r in body["releases"]], [("1.3", "completed")])
        self.assertIn("'1.1', '1.3'", body["releases"][0]["releaseNotes"][0]["text"])
        self.assertEqual(self.did()[-2:], ["POST /7:validate", "POST /7:commit"])

    def test_dry_run_commits_nothing(self):
        self.assertTrue(self.run_with([release("1.3", 30)], [], dry_run=True))
        self.assertNotIn("POST /7:commit", self.did())
        self.assertEqual(self.did()[-1], "DELETE /7")

    def test_never_goes_back(self):
        for closed in (30, 31):
            self.assertFalse(self.run_with([release("1.3", 30)], [release("1.4", closed)]))
            self.assertFalse(any(d.startswith("PUT") for d in self.did()))
        self.assertFalse(self.run_with([release("1.3", 30, "draft")], []))

    def test_a_refusal_deletes_the_edit(self):
        with self.assertRaises(RuntimeError):
            self.run_with([release("1.3", 30)], [], refuse=":validate")
        self.assertEqual(self.did()[-1], "DELETE /7")

    def test_only_closed_tracks(self):
        with self.assertRaises(RuntimeError):
            play.promote("viewer", "app", "production", None, None, False)


if __name__ == "__main__":
    unittest.main(buffer=True)
