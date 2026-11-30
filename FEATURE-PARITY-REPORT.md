# KiekR feature parity report

This report combines three evidence classes and never mixes them:

1. Operator-provided physical Samsung evidence in `PHYSICAL-EVIDENCE.md` (sanitized; raw archive stays outside the repository).
2. Public KiekR documentation and public MeshCore sources. KiekR source is not public, so documented behavior is a reference target, not an implemented contract.
3. This repository's source and automated fixture coverage. Emulator and Pi fixtures use synthetic data and are not RF or field acceptance.

## Public references

| Source | License / use |
| --- | --- |
| [KiekR docs](https://kiekr.app/docs/), [why KiekR](https://kiekr.app/why-kiekr), [why regions](https://kiekr.app/why-regions), [MeshCore explained](https://kiekr.app/meshcore-explained), [repeater operators](https://kiekr.app/repeater-operators), [map](https://map.kiekr.app/) | Proprietary/reference only; no source license found. |
| [MeshCore firmware](https://github.com/meshcore-dev/MeshCore) and [packet format](https://github.com/meshcore-dev/MeshCore/blob/main/docs/packet_format.md) | MIT. Protocol and routing reference. |
| [meshcore_py](https://github.com/meshcore-dev/meshcore_py) | MIT. Already used by the Pi collector. |
| [MeshCoreKmp](https://github.com/Wavesonics/MeshCoreKmp) | MIT. Typed flow/API shape reference only; the HUB remains Pi-mediated, not direct BLE. |
| [meshcore-regions](https://github.com/marcelverdult/meshcore-regions) and [meshcore-channels](https://github.com/marcelverdult/meshcore-channels) | CC0-1.0. Candidate catalog data only; validate before shipping. |
| [H3](https://h3geo.org/docs/api/indexing) | Apache-2.0. Candidate for future hex coverage work; not added to this build. |

No private capture data was sent to any external research service.

## Parity matrix

Status is source/fixture status unless the final column says otherwise.

| Capability | KiekR reference | DualMesh HUB TEST | Boundary / remaining work |
| --- | --- | --- | --- |
| Two-radio operation | One connected companion | Implemented: fixed USA/Philly scopes, per-radio Pi paths, service and UI sync for both | Physical USB/RF acceptance remains operator-only. |
| USA/Philly profiles | Regional channel model | Implemented as per-radio presets and custom configurations | Named region catalog auto-resolve not implemented. |
| Unified and individual views | One conversation list with filters | Implemented: `Both`/`USA`/`Philly` scopes and combined inbox view | Physical capture did not reach conversations. |
| Private and channel messaging | Direct, channel and room chats | Implemented with drafts, queueing, scopes, delivery state | Real ACK/RF delivery not proven by automation. |
| Delivery and acknowledgment | Route/state indicators | Implemented from Pi authoritative sync state | Live radio ACK needs hardware. |
| History and unread | Recency list, unread markers | Implemented with local SQLite, unread table, notifications | Physical capture lacks conversation rows. |
| Contact discovery/management | Contact history and path control | Implemented: directory, aliases, hidden contacts, favorites | Repeater path writes need an isolated repeater. |
| Repeater discovery/admin/login | Network/Health/Console tabs, ACL groups A/B, cached login | Implemented Pi-mediated admin console, route controls, ACL groups A/B, prominent route-discovery SNR/RTT highlights, telemetry, history, login vault | Live login and route writes remain operator/hardware-only. |
| Channel discovery/management | Region/channel catalog, auto-resolve | Implemented heard-channel discovery, slot confirmation, pin/mute; no catalog auto-resolve | Public CC0 catalog could seed a future directory; current build uses observed names. |
| Presets/custom configs | Region tags and smallest-fitting assignment | Implemented searchable presets, favorites, import/export, preview/apply, four-field custom editor | Physical preset dialog not captured. Radio writes require operator approval. |
| Raw traffic/decoding | Live traffic, region chip, RSSI/SNR/path, packet hash, CSV/JSON export | Implemented traffic archive, filters, pause, channel/route/hop/size chips, packet hash, radio noise floor, raw/decoded fields, JSON and CSV export | Region chips and field RF accuracy remain operator/reference gaps. |
| Live map | H3 coverage, region polygons, coverage upload | Implemented MapLibre nodes/receptions/routes/GPS; `Online`/`Pi tiles`/`Mesh only`/`Satellite`/`Light` base layers and coverage halos | Exact H3 cells, region polygons, coverage upload and field GPS accuracy not implemented or not proven. |
| MeshMapper/community upload | Coverage upload | Not implemented; coverage reads and Pi-local tiles only | Any upload must be opt-in and disabled by automation; API contract not verified. |
| Map layers | Region/coverage overlays | Implemented five base-layer choices, mesh overlays and a toggleable coverage-halo overlay | H3 hex cells, region polygons and heat layers remain unimplemented. |
| Bots | Not a primary KiekR feature | Implemented per-radio rules, templates, policy, history, response limits | Fixture-backed; no live radio transmission. |
| Pi terminal | Operator tooling | Implemented SSH profiles, host-key pinning, paired authorization | Real SSH is operator-only. |
| Battery/connection indicators | Identity header and gauges | Implemented per-radio SNR, online/offline, stale-state labels, battery/uptime/firmware | Physical archive showed the stale states this build now labels unavailable. |
| Background/reconnect/notifications | Persistent companion connection | Implemented foreground service, backoff, notifications, self-stop without pairing/enablement, boot restore when paired | Field reboot/location behavior needs the physical checklist. |
| Settings/themes/updates | Settings and region/coverage controls | Implemented settings, themes, checked official release discovery | No production promotion from automation. |
| Secure backup/restore | KiekR encrypted bundle contract is not public | Preset and packet JSON export/import only; no chat/pairing/settings restore | Signer rotation requires clean install and re-pairing; see `TEST-DATA-MIGRATION.md`. |
| Widgets/MQTT | Home widgets and optional MQTT observer | Not implemented | Distinct product gap. |

## Reusable open-source findings

MeshCore firmware is MIT-licensed and provides authoritative flood/direct/zero-hop routing, path return, traceroute, region maps and packet format references. `meshcore_py` is already used on the Pi; MeshCoreKmp and meshcore-rs confirm typed companion command shapes and `LogData` as the all-packet event. H3 is Apache-2.0 and could support future hex coverage without touching radio behavior. The CC0 region/channel catalogs are candidate seed data. No copyleft Java codec was added.

## Conclusion

DualMesh has parity or an equivalent Pi-mediated implementation for the core navigation, messaging, contacts, channels, presets, traffic chips/exports, map overlays, repeater administration (including ACL labels and route SNR/RTT highlights), bots, terminal, background operation and settings surface. It retains unique dual-radio scoping. KiekR-specific gaps are region/coverage server features, exact H3 hex cells, region chips/polygons, MQTT/widgets and a full secure backup contract. None of those gaps can honestly be marked complete from this workstation; the hardware-only acceptance list is in `TESTING.md`.
