# Roadmap

The plan preserves working behavior first and adds capability only with reproducible evidence. Each phase stays on `dualmesh-hub-development` and produces a separate development TEST prerelease. Nothing here promotes a production build or changes physical hardware without explicit approval.

## Phase 1 — Stabilize the baseline (complete)

- [x] Verify `24796d3` as the native HUB baseline and branch from it.
- [x] Pin KiekR reference bytes and previous TEST/production releases.
- [x] Enable integration, reference audit, and TEST publishing on the development branch.
- [x] Add regression coverage for comparison warnings and manifest integrity.
- [x] Confirm integration and reference-audit CI runs pass for `1259083`. The signed TEST publishing run is intentionally paused on signer recovery.
- [x] Document current state with `AGENTS.md`, `ARCHITECTURE.md`, `TESTING.md`, `SIGNING-RECOVERY.md`, `PROJECT_STATUS.md`, and this roadmap.
- [x] Confirm TEST publishing fails closed without operator secrets and never replaces an existing release.

## Phase 2 — Correctness and lifecycle (complete)

- [x] Make Pi reachability depend on any successful authenticated transport.
- [x] Stop background messaging after pairing revocation or 403.
- [x] Route GPS uploads through the shared HTTPS client and drop stale fixes.
- [x] Add unit tests for reachability and the shipped preset matcher.
- [x] Add launcher-resolution tests for the shipped `ComposeActivity` and KiekR manifest component.
- [x] Fix comparator launcher intents and require/upload KiekR entry evidence in CI.
- [x] Validate optional GPS speed/heading values on the Pi with regression coverage.
- [x] Use preview sync only while a paired service owner exists.
- [x] Stop `MeshService` on Pi-origin changes and abort stale-origin polls before apply, notification or success status.
- [x] Stop background polling when messaging is disabled or pairing is absent, and restore it at boot only when still enabled and paired.

## Phase 3 — Comparison evidence and interface review (in progress)

- [x] Run the pinned KiekR capture and review verified screen inventories from actual captures. The initial audit recorded the Community Rules consent gate. The later disposable emulator audit ran with the explicitly authorized consent step enabled.
- [x] Repair launcher gaps while retaining the pinned reference bytes.
- [x] Record interior KiekR captures from the authorized audit. [Audit run 46415969451](https://github.com/BlackRabbitMesh/DualMesh-Android/actions/runs/46415969451)
- [ ] Close remaining reference route gaps and review off-screen and error states.
- [x] Review compact-width layout and stale-state labelling from the historical physical Samsung archive; see `PHYSICAL-EVIDENCE.md`. No further radio behavior change was needed from this workstation.
- [x] Compare before/after evidence from the fixture and record what remains a visual review item.

## Phase 4 — HUB completeness (in progress)

- [x] Review messaging, contacts and channels against the source inventory; add fixture-backed tests for confirmed private slots, slot 0 Public handling, channel bots and hidden contacts.
- [ ] Review repeater flows against the source inventory and add any missing fixture-backed tests.
- [x] Review preset export/import for round-trip idempotency and add a fixture-backed regression.
- [x] Add explicit map base-layer controls with a Pi-local tile style, mesh-only fallback, read-only satellite/light styles and toggleable coverage halos, verified by style and feature-selection tests.
- [x] Add KiekR-style traffic chips, packet hash, radio noise floor, CSV fields and repeater route SNR/RTT highlights with presentation regressions.
- [ ] Review bot policies, raw packet monitoring, and Pi terminal flows for regressions.
- [ ] Add opt-in, disabled-by-default MeshMapper upload code only after the API contract is verified; never enable it from automation.

## Phase 5 — Signed development TEST handoff

- [x] Record that the original TEST signer is unrecoverable and document the operator-approved replacement path. See `SIGNING-RECOVERY.md`.
- [x] Prepare the Chromebook-only key generation, encrypted backup, TEST-only secret setup, manifest digest pin and one-time clean-install bootstrap.
- [x] Operator ran `tools/setup-test-signing-chromebook.sh`; the manifest change with the new digest and `test_signer_bootstrap: true` was committed and pushed.
- [x] `Publish DualMesh HUB TEST` confirmed the signer digest, checksums, clean install, pairing, production coexistence and bootstrap emulator evidence.
- [x] Publish the direct APK link from the separate rotated prerelease, checksums, signer report and physical testing checklist.
- [ ] Verify the next signed candidate upgrades the rotated TEST release in place and publishes under a new tag. A physical device on the pre-rotation signer still needs the separate operator decision in [TEST-DATA-MIGRATION.md](TEST-DATA-MIGRATION.md).
- [ ] Hand the build to the operator for the hardware checklist in `TESTING.md`, including approval before removing the old TEST application.

## Explicit non-goals for this phase

- No production release promotion.
- No merge with the unrelated Flutter `dev` history.
- No direct phone-to-radio BLE mode.
- No Pi deployment or radio setting change from this workstation.
- No live community transmission or MeshMapper upload from automation.
