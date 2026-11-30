# Agent guide

This repository contains several unrelated histories. The active work is the **native Android HUB** on `dualmesh-hub-development`, based on `dualmesh-consolidated-repair` at `24796d3`. The default branch `dev` is the legacy Flutter MeshMapper application. Do not merge those histories or reconfigure the app to talk directly to Heltec radios.

## Safety boundaries

Never do the following without explicit user approval:

- Change physical radio settings, pair radios, or transmit test traffic.
- Deploy or restart software on the production Raspberry Pi.
- Upload coverage or messages to MeshMapper or any other external service.
- Rotate or regenerate the production signing key. A HUB TEST key rotation requires explicit operator approval and the one-time bootstrap procedure in `SIGNING-RECOVERY.md`.
- Replace a release artifact, tag, or release notes for an existing published version.
- Expose private keys, bearer credentials, pairing tokens, SSH material, or Pi configuration secrets in commits, logs, or reports.

Automated tests use an isolated HTTPS/SSH fixture and synthetic data. A passing workflow is not proof of RF, USB, GPS, or field SSH behavior.

## Working rules

1. Keep `dualmesh-hub-development` as the only development branch for this work.
2. Preserve existing features, release branches, tags, and unrelated histories. Prefer small, verified commits.
3. Read `ARCHITECTURE.md` before changing cross-layer behavior, and `TESTING.md` before claiming verification.
4. Keep the TEST package `com.dualmesh.hub.test` and label `DualMesh HUB TEST`. The expected signer is pinned in `tools/comparison_manifest.json`; the historical digest `95bc82be944720f06b1f8970f6fb1ae49a7806808b122f2ce402b0425fb919f2` identifies the pre-rotation TEST app only.
5. Add or update a regression test with every behavior change. Python tooling tests run locally; Kotlin/Java tests and APK builds run in GitHub Actions.
6. Report automated evidence and hardware-only acceptance separately. Never turn a green emulator run into a hardware claim.
7. Update `PROJECT_STATUS.md` and `ROADMAP.md` when verification status changes.

## Local checks available without an Android SDK

```sh
python3 -m unittest discover -s tools -p 'test_*.py' -v
PYTHONPATH=pi python3 -m unittest discover -s pi/tests -v
```

The Pi dependencies and Android SDK are not installed on the development workstation. Use the `Verify DualMesh integration` workflow for compilation, Android unit tests, Pi tests, and emulator screenshots. Use `Publish DualMesh HUB TEST` only for signed TEST artifacts; it must verify the signer digest before publishing.

## Commit style

Use concise imperative subjects such as `Repair background lifecycle and Pi reachability reporting`. Do not commit generated APKs, signing stores, decrypted handoffs, emulator output, or `__pycache__`.
