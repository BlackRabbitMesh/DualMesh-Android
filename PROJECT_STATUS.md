# Project status

Last updated: 2026-11-29 UTC.

## Branch and baseline

- Active branch: `dualmesh-hub-development`, created from `origin/dualmesh-consolidated-repair` at `24796d3d1f67debfd1fee995741590f21803da4f`.
- The unrelated Flutter `dev` branch and all previous release branches remain untouched.
- Development commits:
  - `f25e4d2` — stabilize comparison evidence and enable development HUB CI.
  - `b60e99b` — repair background lifecycle and Pi reachability reporting.
  - `1f0dd67` — repair CI regression tests and document the development workflow.
  - `2ad830e` — use the shipped Compose component in comparison captures.
- The branch is pushed to `origin`. Production tags and prior TEST comparison releases are unchanged.

## Implemented

- `dualmesh-hub-development` is included in the integration, reference audit and TEST publishing workflows. The Compose launcher is used for development-branch emulator captures.
- KiekR reference bytes, the prior TEST upgrade baseline and the production coexistence release are pinned in `tools/comparison_manifest.json`.
- Comparison warning detection recognizes retained-reading labels while treating connected/paired status as healthy. The comparator launches the shipped `com.dualmesh.hub.ComposeActivity` component.
- `piReachable` reflects any successful authenticated transport rather than one monitor payload shape. Revoked or rejected pairing clears credentials and stops `MeshService`; the launcher restarts it only while paired and enabled.
- GPS uploads use `HubClient.request`, drop stale fixes, clear the queue on Pi origin change, and now reject malformed speed/heading values on the Pi.
- Added unit tests for reachability, preset matching, comparison manifest pinning, warning detection, connected-status handling, launcher resolution, and the comparator launcher component. Added Pi tests for GPS optional-field validation.
- Added `AGENTS.md`, `ARCHITECTURE.md`, `TESTING.md`, `SIGNING-RECOVERY.md`, `ROADMAP.md`, this status file and a `.gitignore` for generated Python bytecode. README now identifies the historical Build 6 instructions and points to current development documentation.

## Verified automatically

Commit `2ad830e`:

- `Verify DualMesh integration` run `46330358759`: **success**. Android unit tests: 17 tests, 0 failures/errors/skips. Emulator capture verified one-time approval, retained pairing after force-stop, dual-network fixtures and Compose navigation.
- `Audit KiekR launch and DualMesh offscreen controls` run `46330367495`: **success**. Both `radio-controls` and `pairing` screens were captured. The pinned KiekR reference APK still has no launchable activity in this emulator environment, so its interior screens remain unverified rather than assumed.
- Python comparison selector suite: 11 tests pass locally.

Local Python syntax checks pass for modified Pi/comparison files. Pi unit tests run in CI because Flask and MeshCore are not installed on this workstation.

## Signing status

The signed HUB TEST APK is paused. Investigation recorded in `SIGNING-RECOVERY.md` shows the original signer cannot be recovered from repository history, GitHub Actions artifacts, logs or the published APK. The successful historical runs used an encrypted handoff whose private key was never uploaded. No replacement key was generated and no credential was exposed. Publishing will resume only from a restored original key, configured secrets, or a valid handoff for a new runner.

## Hardware status

No physical verification has been performed. RF, USB re-enumeration, field GPS, live repeater and real SSH acceptance remain operator-only tasks described in `TESTING.md`.
