#!/usr/bin/env python3
"""Tests scripts/production_notes.py: the real script, a throwaway git repository and a stubbed `gh`.

Standard library only. Run it directly: python3 scripts/production_notes_test.py
"""

import contextlib
import io
import json
import os
import subprocess
import tempfile
import unittest
from datetime import datetime, timedelta, timezone
from pathlib import Path
from unittest import mock

import production_notes as notes

NOW = datetime(2026, 12, 31, 12, tzinfo=timezone.utc)
APP = ["app/src/main/Main.kt"]


def commits(*subjects, paths=APP):
    return [notes.Commit(subject, paths) for subject in subjects]


def build(version, days_ago):
    return notes.Build(version, NOW - timedelta(days=days_ago))


class DraftNotes(unittest.TestCase):
    def test_puts_fixes_first_and_the_newest_first_within_each_kind(self):
        draft = notes.draft_notes(commits("Add sync", "Fix old bug", "Show wind", "Fix new bug"))
        self.assertEqual(draft.bullets, ["Fix new bug", "Fix old bug", "Show wind", "Add sync"])
        self.assertEqual(draft.text, "• Fix new bug\n• Fix old bug\n• Show wind\n• Add sync")

    def test_leaves_out_what_users_would_not_notice(self):
        for prefix in ("ci", "docs", "internal", "test", "tests", "todo", "build", "refactor", "refactor(app)"):
            self.assertEqual(notes.draft_notes(commits(f"{prefix}: Tidy")).bullets, [], prefix)
        for path in ("docs/a.txt", "app/README.md", ".github/workflows/ci.yml", "functions/index.js"):
            self.assertEqual(notes.draft_notes(commits("Tidy", paths=[path])).bullets, [], path)
        self.assertEqual(notes.draft_notes(commits("Show wind", paths=["docs/a.txt", *APP])).bullets, ["Show wind"])

    def test_mentions_dependencies_only_when_nothing_else_changed(self):
        updates = commits("Update dependencies", "Bump okhttp from 5 to 6")
        self.assertEqual(notes.draft_notes(updates).bullets, [notes.LIBRARIES])
        draft = notes.draft_notes(updates + commits("Show wind"))
        self.assertEqual((draft.bullets, draft.left_out), (["Show wind"], []))

    def test_never_shows_a_status_from_a_title(self):
        self.assertEqual(notes.draft_notes(commits("Update dependencies — CHECKS FAILING")).bullets, [notes.LIBRARIES])
        self.assertEqual(notes.draft_notes(commits("Show wind — NEEDS HUMAN REVIEW")).bullets, ["Show wind"])
        self.assertEqual(notes.draft_notes(commits("Show wind in the UK")).bullets, ["Show wind in the UK"])

    def test_says_a_repeated_title_once(self):
        self.assertEqual(notes.draft_notes(commits("Show wind", "Show wind")).bullets, ["Show wind"])

    def test_leaves_out_a_change_and_its_revert(self):
        self.assertEqual(notes.draft_notes(commits("Show wind", "Add sync", 'Revert "Show wind"')).bullets, ["Add sync"])

    def test_keeps_the_revert_of_a_change_users_already_have(self):
        self.assertEqual(notes.draft_notes(commits('Revert "Show wind"')).bullets, ['Revert "Show wind"'])

    def test_lists_at_most_five_and_reports_the_rest(self):
        draft = notes.draft_notes(commits(*(f"Fix bug {n}" for n in range(7))))
        self.assertEqual(draft.bullets, [f"Fix bug {n}" for n in (6, 5, 4, 3, 2)])
        self.assertEqual(draft.left_out, ["Fix bug 1", "Fix bug 0"])

    def test_keeps_whole_bullets_within_500_characters(self):
        draft = notes.draft_notes(commits("Short", "é" * 300, "x" * 200, "y" * 180))
        # 180 + 200 + their bullets leave no room for 300, but there's room for the short one.
        self.assertEqual(draft.bullets, ["y" * 180, "x" * 200, "Short"])
        self.assertEqual(draft.left_out, ["é" * 300])
        exact = notes.draft_notes(commits("é" * 498))
        self.assertEqual(len(exact.text), 500)


class StandInBuild(unittest.TestCase):
    def test_is_the_newest_build_two_weeks_older(self):
        builds = [build(9, 1), build(8, 14), build(7, 15), build(3, 30)]
        self.assertEqual(notes.stand_in_build(builds, builds[0]).version, 7)

    def test_has_none_when_every_build_is_recent(self):
        builds = [build(9, 1), build(8, 2)]
        self.assertIsNone(notes.stand_in_build(builds, builds[0]))


class CodeBlock(unittest.TestCase):
    def test_a_title_cannot_close_the_block(self):
        self.assertEqual(notes.code_block("a ``` b"), "````text\na ``` b\n````")


