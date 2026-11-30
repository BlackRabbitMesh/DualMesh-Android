"""Static regressions for the manifest-pinned TEST signer and operator setup tooling."""
import json
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parent.parent
MANIFEST = ROOT / "tools" / "comparison_manifest.json"
WORKFLOW = ROOT / ".github" / "workflows" / "side-by-side.yml"
SETUP = ROOT / "tools" / "setup-test-signing-chromebook.sh"
BOOTSTRAP = ROOT / ".github" / "bootstrap_emulator.sh"
RECOVERY = ROOT / "SIGNING-RECOVERY.md"
BOOTSTRAP_NOTES = ROOT / "DEVELOPMENT-TEST-BOOTSTRAP.md"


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

    def test_publish_is_development_only_and_never_replaces_a_release(self):
        workflow = WORKFLOW.read_text(encoding="utf8")
        self.assertIn("concurrency:", workflow)
        self.assertIn("if: github.repository == 'BlackRabbitMesh/DualMesh-Android'", workflow)
        self.assertIn("if: github.ref == 'refs/heads/dualmesh-hub-development'", workflow)
        self.assertNotIn("\n  push:", workflow)
        self.assertIn(".head_sha == $sha and .head_branch == $branch", workflow)
        self.assertIn('.conclusion == "success"', workflow)
        self.assertIn("persist-credentials: false", workflow)
        self.assertNotIn("--clobber", workflow)
        self.assertNotIn("tag=dualmesh-hub-test-comparison-2", workflow)
        self.assertIn("Never upload, edit, retarget or clobber an existing release", workflow)

    def test_workflow_reads_digest_from_manifest_and_fails_closed(self):
        workflow = WORKFLOW.read_text(encoding="utf8")
        self.assertIn(".expected_test_signer_digest", workflow)
        self.assertIn('echo "EXPECTED_CERT=$expected" >> "$GITHUB_ENV"', workflow)
        self.assertIn('grep -Fx "Signer #1 certificate SHA-256 digest: $EXPECTED_CERT"', workflow)
        self.assertIn("secrets.DUALMESH_TEST_SIGNING_STORE", workflow)
        self.assertIn("secrets.DUALMESH_TEST_SIGNING_PASSWORD", workflow)
        self.assertNotIn("secrets.DUALMESH_SIGNING_STORE", workflow)
        self.assertNotIn("secrets.DUALMESH_SIGNING_PASSWORD", workflow)
        self.assertIn('DUALMESH_STORE_PATH: \'\'', workflow)
        self.assertIn('DUALMESH_SIGNING_PASSWORD: \'\'', workflow)
        self.assertIn("DUALMESH_TEST_SIGNING_STORE is not configured", workflow)
        self.assertIn("DUALMESH_TEST_SIGNING_PASSWORD is not configured", workflow)
        self.assertNotIn("SIGNING_PASSWORD=changeit", workflow)
        self.assertNotIn("openssl cms -decrypt", workflow)

    def test_signing_verification_uses_pipefail_and_exactly_one_signer(self):
        workflow = WORKFLOW.read_text(encoding="utf8")
        signing_step = workflow.split("      - name: Sign with the dedicated test certificate", 1)[1]
        signing_step = signing_step.split("      - name:", 1)[0]
        self.assertIn("set -euo pipefail", signing_step)
        self.assertIn("grep -c '^Signer #1 certificate SHA-256 digest:' dist/signing.txt", signing_step)
        self.assertIn('== "1"', signing_step)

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

    def test_chromebook_script_uses_pinned_fingerprint_and_scoped_password(self):
        script = SETUP.read_text(encoding="utf8")
        self.assertIn("update_manifest=1", script)
        self.assertIn("^[0-9A-Fa-f]{40}$", script)
        self.assertIn('GPG key $recipient does not match the resolved recipient', script)
        self.assertIn('--recipient "$encryption_recipient"', script)
        self.assertIn('index(tolower($12), "e") > 0', script)
        self.assertNotIn('--recipient "0x$recipient!"', script)
        self.assertNotIn("--trust-model always", script)
        self.assertIn("-storepass:file \"$work/password.txt\"", script)
        self.assertIn("-keypass:file \"$work/password.txt\"", script)
        self.assertNotIn("export DUALMESH_P12_PASS", script)
        self.assertIn("Refusing to overwrite an existing backup", script)
        self.assertIn("os.replace(tmp_name, path)", script)
        self.assertIn('GH_HOST=github.com', script)
        self.assertIn("dualmesh-hub-development checkout", script)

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

    def test_documentation_requires_a_new_tag_after_bootstrap(self):
        for path in (RECOVERY, BOOTSTRAP_NOTES):
            text = path.read_text(encoding="utf8")
            self.assertIn("dualmesh-hub-development-test-rotated-1", text)


if __name__ == "__main__":
    unittest.main()
