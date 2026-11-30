"""Offline SDK export guard tests; Git is real, the upstream Gradle build is a stub."""
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest


class ExportSdkTest(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory(prefix="sdk-export-test-")
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name) / "plugin repo"
        self.source = Path(self.temporary.name) / "upstream repo"
        (self.root / "scripts").mkdir(parents=True)
        (self.root / ".sdk").mkdir()
        self.source.mkdir()
        shutil.copyfile(Path(__file__).with_name("export-sdk.sh"), self.root / "scripts/export-sdk.sh")
        self.sdk = self.root / ".sdk/wizestream-plugin-api.jar"
        self.sdk.write_bytes(b"previous SDK")
        self.payload = b"fixture SDK\n"
        (self.root / "SDK.sha256").write_text(hashlib.sha256(self.payload).hexdigest() + "  .sdk/wizestream-plugin-api.jar\n")
        (self.source / ".gitignore").write_text("**/build/\n")
        (self.source / "tracked.txt").write_text("clean\n")
        wrapper = self.source / "gradlew"
        wrapper.write_text('''#!/usr/bin/env bash
set -euo pipefail
[[ "$*" == *"-DskipFormatKtlint"* && "$*" == *":app:pluginSdkJar"* ]]
[[ ${SDK_EXPORT_TEST_FAIL:-0} != 1 ]] || exit 7
cd "$(dirname "$0")"
mkdir -p app/build/outputs/plugin-sdk
printf 'fixture SDK\\n' > app/build/outputs/plugin-sdk/wizestream-plugin-api.jar
if [[ ${SDK_EXPORT_TEST_MUTATE:-0} == 1 ]]; then printf 'changed\\n' > tracked.txt; fi
''')
        wrapper.chmod(0o755)
        self.git("init", "-q")
        self.git("config", "core.hooksPath", "/dev/null")
        self.git("add", ".")
        self.git("-c", "user.name=SDK test", "-c", "user.email=sdk@example.invalid", "-c", "commit.gpgsign=false", "commit", "-qm", "fixture")
        commit = self.git("rev-parse", "HEAD").stdout.strip()
        (self.root / "SDK_COMMIT").write_text(commit + "\n")

    def git(self, *args):
        return subprocess.run(["git", "-C", str(self.source), *args], check=True, text=True, capture_output=True)

    def export(self, **environment):
        env = dict(os.environ, WIZESTREAM_DIR=str(self.source), **environment)
        return subprocess.run(["bash", "scripts/export-sdk.sh"], cwd=self.root, env=env, text=True, capture_output=True)

    def rejected(self, **environment):
        result = self.export(**environment)
        self.assertNotEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertEqual(b"previous SDK", self.sdk.read_bytes())
        self.assertEqual([], list((self.root / ".sdk").glob(".plugin-api.*")))
        return result

    def test_clean_pinned_export_installs_verified_bytes(self):
        result = self.export()
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertEqual(self.payload, self.sdk.read_bytes())
        self.assertEqual([], list((self.root / ".sdk").glob(".plugin-api.*")))

    def test_wrong_commit_is_rejected_before_build(self):
        (self.root / "SDK_COMMIT").write_text("0" * 40 + "\n")
        self.rejected()
        self.assertFalse((self.source / "app/build").exists())

    def test_dirty_tracked_source_is_rejected(self):
        (self.source / "tracked.txt").write_text("dirty\n")
        self.rejected()

    def test_untracked_source_is_rejected(self):
        (self.source / "extra.gradle.kts").write_text("// untracked\n")
        self.rejected()

    def test_checksum_failure_preserves_previous_sdk(self):
        (self.root / "SDK.sha256").write_text("0" * 64 + "  .sdk/wizestream-plugin-api.jar\n")
        self.rejected()

    def test_build_failure_preserves_previous_sdk(self):
        self.assertEqual(7, self.rejected(SDK_EXPORT_TEST_FAIL="1").returncode)

    def test_build_that_modifies_upstream_source_is_rejected(self):
        self.rejected(SDK_EXPORT_TEST_MUTATE="1")


if __name__ == "__main__":
    unittest.main()
