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

## Sanitized capture matrix

All seven PNG captures are 1080x2340 and byte-identical to their archive entries. No private address, port, key, node identity, or message body is reproduced below.

| Capture | Visible content | Parity assessment |
| --- | --- | --- |
| KiekR `route-00` | Interior chat directory; `All`/`Channels`/`Direct`/`Rooms` filters, search and more menus, muted and unread rows, relative timestamps, channel/public/direct rows, bottom `Chats`/`Nodes`/`Map`/`My node`/`Settings` navigation | Strongest physical evidence for KiekR's chat organization and nested tab affordances. |
| DualMesh `chats` and `compact-radio-label` | `Both`/`USA`/`Philly` scope, dual reception header, **My Nodes** selected, radio cards with firmware/battery/LoRa readings; compact capture expected `Radios` | Mislabelled captures: they verify radio dashboard content, not conversations. Current compact-label and content assertions correct the ambiguity. |
| DualMesh `nodes` | Search, `All 6`/`Chats 3`/`Repeaters 2`/`Rooms 0`/`Sensors 0`, recently heard/older groups, favorites, signal/path lines | Node organization is present and richer than KiekR's captured nav label; KiekR node detail was not captured. |
| DualMesh `map` | MapLibre canvas, `Find map node`, `All types`, attribution, `Fit nodes` and `My location` disabled | Map shell and controls are present; no positions or GPS fix in this capture, so live map behavior remains unverified. |
| DualMesh `radios` | Two radio cards, offline/public-key-unavailable states, raw HTTPS timeout text | Present enhanced dual-radio dashboard. The current source labels stale values as unavailable instead of presenting them as live telemetry. |
| DualMesh `radio-settings` | `Active preset unavailable`, frequency/bandwidth/spreading factor/coding rate fields, `Choose preset`, `Review radio change`, `Additional radio controls` | Preset, custom-configuration and control entry points are present; dialogs and second screens were not captured. |

The DualMesh inventory marks 20 routes unavailable, including conversation detail, node detail, repeater, channels, bots, traffic, packet detail, GPS/notifications, coverage, pairing, terminal and preset dialogs. Those are source-and-fixture backed, not physically evidenced by this archive.

## What this evidence does and does not prove

It proves that the physical Samsung phone reached those screens and that the noted label nesting/stale-state behavior was observed on that device at that time. It does not prove RF delivery, ACKs, USB re-enumeration, field GPS, or live Pi SSH behavior. The archive is historical evidence, not a current hardware acceptance run for the new signer bootstrap.
