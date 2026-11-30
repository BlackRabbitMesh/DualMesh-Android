# Project status

Last updated: 2026-11-29 UTC.

## Branch and baseline

- Active branch: `dualmesh-hub-development`, created from `origin/dualmesh-consolidated-repair` at `24796d3d1f67debfd1fee995741590f21803da4f`.
- The unrelated Flutter `dev` branch and all previous release branches remain untouched.
- Commits on the development branch:
  - `f25e4d2` — stabilize comparison evidence and enable development HUB CI.
  - `b60e99b` — repair background lifecycle and Pi reachability reporting.
- The branch is pushed to `origin`. Production tags and prior TEST comparison releases are unchanged.

## Implemented in this phase

- `dualmesh-hub-development` is included in the integration, reference audit, and TEST publishing workflows.
- The Compose launcher is used for development-branch emulator captures.
- KiekR reference bytes, the prior TEST upgrade baseline, and the production coexistence release are pinned in `tools/comparison_manifest.json`.
- Comparison warning detection recognizes the retained-reading labels used by the repair branch, while treating connected/paired status as healthy.
- `piReachable` now reflects any successful authenticated transport rather than only one monitor payload shape.
- Revoked or rejected pairing clears local credentials and stops `MeshService`; `ComposeActivity` only restarts it when paired and enabled.
- GPS uploads use `HubClient.request`, drop stale fixes, and clear the queue when the Pi origin changes.
- Added unit tests for reachability, the shipped preset matcher, comparison manifest pinning, warning detection, connected-status handling, launcher resolution, and the explicit HUB launcher component used by the comparator.
- Added the requested repository documentation and ignored generated Python bytecode.

## Verification

Local: the comparison selector suite passes (11 tests). Pi Python dependencies are not installed locally, so Pi unit tests run only in CI.

The first CI runs for commit `b60e99b` failed for two verified reasons: a Kotlin unit test used a platform-type JSON return incorrectly, and the comparator tried a generic launcher intent even though the shipped TEST launcher is `ComposeActivity`. Both are fixed in the working tree but not yet committed at the time of this status entry. The stale signing-wait publish run must be cancelled so the next TEST artifact is built from the corrected commit.

No hardware verification has been performed.

## Open blockers

- No repository Actions secrets are configured. `Publish DualMesh HUB TEST` therefore needs a fresh encrypted signing handoff produced from the existing TEST signing store for that specific runner. A self-signed fallback is not acceptable and the workflow fails closed instead.
- No JDK, Android SDK, emulator, attached phone, Raspberry Pi, radios, or GPS source are available in this environment. All hardware acceptance remains with the operator.
- The handoff design requires the operator to possess the existing TEST signing store and encrypt it to the public certificate artifact for the current run. Do not regenerate the signer.

## Not yet implemented

- Opt-in MeshMapper upload code remains an intentional gap. No upload is performed by automation.
- Physical repeater, GPS, USB re-enumeration, and real SSH acceptance have not been performed.
- README still contains Build 6 installation text; it needs a documentation refresh tied to a verified release.
