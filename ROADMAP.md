# Roadmap

The plan preserves working behavior first and adds capability only with reproducible evidence. Each phase stays on `dualmesh-hub-development` and produces a separate development TEST prerelease. Nothing here promotes a production build or changes physical hardware without explicit approval.

## Phase 1 — Stabilize the baseline (in progress)

- [x] Verify `24796d3` as the native HUB baseline and branch from it.
- [x] Pin KiekR reference bytes and previous TEST/production releases.
- [x] Enable integration, reference audit, and TEST publishing on the development branch.
- [x] Add regression coverage for comparison warnings and manifest integrity.
- [x] Confirm integration and reference-audit CI runs pass for `2ad830e`. The signed TEST publishing run is intentionally paused on signer recovery.
- [x] Document current state with `AGENTS.md`, `ARCHITECTURE.md`, `TESTING.md`, `SIGNING-RECOVERY.md`, `PROJECT_STATUS.md`, and this roadmap.

## Phase 2 — Correctness and lifecycle (in progress)

- [x] Make Pi reachability depend on any successful authenticated transport.
- [x] Stop background messaging after pairing revocation or 403.
- [x] Route GPS uploads through the shared HTTPS client and drop stale fixes.
- [x] Add unit tests for reachability and the shipped preset matcher.
- [x] Add a launcher-resolution test for the shipped `ComposeActivity`.
- [x] Fix the comparator launcher intent to use the shipped component and verify emulator captures in CI.
- [x] Validate optional GPS speed/heading values on the Pi with regression coverage.

## Phase 3 — Comparison evidence and interface repair

- [ ] Run the pinned KiekR capture and review verified screen inventories from actual captures.
- [ ] Repair remaining selector/navigation gaps only where a capture proves the gap.
- [ ] Improve compact-width layout and stale-state labelling without changing radio behavior.
- [ ] Compare before/after evidence from the fixture and record what remains a visual review item.

## Phase 4 — HUB completeness

- [ ] Review messaging, contacts, channels, and repeater flows against the source inventory and add missing fixture-backed tests.
- [ ] Review bot policies, presets, raw packet monitoring, and Pi terminal flows for regressions.
- [ ] Add opt-in, disabled-by-default MeshMapper upload code only after the API contract is verified; never enable it from automation.

## Phase 5 — Signed development TEST handoff (paused)

- [ ] Recover the original TEST signing store from an operator backup or configure the repository signing secrets. See `SIGNING-RECOVERY.md`.
- [ ] Dispatch a fresh publish workflow for the final development commit and supply a valid handoff for that runner if secrets are unavailable.
- [ ] Confirm the published development TEST APK verifies against the expected signer digest and upgrades the previous TEST build in place.
- [ ] Publish checksums, signer report, emulator evidence, and the physical testing checklist.
- [ ] Hand the build to the operator for the hardware checklist in `TESTING.md`.

## Explicit non-goals for this phase

- No production release promotion.
- No merge with the unrelated Flutter `dev` history.
- No direct phone-to-radio BLE mode.
- No Pi deployment or radio setting change from this workstation.
- No live community transmission or MeshMapper upload from automation.
