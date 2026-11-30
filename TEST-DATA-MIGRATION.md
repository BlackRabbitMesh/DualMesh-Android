# HUB TEST application data across the signer rotation

This document records why the replacement TEST certificate requires a clean install and what the operator must decide before installing it on a physical phone.

## Findings

The published pre-rotation TEST APK was inspected with `tools/inspect_apk_signing.py`:

- signing schemes: v2 and v3, with v3 valid for SDK 24 and above;
- no v3.1 signing block;
- no `proof-of-rotation` or `rotation-min-sdk` attribute;
- signer digest: `95bc82be944720f06b1f8970f6fb1ae49a7806808b122f2ce402b0425fb919f2`.

The original private key is unavailable, so a replacement key cannot present a valid proof-of-rotation lineage to Android. Android therefore treats the replacement APK as a different application.

The application also sets `android:allowBackup="false"`. Pairing credentials are protected by Android Keystore-backed preferences and chat history is in app-private SQLite storage. The in-app JSON exports cover Pi presets and packet captures, not local pairing, chat history, settings or SSH profiles. There is no supported automatic migration path between the old and new signers.

## What automation can and cannot prove

`Publish DualMesh HUB TEST` in one-time `test_signer_bootstrap` mode intentionally skips the impossible old-signer in-place upgrade. It verifies a clean install of `com.dualmesh.hub.test`, one-time pairing with the isolated HTTPS Pi fixture, coexistence with production `com.dualmesh.hub`, and the required screen inventory on an emulator. Fixture messages and GPS positions are synthetic. This is not physical hardware acceptance and does not migrate any existing phone data.

## Operator checklist

1. If any old TEST data matters, export Pi presets and packet captures from the existing app. These are the only available JSON exports.
2. Explicitly accept that local pairing, chat history, SSH profiles and settings on the old TEST app will be lost. Do not treat this as an in-place upgrade.
3. Keep production `com.dualmesh.hub` installed. It has a separate package and signer and is unaffected.
4. Only after that approval, remove the old TEST application from the physical phone. No automation in this repository uninstalls it.
5. Install the APK from `dualmesh-hub-development-test-rotated` and verify `signing.txt` against `expected_test_signer_digest` in `tools/comparison_manifest.json`.
6. Re-pair with the staging Pi and repeat the physical checklist in `TESTING.md`.

After the bootstrap release is verified, `test_signer_bootstrap` must be set to `false`, `development_baseline_test_release` to `dualmesh-hub-development-test-rotated`, and `development_test_release_tag` to `dualmesh-hub-development-test-rotated-1`. Future releases then resume normal in-place upgrade checks with the replacement signer under a new tag.
