# HUB TEST signing recovery assessment

Assessment date: 2026-11-29 UTC. No private key material or credential value is reproduced here.

## What was checked

- All `Publish DualMesh HUB TEST` workflow runs. The three successful runs were `46313771986`, `46315438950` and `46317863253`.
- The job logs of those successful runs. Each used an empty `SIGNING_STORE` secret and decrypted an encrypted handoff on the runner with an ephemeral certificate. None of them used a stored signing secret directly.
- The GitHub Actions artifacts of all four handoff runs, including the failed run `46317074137`. Every artifact contains only `dualmesh-test-handoff.pem`, the public certificate. No artifact contains `handoff.key` or `signer.p12`.
- The encrypted handoffs in `.github/signing-handoff/`. Each `.cms` recipient matches one of those published runner certificates by issuer and serial number, but the matching `handoff.key` files existed only on the ephemeral runners.
- The repository and all Git history for signing files. Only `.github/signing-handoff/*.cms` encrypted blobs have ever been committed; no PKCS#12, JKS or private key file was committed.
- The successful job logs for private-key material. They show the `openssl req` and `openssl cms -decrypt` commands but never print the private key, the decrypted PKCS#12, or the password.
- Repository Actions secrets: the list is empty. Organization-level secrets are not available through this repository's API.
- Local filesystem locations available on this workstation: no HUB TEST PKCS#12 or keystore was found.

## Conclusion

The original TEST signing key cannot be recovered from the current repository, published APK, workflow logs or CI artifacts. The workflow deliberately kept the handoff private key only on the ephemeral runner and uploaded only its public certificate. The committed `.cms` files are encrypted to runner keys that were never published. An APK's certificate can be verified but its private key cannot be extracted.

No replacement key was generated on the development workstation, no production signing configuration was changed, and no private key or credential was exposed. The operator has since approved a replacement TEST key; the prepared procedure below runs only on an operator-controlled Chromebook.

## Recovery options

1. **Restore the original `signer.p12` from an operator backup** (password manager, encrypted external drive, or the machine that originally supplied the handoffs). Verify its signer digest against `95bc82be944720f06b1f8970f6fb1ae49a7806808b122f2ce402b0425fb919f2` before use.
2. **Configure repository Actions secrets** `DUALMESH_TEST_SIGNING_STORE` (base64 PKCS#12) and `DUALMESH_TEST_SIGNING_PASSWORD`. This is the cleanest path when the key is available. Re-run the publish workflow afterwards.
3. **Use the existing encrypted handoff procedure** for a new runner: download `dualmesh-test-handoff.pem` from that run's artifact, encrypt the original `signer.p12` with `openssl cms -encrypt -binary -outform DER -aes256`, commit only the resulting `.cms` to `.github/signing-handoff/` on `dualmesh-hub-development`, and push. The workflow decrypts it with the runner's private key and fails closed if the digest does not match.
4. **Rotate the TEST key with explicit operator approval** using the Chromebook procedure below. This is now approved, but it is not a silent substitute: Android treats the replacement certificate as a different app and the existing TEST installation's local data cannot be preserved automatically.

Only options 1, 2 or 3 can produce a TEST APK that upgrades the existing installation without uninstalling. Option 4 has been replaced by the controlled option 5 below.

## Approved replacement-key procedure

1. On an operator-controlled Chromebook Linux container, run:

   ```sh
   tools/setup-test-signing-chromebook.sh \
     --backup-dir "$HOME/DualMesh-key-backup" \
     --gpg-recipient <YOUR-VERIFIED-40-HEX-FINGERPRINT>
   ```

   Generate a GPG key there first if needed. The script requires a clean `dualmesh-hub-development` checkout, pins the backup to the exact 40-hex fingerprint, creates an RSA-3072 PKCS#12 store with alias `dualmesh-test`, stores only a public certificate digest in the manifest, encrypts the store **and** its randomly generated password to that key, verifies that the backup decrypts, and sets only `DUALMESH_TEST_SIGNING_STORE` and `DUALMESH_TEST_SIGNING_PASSWORD`. It never prints the password or private key and never touches the production secrets. The manifest update is the default; `--no-update-manifest` exists only for recovery.

2. Commit and push the manifest change. `expected_test_signer_digest` is public verification data and must be reviewed like any other source change. `test_signer_bootstrap` must be `true` only for the rotation release. The script also sets `development_test_release_tag` to `dualmesh-hub-development-test-rotated` so the existing prerelease is preserved.

3. `Publish DualMesh HUB TEST` fails closed unless the built APK matches that digest. In bootstrap mode it skips the impossible old-signer in-place upgrade, verifies clean installation, pairing, production coexistence and required screens on the emulator, and publishes release notes warning the operator that a clean install is required. The development branch creates the new tag only; it refuses to replace an already published release.

4. After that release is verified, set `test_signer_bootstrap` to `false` and `development_baseline_test_release` to `dualmesh-hub-development-test-rotated` in `tools/comparison_manifest.json`. Bump `development_test_release_tag` to `dualmesh-hub-development-test-rotated-1` before the next publish; the workflow creates releases only and never replaces assets or notes. The next publish resumes normal in-place upgrade testing against the new baseline. Preserve the historical digest above only as provenance; it is no longer the expected signer.

## Existing TEST application data

`tools/inspect_apk_signing.py` was run against the published `dualmesh-hub-test-comparison-2` APK. It reported v2 and v3 signatures, v3 signer range SDK 24..2147483647, no v3.1 block, and no `proof-of-rotation` or `rotation-min-sdk` attribute. The signer digest is the historical value above. Without the original private key, no proof-of-rotation lineage can be created for a replacement key.

The app manifest sets `android:allowBackup="false"`. Pairing secrets are held in Android Keystore-backed preferences, and chat history is in app-private SQLite storage. The app's JSON export actions cover Pi presets and packet captures, not local pairing or app history. Therefore an existing TEST installation cannot be upgraded in place to a new signer and its local data cannot be moved automatically. The operator must approve any uninstall, re-pair after a clean install, and keep production `com.dualmesh.hub` installed separately. The operator checklist is in `TEST-DATA-MIGRATION.md`.
