"""Static regressions for the manifest-pinned TEST signer and operator setup tooling."""
import json
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parent.parent
MANIFEST = ROOT / "tools" / "comparison_manifest.json"
WORKFLOW = ROOT / ".github" / "workflows" / "side-by-side.yml"
SETUP = ROOT / "tools" / "setup-test-signing-chromebook.sh"
BOOTSTRAP = ROOT / ".github" / "bootstrap_emulator.sh"


class SigningPolicyTest(unittest.TestCase):
    def test_manifest_pins_expected_signer_and_bootstrap_mode(self):
        manifest = json.loads(MANIFEST.read_text(encoding="utf8"))
        self.assertRegex(manifest["expected_test_signer_digest"], r"^[0-9a-f]{64}$")
        self.assertIsInstance(manifest["test_signer_bootstrap"], bool)
        self.assertRegex(manifest["development_test_release_tag"], r"^dualmesh-hub-[a-z0-9-]+$")

    def test_rotated_release_preserves_the_published_prerelease(self):
        workflow = WORKFLOW.read_text(encoding="utf8")
        self.assertIn(".development_test_release_tag", workflow)
        self.assertIn("bump development_test_release_tag instead of replacing it", workflow)
        self.assertIn("dualmesh-hub-development-test-rotated", SETUP.read_text(encoding="utf8"))

    def test_workflow_reads_digest_from_manifest_and_fails_closed(self):
        workflow = WORKFLOW.read_text(encoding="utf8")
        self.assertIn(".expected_test_signer_digest", workflow)
        self.assertIn('echo "EXPECTED_CERT=$expected" >> "$GITHUB_ENV"', workflow)
        self.assertIn('grep -Fx "Signer #1 certificate SHA-256 digest: $EXPECTED_CERT"', workflow)
        self.assertIn("secrets.DUALMESH_TEST_SIGNING_STORE", workflow)
        self.assertIn("secrets.DUALMESH_TEST_SIGNING_PASSWORD", workflow)
        self.assertNotIn("secrets.DUALMESH_SIGNING_STORE", workflow)
        self.assertNotIn("secrets.DUALMESH_SIGNING_PASSWORD", workflow)

    def test_chromebook_script_only_configures_test_secrets(self):
        script = SETUP.read_text(encoding="utf8")
        self.assertTrue(SETUP.stat().st_mode & 0o111, "operator script must be executable")
        self.assertIn("umask 077", script)
        self.assertIn("dualmesh-test", script)
        self.assertIn("base64 -w0 \"$work/signer.p12\" | gh secret set DUALMESH_TEST_SIGNING_STORE", script)
        self.assertIn("cat \"$work/password.txt\" | gh secret set DUALMESH_TEST_SIGNING_PASSWORD", script)
        self.assertNotIn("DUALMESH_SIGNING_STORE", script)
        self.assertNotIn("DUALMESH_SIGNING_PASSWORD", script)
        self.assertNotIn("--body", script)
        self.assertIn("--encrypt", script)
        self.assertIn("--decrypt", script)
        self.assertIn("Backup directory must be outside the Git checkout", script)

    def test_bootstrap_script_checks_clean_install_without_old_signer(self):
        script = BOOTSTRAP.read_text(encoding="utf8")
        self.assertTrue(BOOTSTRAP.stat().st_mode & 0o111, "bootstrap script must be executable")
        self.assertIn(".github/check_side_by_side.py", script)
        self.assertNotIn("baseline.apk", script)
        self.assertIn("Signer rotation bootstrap", script)

    def test_workflow_rejects_bootstrap_with_the_historical_signer(self):
        workflow = WORKFLOW.read_text(encoding="utf8")
        self.assertIn("Bootstrap mode requires a new expected_test_signer_digest", workflow)
        self.assertIn("95bc82be944720f06b1f8970f6fb1ae49a7806808b122f2ce402b0425fb919f2", workflow)


if __name__ == "__main__":
    unittest.main()
