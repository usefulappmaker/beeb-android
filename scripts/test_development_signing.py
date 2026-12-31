# SPDX-License-Identifier: GPL-3.0-or-later
"""Exercise setup safeguards without real keys, credentials or GitHub calls."""

from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import setup_development_signing as setup


class SigningSetupTest(unittest.TestCase):
    def setUp(self):
        self.repo = "owner/beeb"
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.store = Path(self.directory.name) / "key"
        self.password = self.store.with_name("password")
        self.store.write_bytes(b"fixture")
        self.password.write_bytes(b"private-test-value")
        self.fingerprint = "a" * 64
        self.user = {"type": "User", "id": 123, "login": "owner"}
        self.reviewers = [{"type": "User", "reviewer": self.user}]
        self.existing = False
        self.pinned = self.fingerprint
        self.confirm = self.repo
        self.writes = []

    def api(self, path, body=None):
        if body is not None:
            self.writes.append(body)
            return {}
        if path == "user":
            return self.user
        if path == "repos/" + self.repo:
            return {"full_name": self.repo, "permissions": {"admin": True}}
        if "/contents/" in path:
            return {"sha": "b" * 40}
        if "/actions/variables" in path:
            return {"variables": [{"name": "BEEB_ALLOWED_ACTOR_IDS", "value": '["123"]'}]}
        if "/environments?" in path:
            return {"environments": [{"name": setup.ENVIRONMENT}] if self.existing else []}
        if "/variables?" in path:
            return {"variables": [{"name": setup.CERT, "value": self.pinned}]}
        if path.endswith("/" + setup.ENVIRONMENT):
            return {"protection_rules": [{"type": "required_reviewers", "reviewers": self.reviewers}]}
        self.fail(path)

    def configure(self):
        with (patch.object(setup, "api", self.api),
              patch.object(setup, "gh") as cli,
              patch.object(setup.shutil, "which", return_value="gh"),
              patch.object(setup, "git", side_effect=lambda *args: "" if args[0] == "status" else "b" * 40),
              patch("builtins.input", return_value=self.confirm),
              patch("builtins.print")):
            self.cli = cli
            setup.remote_setup(self.repo, self.store, self.password, self.fingerprint)

    def test_environment_secrets_only_and_enable_last(self):
        self.configure()
        self.assertEqual(self.writes[0]["reviewers"], [{"type": "User", "id": 123}])
        calls = self.cli.call_args_list
        self.assertEqual(calls[-1].args[:3], ("variable", "set", setup.FLAG))
        self.assertEqual(calls[-1].kwargs["data"], b"true")
        secrets = [call for call in calls if call.args[0] == "secret"]
        self.assertEqual(len(secrets), 4)
        for call in secrets:
            self.assertEqual(call.args[-2:], ("--env", setup.ENVIRONMENT))
            self.assertIn("github.com/" + self.repo, call.args)
            self.assertNotIn(self.password.read_text(), call.args)

    def test_declining_makes_no_writes(self):
        self.confirm = ""
        with self.assertRaises(SystemExit):
            self.configure()
        self.assertFalse(self.writes)
        self.cli.assert_not_called()

    def test_missing_reviewer_stops_before_upload(self):
        self.reviewers.clear()
        with self.assertRaises(SystemExit):
            self.configure()
        self.cli.assert_not_called()

    def test_existing_pin_cannot_be_replaced(self):
        self.existing = True
        self.pinned = "c" * 64
        with self.assertRaises(SystemExit):
            self.configure()
        self.cli.assert_not_called()

    def test_push_remote_validation(self):
        for url in ("git@github.com:Owner/Beeb.git", "https://github.com/owner/beeb"):
            with patch.object(setup, "git", return_value=url):
                self.assertEqual(setup.repository("origin"), self.repo)
        with patch.object(setup, "git", return_value="https://github.com.example/owner/beeb"):
            with self.assertRaises(SystemExit):
                setup.repository("origin")


if __name__ == "__main__":
    unittest.main()
