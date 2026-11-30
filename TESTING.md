# Testing and verification boundaries

## Automated checks

The development workstation has Python only. It has no Android SDK, JDK, Gradle, attached device, or Pi dependencies. The authoritative compilation and regression evidence therefore comes from GitHub Actions.

Local Python checks:

```sh
python3 -m unittest discover -s tools -p test_android_comparison.py -v
PYTHONPATH=pi python3 -m unittest discover -s pi/tests -v
```

GitHub Actions:

- `Verify DualMesh integration` runs on every push to `dualmesh-hub-development`. It runs the comparison selector tests, Pi unit tests, a JavaScript map fixture check, Android unit tests with a checksummed Robolectric SDK, `assembleDebug`, APK signing verification, and emulator captures through the isolated HTTPS/SSH fixture. The Compose launcher is used for this branch.
- `Audit KiekR launch and DualMesh offscreen controls` requires a captured KiekR entry screen from the pinned reference APK, uploads that screenshot/hierarchy, and checks the DualMesh radio-control/pairing routes on this branch. The KiekR Community rules consent gate is recorded, never auto-accepted.
- `Publish DualMesh HUB TEST` builds and signs the `sideBySide` APK, checks package/label/signer digest, verifies coexistence with published production, checks an in-place upgrade from the prior TEST release, performs emulator comparisons, and publishes a prerelease. It publishes only after the signer digest matches.

`tools/comparison_manifest.json` pins the KiekR download and checksum so reference bytes do not change silently. The manifest also records the prior TEST release used for upgrade testing and the production release used for coexistence auditing.

## What automation proves

Automated runs can prove source compilation, unit-level behavior, sync ownership after revocation and Pi-origin changes, fixture-backed sync and pairing, APK identity/signature, signed in-place upgrade, coexistence with production, and reproducible screen inventory comparisons. Emulator fixture messages and GPS positions are synthetic and labelled TEST.

Automation cannot prove the following, because this environment has no radios, Pi, GPS, or phone:

- USB enumeration and simultaneous reception from the USA and Philly Heltec V4 radios.
- RF delivery, ACKs, real channel access, or repeater writes.
- Field GPS accuracy and background location behavior.
- The operator's real Pi HTTPS certificate and SSH authorization.
- MeshMapper authentication or community uploads.

## Physical acceptance checklist

Use a staging Pi and a phone with the TEST app installed alongside production. Verify `signing.txt` from the release before installing, then install with `adb install -r DualMesh-HUB-TEST.apk` or by opening the APK.

1. Confirm saved Pi pairing survives the TEST upgrade and production remains installed separately.
2. Confirm Chats, Nodes, Map, Radios, and Settings show their own content at both 320 px and standard widths; the compact tab label is `Radios`.
3. On each radio, send a direct and a channel message; compare ACK state in the app with the authoritative Pi dashboard.
4. Disconnect the Pi. Confirm retained readings are labelled unavailable and are not presented as live.
5. Pair, revoke, and pair again. Confirm background messaging stops after revocation and resumes after pairing.
6. Detach and reattach both USB radios; confirm both return to service and historical data remains scoped correctly.
7. Check the Pi terminal with an authorized key and a deliberately wrong fingerprint; revoke the test authorization afterwards.
8. Walk or drive with GPS enabled; confirm fresh positions appear on the map and stale positions are dropped.
9. Exercise repeater diagnostics on an isolated repeater only. Do not change live radio settings.

Record results manually. Do not mark a hardware item complete from an emulator pass.

## Signing

The TEST certificate digest must remain `95bc82be944720f06b1f8970f6fb1ae49a7806808b122f2ce402b0425fb919f2`. The workflow fails closed if the signing store, repository secrets, or a valid encrypted handoff for that runner is unavailable. Never weaken that check, never use a freshly generated self-signed store for TEST, and never install a TEST APK whose signer differs from the release's `signing.txt`.