class EndToEnd(unittest.TestCase):
    """`main` against a real repository, with GitHub's answers stubbed at the `gh` command."""

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.addCleanup(os.chdir, os.getcwd())
        os.chdir(folder.name)
        self.git("init", "-q")
        self.commit("Start", "app/a")
        self.git("tag", "v1")
        self.commit("Show wind", "app/b")
        self.commit("docs: Explain wind", "docs/b.md")
        self.commit("Fix wind, @someone", "app/c d")
        self.git("tag", "v4")
        self.releases = [build(4, 2), build(1, 20)]
        self.issues, self.comments = [], []
        environment = mock.patch.dict(os.environ, {"GITHUB_REPOSITORY": "owner/app"})
        environment.start()
        self.addCleanup(environment.stop)

    def git(self, *arguments):
        identity = ["-c", "user.name=Test", "-c", "user.email=test@example.com", "-c", "commit.gpgsign=false"]
        subprocess.run(["git", *identity, *arguments], check=True)

    def commit(self, subject, path):
        Path(path).parent.mkdir(exist_ok=True)
        Path(path).write_text(subject)
        self.git("add", "-A")
        self.git("commit", "-q", "-m", subject)

    def gh(self, *command, stdin=None):
        path = next(part for part in command if part.startswith("repos/"))
        if stdin is not None:
            sent = json.loads(stdin)
            if "/issues/comments/" in path:
                self.assertIn("PATCH", command)
                next(c for c in self.comments if path.endswith(f"/{c['id']}"))["body"] = sent["body"]
                return ""
            if path.endswith("/comments"):
                self.comments.append({"id": 100 + len(self.comments), "body": sent["body"], "login": notes.BOT})
                return ""
            self.issues.append({"number": 5, "title": sent["title"], "login": notes.BOT})
            return "5\n"
        if "/releases" in path:
            items = [
                {"tag_name": f"v{b.version}", "published_at": b.published.strftime("%Y-%m-%dT%H:%M:%SZ")}
                for b in self.releases
            ] + [{"tag_name": "nightly", "published_at": "2026-01-01T00:00:00Z"}]
        else:
            items = self.comments if "/comments" in path else self.issues
        return "".join(json.dumps(item) + "\n" for item in items)

    def run_script(self, *arguments):
        real = notes.run
        fake = lambda *command, stdin=None: (self.gh if command[0] == "gh" else real)(*command, stdin=stdin)
        output = io.StringIO()
        with mock.patch.object(notes, "run", fake), contextlib.redirect_stdout(output):
            notes.main(list(arguments), NOW)
        return output.getvalue()

    def test_posts_the_draft_once_per_version(self):
        self.run_script("post")
        self.assertIn("already has a draft", self.run_script("post"))
        self.assertEqual((len(self.issues), len(self.comments)), (1, 1))
        body = self.comments[0]["body"]
        self.assertIn("```text\n• Fix wind, @someone\n• Show wind\n```", body)
        self.assertIn("since version 1, standing in for a production version", body)
        self.assertNotIn("Explain wind", body)

    def test_corrects_a_draft_that_started_from_the_wrong_version(self):
        self.commit("Add sync", "app/d")
        self.git("tag", "v6")
        self.releases.insert(0, build(6, 2))
        self.run_script("post")
        self.assertIn("since version 1", self.comments[0]["body"])
        self.assertIn("Corrected", self.run_script("post", "--production", "4"))
        self.assertEqual(len(self.comments), 1)
        self.assertIn("since production version 4", self.comments[0]["body"])
        self.assertNotIn("Show wind", self.comments[0]["body"])
        self.assertIn("already has a draft", self.run_script("post", "--production", "4"))

    def test_a_longer_version_number_is_a_different_draft(self):
        self.comments.append({"id": 1, "body": "<!-- production-notes v40 since v1 -->", "login": notes.BOT})
        self.issues.append({"number": 5, "title": notes.ISSUE_TITLE, "login": notes.BOT})
        self.run_script("post")
        self.assertEqual(len(self.comments), 2)

    def test_ignores_someone_elses_issue_with_the_same_title(self):
        self.issues.append({"number": 3, "title": notes.ISSUE_TITLE, "login": "stranger"})
        self.run_script("post")
        self.assertEqual(len(self.issues), 2)

    def test_waits_for_a_day_with_no_newer_build(self):
        self.releases[0] = build(4, 0.9)
        self.assertIn("waiting", self.run_script("post"))
        self.assertEqual(self.comments, [])
        self.run_script("post", "--now")
        self.assertEqual(len(self.comments), 1)

    def test_printing_posts_nothing(self):
        self.assertIn("• Show wind", self.run_script("print", "--production", "1"))
        self.assertEqual((self.issues, self.comments), ([], []))

    def test_says_when_there_is_nothing_to_draft(self):
        self.assertIn("already on version 4", self.run_script("post", "--production", "4"))
        self.releases = []
        self.assertIn("No build", self.run_script("post"))
        self.assertEqual(self.comments, [])

    def test_fails_on_an_unknown_version(self):
        with self.assertRaises(SystemExit) as failure:
            self.run_script("print", "--production", "3")
        self.assertIn("version 3", str(failure.exception))

    def test_a_failed_command_stops_the_run(self):
        with self.assertRaises(SystemExit) as failure:
            notes.run("git", "rev-parse", "--verify", "no-such-ref")
        self.assertIn("git rev-parse --verify failed", str(failure.exception))


if __name__ == "__main__":
    unittest.main()
