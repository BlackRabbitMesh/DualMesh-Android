# Project status

Last updated: 2026-11-30 UTC.

## Branch and baseline

- Active branch: `dualmesh-hub-development`, created from `origin/dualmesh-consolidated-repair` at `24796d3d1f67debfd1fee995741590f21803da4f`.
- The unrelated Flutter `dev` branch and all previous release branches remain untouched.
- Development commits, oldest first:
  - `f25e4d2` — stabilize comparison evidence and enable development HUB CI.
  - `b60e99b` — repair background lifecycle and Pi reachability reporting.
  - `1f0dd67` — repair CI regression tests and document the development workflow.
  - `2ad830e` — use the shipped Compose component in comparison captures.
  - `2bb28be` — validate optional GPS fields on the Pi.
  - `9c681a4` — launch KiekR by its verified manifest component.
  - `14df9e7` — upload KiekR launch evidence for review.
  - `0b2b69f` — require KiekR launch evidence in the reference audit.
  - `7998d5b` — align sync ownership with pairing and Pi origin.
  - `25aa24e`, `1bf1199`, `1259083` — finish the test seams and Java test corrections.
- The branch is pushed to `origin`. Production tags and prior TEST comparison releases are unchanged.

## Implemented

- `dualmesh-hub-development` is included in the integration, reference audit and TEST publishing workflows. Emulator captures launch shipped components explicitly.
- KiekR reference bytes, the prior TEST upgrade baseline and the production coexistence release are pinned in `tools/comparison_manifest.json`.
- The comparator uses the verified `app.kiekr.MainActivity` and `com.dualmesh.hub.ComposeActivity` components. The reference audit requires a captured KiekR entry screen and uploads its screenshot/hierarchy; it does not accept the app's Community rules or infer interior screens.
- Comparison warning detection recognizes retained-reading labels while treating connected/paired status as healthy.
- `piReachable` reflects any successful authenticated transport rather than one monitor payload shape. Revoked or rejected pairing clears credentials and stops `MeshService`; the launcher restarts it only while paired and enabled.
- Preview sync is used only while background messaging is enabled and a paired credential exists. Without a service owner, the UI applies incoming events itself so an unpaired or revoked phone cannot keep a frozen chat list.
- Changing the Pi origin stops the running `MeshService`. `MeshService.poll()` also aborts the whole cycle as soon as the saved origin changes, so stale-origin messages are not applied, notified, or reported as a successful connection.
- GPS uploads use `HubClient.request`, drop stale fixes, clear the queue on Pi origin change, and reject malformed speed/heading values on the Pi.
- Added Robolectric regressions for reachability, launcher resolution, preview ownership, origin-change service stop, and stale-origin poll abort. Added Pi tests for GPS optional-field validation and Python tests for comparison selectors, manifest pins and required captures.
- Added `AGENTS.md`, `ARCHITECTURE.md`, `TESTING.md`, `SIGNING-RECOVERY.md`, `ROADMAP.md`, this status file and a `.gitignore` for generated Python bytecode. README now identifies the historical Build 6 instructions and points to current development documentation.

## Verified automatically

Commit `1259083`:

- `Verify DualMesh integration` run `46335576472`: **success**. Android unit tests: 20 tests, 0 failures/errors/skips across 9 suites. Emulator captures verified one-time approval, retained pairing after force-stop, dual-network fixtures, Compose navigation and compact/standard/wide layouts.
- `Audit KiekR launch and DualMesh offscreen controls` run `46335587770`: **success**. KiekR `route-00` was captured and uploaded; it shows the Community rules consent gate. DualMesh `radio-controls` and `pairing` screens were captured.
- Python comparison selector suite: 12 tests pass locally and in CI.
- Local Python syntax checks pass for modified Pi/comparison files. Pi unit tests run in CI because Flask and MeshCore are not installed on this workstation.

Intermediate compile failures were corrected before the final commits above; no stale or failed artifact is being offered as evidence.

## Signing status

The signed HUB TEST APK is paused. Investigation recorded in `SIGNING-RECOVERY.md` shows the original signer cannot be recovered from repository history, GitHub Actions artifacts, logs or the published APK. The successful historical runs used an encrypted handoff whose private key was never uploaded. No replacement key was generated and no credential was exposed. Publishing will resume only from a restored original key, configured secrets, or a valid handoff for a new runner.

## Hardware status

No physical verification has been performed. RF, USB re-enumeration, field GPS, live repeater and real SSH acceptance remain operator-only tasks described in `TESTING.md`.
