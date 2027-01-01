#!/usr/bin/env python3
"""Tests scripts/play_production_version.py, with Google's servers stubbed and a throwaway key.

Standard library and `openssl` only. Run it directly: python3 scripts/play_production_version_test.py
"""

import contextlib
import io
import json
import os
import subprocess
import unittest
import urllib.error
import urllib.parse
from unittest import mock

import play_production_version as play

KEY = subprocess.run(
    ["openssl", "genpkey", "-algorithm", "RSA", "-pkeyopt", "rsa_keygen_bits:2048"], capture_output=True, check=True
).stdout.decode()
ACCOUNT = {"client_email": "ci@example.com", "token_uri": "https://oauth2.example.com/token", "private_key": KEY}


def release(state, *versions):
    return {
        "releaseLifecycleState": f"RELEASE_LIFECYCLE_STATE_{state}",
        "activeArtifacts": [{"versionCode": version} for version in versions],
    }


class ProductionVersion(unittest.TestCase):
    def test_takes_the_newest_published_version(self):
        answer = {"releases": [release("PUBLISHED", 1990), release("PUBLISHED", 2015)]}
        self.assertEqual(play.production_version(answer), 2015)

    def test_ignores_versions_users_cannot_get_yet(self):
        states = ("DRAFT", "NOT_SENT_FOR_REVIEW", "IN_REVIEW", "APPROVED_NOT_PUBLISHED", "NOT_APPROVED", "QUEUED")
        for state in states:
            answer = {"releases": [release(state, 2056), release("PUBLISHED", 2015)]}
            self.assertEqual(play.production_version(answer), 2015, state)

    def test_has_none_before_the_first_production_release(self):
        self.assertIsNone(play.production_version({}))
        self.assertIsNone(play.production_version({"releases": [release("DRAFT")]}))


class Main(unittest.TestCase):
    def run_main(self, releases, account=json.dumps(ACCOUNT)):
        self.requests = []

        def urlopen(request, timeout):
            self.requests.append(request)
            if request.full_url == ACCOUNT["token_uri"]:
                return io.BytesIO(b'{"access_token": "TOKEN"}')
            if isinstance(releases, Exception):
                raise releases
            return io.BytesIO(json.dumps(releases).encode())

        output = io.StringIO()
        with (
            mock.patch.dict(os.environ, {"PLAY_SERVICE_ACCOUNT_JSON": account}),
            mock.patch("urllib.request.urlopen", urlopen),
            contextlib.redirect_stdout(output),
            contextlib.redirect_stderr(io.StringIO()),
        ):
            play.main()
        return output.getvalue()

    def test_reads_the_production_track_and_changes_nothing(self):
        self.assertEqual(self.run_main({"releases": [release("PUBLISHED", 2015)]}), "2015\n")
        token, releases = self.requests
        claim = urllib.parse.parse_qs(token.data.decode())["assertion"][0]
        self.assertEqual(claim.count("."), 2)
        self.assertEqual(releases.get_method(), "GET")
        self.assertTrue(releases.full_url.endswith("/applications/app.clothescast/tracks/production/releases"))
        self.assertEqual(releases.get_header("Authorization"), "Bearer TOKEN")

    def test_prints_nothing_when_nothing_is_in_production(self):
        self.assertEqual(self.run_main({}), "")

    def test_fails_when_play_refuses(self):
        refusal = urllib.error.HTTPError(play.RELEASES, 403, "Forbidden", {}, io.BytesIO(b"No permission"))
        with self.assertRaises(SystemExit) as failure:
            self.run_main(refusal)
        self.assertIn("403: No permission", str(failure.exception))

    def test_fails_when_play_cannot_be_reached(self):
        with self.assertRaises(SystemExit) as failure:
            self.run_main(urllib.error.URLError("timed out"))
        self.assertIn("timed out", str(failure.exception))

    def test_fails_without_a_usable_key(self):
        with self.assertRaises(SystemExit):
            self.run_main({}, account="")
        with self.assertRaises(SystemExit) as failure:
            self.run_main({}, account=json.dumps({**ACCOUNT, "private_key": "not a key"}))
        self.assertNotIn("not a key", str(failure.exception))


if __name__ == "__main__":
    unittest.main()
