# Testing and verification boundaries

## Automated checks

The development workstation has Python only. It has no Android SDK, JDK, Gradle, attached device, or Pi dependencies. The authoritative compilation and regression evidence therefore comes from GitHub Actions.

Local Python checks:

```sh
python3 -m unittest discover -s tools -p 'test_*.py' -v
PYTHONPATH=pi python3 -m unittest discover -s pi/tests -v
```

GitHub Actions:

- `Verify DualMesh integration` runs on every push to `dualmesh-hub-development`. It runs the comparison selector tests, Pi unit tests, a JavaScript map fixture check, Android unit tests with a checksummed Robolectric SDK, `assembleDebug`, APK signing verification, and emulator captures through the isolated HTTPS/SSH fixture. Android unit tests cover background service shutdown without pairing/enablement, boot restoration, and offline map style selection. The Compose launcher is used for this branch.
- `Audit KiekR launch and DualMesh offscreen controls` requires a captured KiekR entry screen from the pinned reference APK, uploads that screenshot/hierarchy, and checks the DualMesh radio-control/pairing routes on this branch. The KiekR Community rules consent gate is recorded, never auto-accepted.
- `Publish DualMesh HUB TEST` builds and signs the `sideBySide` APK, checks package/label/signer digest, verifies coexistence with published production, checks an in-place upgrade from the prior TEST release, performs emulator comparisons, and publishes a prerelease. It publishes only after the digest pinned in `tools/comparison_manifest.json` matches. An operator-approved one-time `test_signer_bootstrap` verifies a clean install instead of the impossible old-signer upgrade and publishes `DEVELOPMENT-TEST-BOOTSTRAP.md`.

`tools/comparison_manifest.json` pins the KiekR download and checksum so reference bytes do not change silently. The manifest also records the prior TEST release used for upgrade testing and the production release used for coexistence auditing.

## What automation proves

Automated runs can prove source compilation, unit-level behavior, sync ownership after revocation and Pi-origin changes, confirmed-channel enforcement, hidden-contact rules, fixture-backed sync and pairing, APK identity/signature, signed in-place upgrade (or clean install during signer bootstrap), coexistence with production, and reproducible screen inventory comparisons. Emulator fixture messages and GPS positions are synthetic and labelled TEST. No raw physical Samsung KiekR capture archive or attached phone exists on this workstation; all available KiekR screen evidence is CI emulator evidence and is labelled as such.

Automation cannot prove the following, because this environment has no radios, Pi, GPS, or phone:

- USB enumeration and simultaneous reception from the USA and Philly Heltec V4 radios.
- RF delivery, ACKs, real channel access, or repeater writes.
- Field GPS accuracy and background location behavior.
- The operator's real Pi HTTPS certificate and SSH authorization.
- MeshMapper authentication or community uploads.

## Physical acceptance checklist

Use a staging Pi and a phone with the TEST app installed alongside production. Verify `signing.txt` from the release against `expected_test_signer_digest` in `tools/comparison_manifest.json` before installing, then install with `adb install -r DualMesh-HUB-TEST.apk` or by opening the APK. On a normal release, confirm saved Pi pairing survives the upgrade. On the one-time signer bootstrap release from `dualmesh-hub-development-test-rotated`, do not install over the old TEST app; the operator must first approve removal and record that local pairing/history/settings will be lost. The older `dualmesh-hub-development-test` prerelease is preserved. Production remains installed separately in both cases.

1. Confirm the expected pairing behavior for that release (survives a normal upgrade; re-pair after an approved bootstrap) and that production remains installed separately.
2. Confirm Chats, Nodes, Map, Radios, and Settings show their own content at both 320 px and standard widths; the compact tab label is `Radios`.
3. On each radio, send a direct and a channel message; compare ACK state in the app with the authoritative Pi dashboard.
4. Disconnect the Pi. Confirm retained readings are labelled unavailable and are not presented as live.
5. Pair, revoke, and pair again. Confirm background messaging stops after revocation and resumes after pairing.
6. Detach and reattach both USB radios; confirm both return to service and historical data remains scoped correctly.
7. Check the Pi terminal with an authorized key and a deliberately wrong fingerprint; revoke the test authorization afterwards.
8. Walk or drive with GPS enabled; confirm fresh positions appear on the map and stale positions are dropped.
9. Confirm a message to an unread private channel slot is rejected while Public slot 0 still works. Confirm a hidden contact is still listed for contact settings but no longer offers a new private conversation from node detail.
10. Export presets from the staging Pi, import the same file, and confirm no duplicate custom entries appear; hand-authored presets without an ID still import.
11. Exercise repeater diagnostics on an isolated repeater only. Do not change live radio settings.
12. Reboot the phone with messaging enabled and the Pi paired; confirm background messaging resumes without opening the app. Disable messaging or unpair, reboot, and confirm it stays stopped.
13. On the Map tab, choose `Pi tiles` where local tiles are installed, `Mesh only` with no basemap, `Satellite` and `Light`; confirm mesh overlays and the coverage-halo toggle remain usable and the app does not upload tiles.

Record results manually. Do not mark a hardware item complete from an emulator pass. For the signer bootstrap, also follow `TEST-DATA-MIGRATION.md` before removing the old TEST application.

## Signing

The expected TEST certificate digest is public verification data pinned in `tools/comparison_manifest.json`; `95bc82be944720f06b1f8970f6fb1ae49a7806808b122f2ce402b0425fb919f2` identifies the pre-rotation app, and `93bcb68dce762d0fd7278b3f0f9ec45cfd9ac25d3e9b217aab9dc01b05506086` identifies the current rotated bootstrap APK. The workflow fails closed if the signing store, repository secrets, or a valid encrypted handoff for that runner is unavailable. Never weaken the digest check, never use an unpinned key, and never install a TEST APK whose signer differs from the release's `signing.txt`. The direct bootstrap APK is `https://github.com/BlackRabbitMesh/DualMesh-Android/releases/download/dualmesh-hub-development-test-rotated/DualMesh-HUB-TEST.apk`; it requires an operator-approved clean install. The Chromebook rotation script must never be run for production.
