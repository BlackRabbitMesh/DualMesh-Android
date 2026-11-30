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
  - `25aa24e`, `1bf1199`, `1259083`, `fb9baea` — finish the test seams, Java test corrections and status records.
  - `ab1acc4` — confirm channel slots, honor hidden contacts and prepare TEST signer rotation.
  - `1516a2b` — confirm bot replies use a verified channel slot and document physical evidence.
  - `c600fcd`, `0f6574c`, `b629859` — finish preset idempotency, TEST data migration and release/signing hardening.
  - `d01ceaf` — restore background messaging safely at boot and add Pi-local map base layers.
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
- Private channel messages and bot replies require a readback-confirmed slot name; slot 0 is treated as the built-in Public channel. Unconfirmed private slots fail before queueing and again before claim, including after a radio reset.
- Hidden contacts remain available for contact settings and retain existing chats, but node detail no longer offers a new private conversation.
- Preset export/import is idempotent: published and already-local entries are recognized by ID or payload and are not duplicated as custom presets.
- `MeshService` stops itself when background messaging is disabled or no paired credential exists. `BootReceiver` restores it only on boot or package replacement with a saved pairing and enabled messaging.
- The map offers `Online`, `Pi tiles`, `Mesh only`, `Satellite`, and `Light` base layers plus a toggleable coverage-halo overlay built from filtered receptions. Pi tiles use the validated paired origin and the Pi-local tile route; no tile uploader is added.
- Live Traffic shows channel/route/hop/size chips, a short packet hash, channel and noise-floor details, and exports the full Pi packet signature, channel, hops, byte count and duplicate flag to CSV. Repeater route-discovery responses promote SNR, RSSI, hops, round-trip time and peer prefix above the raw structured response.
- `tools/inspect_apk_signing.py` reports signing schemes, certificate digests and proof-of-rotation capability without an Android SDK. The TEST signer digest and one-time bootstrap policy are pinned in `tools/comparison_manifest.json`; `tools/setup-test-signing-chromebook.sh` is the operator-only replacement-key procedure.
- Added Robolectric regressions for reachability, launcher resolution, preview ownership, origin-change service stop, stale-origin poll abort, confirmed channel slots and hidden-contact rules. Added Pi tests for GPS optional-field validation, unconfirmed channel rejection and channel bots. Python tests cover comparison selectors, manifest pins, required captures and APK signing-block parsing.
- Added `AGENTS.md`, `ARCHITECTURE.md`, `TESTING.md`, `SIGNING-RECOVERY.md`, `TEST-DATA-MIGRATION.md`, `PHYSICAL-EVIDENCE.md`, `ROADMAP.md`, this status file and a `.gitignore` for generated Python bytecode. README now identifies the historical Build 6 instructions and points to current development documentation.

## Verified automatically

Commit `1259083`:

- `Verify DualMesh integration` run `46335576472`: **success**. Android unit tests: 20 tests, 0 failures/errors/skips across 9 suites. Emulator captures verified one-time approval, retained pairing after force-stop, dual-network fixtures, Compose navigation and compact/standard/wide layouts.
- `Audit KiekR launch and DualMesh offscreen controls` run `46335587770`: **success**. KiekR `route-00` was captured and uploaded; it shows the Community rules consent gate. DualMesh `radio-controls` and `pairing` screens were captured.
- Python comparison selector, APK signing and signer-policy suites: 20 tests pass locally.
- Local Python syntax checks pass for modified Pi/comparison files. Pi unit tests and Kotlin/Robolectric tests run in CI because Flask, MeshCore, the JDK and Android SDK are not installed on this workstation.
- CI reruns for commits `ab1acc4` and `1516a2b` were dispatched after a new Pi channel-slot test exposed a fixture setup gap; the corrected fixture is in `1516a2b`.

Commit `b629859`:

- `Publish DualMesh HUB TEST` run `46341509828`: **failure before signing**, as required while repository TEST secrets are absent. It stopped at `DUALMESH_TEST_SIGNING_STORE is not configured`; no APK, release notes or existing tag was changed.
- Local signer-policy suite: 24 tests pass, including the development-only publish guard and the ban on release replacement.

Commit `d01ceaf`:

- `Verify DualMesh integration` run `46342086246`: **success**. Android unit-test artifact contains 33 tests across 12 suites, 0 failures/errors/skips, including new boot-restore, service-shutdown, manifest and map-style regressions. `assembleDebug`, APK packaging and the isolated HTTPS/SSH emulator capture all passed.
- Local Python suites: 24 tests pass.

Intermediate compile failures were corrected before the final commits above; no stale or failed artifact is being offered as evidence.

## Signing status

Signed HUB TEST publishing remains blocked on operator key setup. Investigation recorded in `SIGNING-RECOVERY.md` shows the original signer cannot be recovered from repository history, GitHub Actions artifacts, logs or the published APK. The successful historical runs used an encrypted handoff whose private key was never uploaded. No replacement key was generated on this workstation and no credential was exposed. The operator has approved a replacement TEST key; the prepared Chromebook script generates it outside this checkout, encrypts its backup and configures only the TEST secrets. The new digest must be committed to the manifest before the publish workflow can succeed. Existing TEST application data cannot be preserved across that signer change, so the first rotated build uses a one-time clean-install bootstrap.

## Hardware status

A historical physical Samsung capture archive was located and analyzed read-only; findings and its hash are in `PHYSICAL-EVIDENCE.md`. No device was attached and no new physical acceptance run was performed. RF, USB re-enumeration, field GPS, live repeater and real SSH acceptance remain operator-only tasks described in `TESTING.md`.
