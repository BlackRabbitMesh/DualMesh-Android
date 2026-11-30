# DualMesh HUB TEST signer bootstrap

This is a one-time development TEST build signed with the replacement certificate recorded in `tools/comparison_manifest.json`. Verify the digest shown in `signing.txt` before installing.

APK download: `https://github.com/BlackRabbitMesh/DualMesh-Android/releases/download/dualmesh-hub-development-test-rotated/DualMesh-HUB-TEST.apk`. This is a new prerelease; the older `dualmesh-hub-development-test` release is left untouched.

**This APK cannot be installed over the previous TEST application.** Android treats a different signer as a different app. The previous TEST app's local pairing, history, SSH profiles and settings cannot be migrated automatically. Do not uninstall or reinstall anything on a physical device until the operator has approved the data loss and made a separate backup of anything needed.

Production `com.dualmesh.hub` is unaffected and remains installed separately. See `TEST-DATA-MIGRATION.md` for the operator's pre-install decision and checklist.

The automated bootstrap run verified:

- package `com.dualmesh.hub.test` and label `DualMesh HUB TEST`;
- the new TEST signer digest pinned in `tools/comparison_manifest.json`;
- clean installation alongside production;
- one-time pairing and authenticated sync against the isolated HTTPS Pi fixture;
- required DualMesh screens and pinned KiekR entry evidence.

Emulator messages, telemetry and GPS are synthetic. This is not proof of RF, USB, field GPS, live SSH, or real Pi behavior.

Published APK SHA-256: `9f9aefa928b2c51eed6dc03dfc24e40e5c471938187db0b316f0fcb6b91cee6c`, matching `SHA256SUMS`. `signing.txt` and the APK signing block both report certificate digest `93bcb68dce762d0fd7278b3f0f9ec45cfd9ac25d3e9b217aab9dc01b05506086`.

After the operator confirms the physical clean install and re-pairing, set `test_signer_bootstrap` to `false` and `development_baseline_test_release` to `dualmesh-hub-development-test-rotated` so subsequent builds resume normal in-place upgrade testing with the new signer. Bump `development_test_release_tag` to `dualmesh-hub-development-test-rotated-1`; the workflow creates a new release only and never replaces assets or notes.
