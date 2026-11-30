# Physical Samsung comparison evidence

Analysis date: 2026-11-30 UTC. This is a read-only review of an existing operator capture. No device was attached, no app was launched or uninstalled, and no pairing or radio setting was changed.

## Location and provenance

The raw physical archive is outside the repository at:

```text
/home/rls/dualmesh-capture/DualMesh-Comparison.zip
```

- Archive SHA-256: `8d6af4f85c550db494b25a9080662abd7cd5d295274c480c45214276e8833b27`.
- Extracted files use timestamps from 2026-11-29 and Samsung phone-resolution captures of 1080x2340.
- Both `kiekr/inventory.json` and `dualmesh/inventory.json` declare `"environment": "physical"`. This distinguishes them from all CI evidence, which is labelled `emulator-no-radio` or `emulator-fixture`.
- KiekR `route-00.png` SHA-256: `a27cfa64497c7e9828bbbf3bb7b67612364c2e8b9e4ad5f657ccb1cfa2aa8050`.

The archive is intentionally **not** committed: the raw hierarchies include a private Pi address, a connection timeout, device names and personal-looking message content. Only derived selector behavior belongs in the repository.

## KiekR entry evidence

The physical KiekR capture is an interior Chats screen, not the Community rules gate seen in clean CI emulator runs. Relevant labels include `Chats`, `Nodes`, `Map`, `My node`, `Settings`, `All`, `Channels`, `Direct`, `Rooms`, `Public`, `#test`, `#wardriving`, `#weather`, and nested rows such as `RRL Mobile Node: test` and `Direct · BlackRabbit Node`. This confirms the historical finding that meaningful KiekR controls sit below clickable tab containers. The crawler's ancestor-click fix and screen-specific assertions are regression-tested from sanitized equivalents of this hierarchy. Automation still cannot accept the consent gate, so CI evidence remains limited to `route-00` at the entry screen.

## DualMesh evidence

The physical DualMesh inventory captured `chats`, `nodes`, `map`, `radios` and `radio-settings`; `compact-radio-label` was `marker-missing`. Other routes were unavailable. The `radios` capture shows retained telemetry with unavailable fields and a private-network connection timeout; the `radio-settings` capture shows `Active preset unavailable` and `Unavailable` readings. These observations motivated the current stale-state labelling and the `Pi connection unavailable` / `Status unavailable` rules.

The capture labelled `radios` used `My Nodes` as its visible marker, while the compact-width capture lacked the expected `Radios` label. The current comparator resolves the shipped `ComposeActivity`, checks the compact `Radios` label explicitly, and verifies route-specific content instead of trusting a tab label alone.

## What this evidence does and does not prove

It proves that the physical Samsung phone reached those screens and that the noted label nesting/stale-state behavior was observed on that device at that time. It does not prove RF delivery, ACKs, USB re-enumeration, field GPS, or live Pi SSH behavior. The archive is historical evidence, not a current hardware acceptance run for the new signer bootstrap.
