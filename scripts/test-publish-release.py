"""Offline release publisher tests; checksums are real, GitHub CLI is a stub."""
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile
import unittest


class PublishReleaseTest(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory(prefix="release-publish-test-")
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        self.directory = self.root / "signed catalog"
        self.directory.mkdir()
        self.commit = "a" * 40
        self.assets = ["index.json", "first-1.ppp", "second-7.ppp", "SOURCE_COMMIT", "SDK.sha256", "SDK_COMMIT"]
        for name in self.assets:
            (self.directory / name).write_text(self.commit + "\n" if name == "SOURCE_COMMIT" else name + "\n")
        self.checksum()
        self.log = self.root / "gh-calls.jsonl"
        executable = self.root / "gh"
        executable.write_text('''#!/usr/bin/env python3
import json
import os
import sys
with open(os.environ["PUBLISH_TEST_LOG"], "a") as log:
    log.write(json.dumps(sys.argv[1:]) + "\\n")
if sys.argv[1] == "api":
    if os.environ.get("PUBLISH_TEST_FAIL_API") == "1":
        sys.exit(8)
    print(os.environ.get("PUBLISH_TEST_TAG_STATUS", "identical"))
elif sys.argv[1:3] == ["release", "create"]:
    if os.environ.get("PUBLISH_TEST_EXISTING_RELEASE") == "1":
        sys.exit("a release with the same tag name already exists")
    if os.environ.get("PUBLISH_TEST_FAIL_UPLOAD") == "1":
        sys.exit(9)
else:
    sys.exit("unexpected GitHub command")
''')
        executable.chmod(0o755)

    def checksum(self):
        (self.directory / "SHA256SUMS").write_text("".join(
            hashlib.sha256((self.directory / name).read_bytes()).hexdigest() + "  " + name + "\n"
            for name in self.assets
        ))

    def publish(self, tag="v0.1.0", **environment):
        env = dict(os.environ, GH_REPO="owner/plugins", PUBLISH_TEST_LOG=str(self.log), **environment)
        env["PATH"] = str(self.root) + os.pathsep + env["PATH"]
        return subprocess.run(
            ["bash", str(Path(__file__).with_name("publish-release.sh")), tag, str(self.directory), self.commit],
            env=env, text=True, capture_output=True,
        )

    def calls(self):
        return [json.loads(line) for line in self.log.read_text().splitlines()] if self.log.exists() else []

    def test_publishes_all_exact_artifacts_as_latest(self):
        before = {file.name: file.read_bytes() for file in self.directory.iterdir()}
        result = self.publish()
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        comparison, creation = self.calls()
        self.assertEqual(["api", f"repos/owner/plugins/compare/{self.commit}...v0.1.0", "--jq", ".status"], comparison)
        self.assertEqual(["release", "create", "v0.1.0"], creation[:3])
        self.assertIn("--verify-tag", creation)
        self.assertIn("--latest", creation)
        self.assertEqual(self.commit, creation[creation.index("--target") + 1])
        self.assertNotIn("--draft", creation)
        self.assertNotIn("--clobber", creation)
        self.assertEqual(
            {str(self.directory / name) for name in self.assets + ["SHA256SUMS"]},
            {arg for arg in creation if arg.startswith(str(self.directory))},
        )
        self.assertEqual(before, {file.name: file.read_bytes() for file in self.directory.iterdir()})

    def test_tampered_bytes_are_rejected_before_any_github_request(self):
        (self.directory / "first-1.ppp").write_bytes(b"tampered")
        self.assertNotEqual(0, self.publish().returncode)
        self.assertEqual([], self.calls())

    def test_wrong_artifact_source_is_rejected_before_any_github_request(self):
        (self.directory / "SOURCE_COMMIT").write_text("b" * 40 + "\n")
        self.checksum()
        self.assertNotEqual(0, self.publish().returncode)
        self.assertEqual([], self.calls())

    def test_invalid_tag_is_rejected_before_any_github_request(self):
        self.assertNotEqual(0, self.publish(tag="--repo=other/project").returncode)
        self.assertEqual([], self.calls())

    def test_moved_tag_prevents_release_creation(self):
        self.assertNotEqual(0, self.publish(PUBLISH_TEST_TAG_STATUS="ahead").returncode)
        self.assertEqual(1, len(self.calls()))

    def test_api_failure_prevents_release_creation(self):
        self.assertEqual(8, self.publish(PUBLISH_TEST_FAIL_API="1").returncode)
        self.assertEqual(1, len(self.calls()))

    def test_existing_release_failure_is_not_bypassed_with_edit_or_clobber(self):
        self.assertNotEqual(0, self.publish(PUBLISH_TEST_EXISTING_RELEASE="1").returncode)
        self.assertEqual(["api", "release"], [call[0] for call in self.calls()])
        self.assertEqual("create", self.calls()[1][1])

    def test_failed_upload_is_propagated_without_a_followup_publish(self):
        self.assertEqual(9, self.publish(PUBLISH_TEST_FAIL_UPLOAD="1").returncode)
        self.assertEqual(2, len(self.calls()))


if __name__ == "__main__":
    unittest.main()
