# DualMesh HUB TEST development build

Install this APK over the existing **blue TEST** application only. The package is `com.dualmesh.hub.test`; it coexists with production `com.dualmesh.hub` and keeps separate pairing, SSH profiles, history and settings. Do not install it over the production application.

This build is produced from the `dualmesh-hub-development` branch by the existing HUB TEST signing workflow. It must verify against the TEST certificate pinned by `expected_test_signer_digest` in `tools/comparison_manifest.json` before publication.

The workflow never generates or rotates a signing key. If the certificate check fails, the release job stops and no APK is published. If repository signing secrets are unavailable and a valid encrypted handoff for that runner is absent, the workflow fails rather than shipping a debug-signed TEST APK. An operator-approved rotation uses `tools/setup-test-signing-chromebook.sh`, the one-time bootstrap release described in `DEVELOPMENT-TEST-BOOTSTRAP.md`, and manifest changes that are reviewed in Git.

## What is automated

- Pi unit tests and Android unit tests.
- `assembleDebug` and `assembleSideBySide`; the side-by-side APK is signed with the TEST certificate.
- `apksigner verify --print-certs`, package name and application-label checks.
- Coexistence check with the published production APK.
- One-time device pairing, retained pairing after a forced restart, and authenticated message queueing against the isolated HTTPS Pi fixture.
- Emulator captures and a KiekR/DualMesh comparison against pinned reference bytes from `tools/comparison_manifest.json`.
- In-place upgrade check from the prior TEST build recorded in the manifest, except during an operator-approved one-time signer bootstrap.

The emulator has no physical radios. Fixture messages, telemetry and GPS are synthetic and visibly labelled TEST. A green workflow proves application behavior with controlled data; it does not prove RF delivery, USB re-enumeration, field GPS, or the operator's Pi SSH configuration.

## Physical testing checklist

Before updating, compare the installed signer with `signing.txt` from this release. Then install with `adb install -r DualMesh-HUB-TEST.apk` or open the APK on the phone. Keep the production app installed for coexistence testing.

1. Open the TEST app and confirm its saved Pi pairing survives the update.
2. Send a channel message and a direct message on **USA** and **Philly**; verify ACK state in the app and on the authoritative Pi dashboard.
3. Open Chats, Nodes, Map, Radios and Settings at 320 px and standard widths; confirm the compact **Radios** label is visible and each page's content matches the selected tab.
4. Disconnect the Pi and confirm retained radio readings are labelled **Pi connection unavailable** / **Status unavailable**, never shown as live.
5. Pair, revoke and pair again; confirm background messaging stops after revocation.
6. Exercise the Pi Terminal with the existing authorized SSH key and revoke it from the Pi CLI afterwards.

Do not use this build to change production radio settings or to transmit on a live community network unless you have explicitly authorized the test.
