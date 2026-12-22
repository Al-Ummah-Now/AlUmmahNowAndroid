#!/usr/bin/env python3
"""Tests release-notes.py and play-promote.py without GitHub or Play (CI static checks)."""
import importlib.util
import pathlib
import unittest

HERE = pathlib.Path(__file__).resolve().parent


def load(name):
    spec = importlib.util.spec_from_file_location(name.replace("-", "_"), HERE / f"{name}.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


notes, play = load("release-notes"), load("play-promote")
AR = "صار التشغيل أسرع."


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

    def test_which_app(self):
        modules = {"viewer-mobile", "player"}
        self.assertTrue(notes.concerns(pull(), "viewer", modules))
        self.assertFalse(notes.concerns(pull(files=("feature-studio/src/main/A.kt",)), "viewer", modules))
        self.assertFalse(notes.concerns(pull(files=("player/src/test/A.kt",)), "viewer", modules))
        self.assertFalse(notes.concerns(pull(title="fix(studio): x"), "viewer", modules))
        self.assertTrue(notes.concerns(pull(title="fix(studio): x", extra="Release note apps: viewer, tv"), "viewer", modules))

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
