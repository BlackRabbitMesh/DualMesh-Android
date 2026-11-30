# KiekR and DualMesh functional inventory

KiekR's [public documentation](https://kiekr.app/docs/) describes behavior that can be gated by a connected radio or an optional service. The checked-in crawler and each build's comparison report record what was actually reachable in that environment. The table below is a source and documentation comparison.

| Area | KiekR documented behavior | DualMesh HUB TEST implementation | Verification boundary |
| --- | --- | --- | --- |
| Radio connection | Direct Bluetooth pairing with a MeshCore companion | HTTPS pairing to a Pi that services two independent USB companions | ADB can capture the Android UI. Direct BLE pairing and simultaneous USB/RF require physical equipment. |
| Identity and history | History grouped by locally connected radio identity | Histories scoped to Pi origin and USA or Philly, with a combined network view | Fixture verifies populated scope views. Identity switching is a distinct workflow. |
| Messages and channels | Channel and direct conversations | Channel and direct chats, drafts, delivery status, channel slots, hashtag discovery | Observe UI and verify a fixture outbox separately from RF delivery. |
| Contacts and paths | Contact history, manual path control and default region controls | Node catalog, favorites, contact aliases, repeater route actions and reported region tree | Supported changes depend on target firmware. |
| Traffic | Live radio observation | Pi archive, live monitor, packet detail, decoded text and observed route where available | Emulator values come from the seeded Pi fixture. |
| Map and GPS | Hex coverage and optional community-map contribution | Local GPS overlay, observed nodes and packet routes, configured regional coverage reads, `Online`/`Pi tiles`/`Mesh only` base layers | Community coverage contributions and live MeshMapper uploads remain outside the current implementation. Pi-local tiles use the validated paired origin and are never uploaded by the phone. |
| Repeater management | Diagnostics, CLI, ping and traceroute | Pi-mediated RF administration, command console, neighbor reads and radio setting controls | Real repeater login and write acceptance require a test repeater. |
| Widgets and MQTT | Home-screen widgets and optional MQTT observer | No corresponding Android widget or MQTT observer UI in this source revision | These are distinct product gaps for future work. |
| Automation and administration | KiekR operator tooling centers on its connected companion and repeaters | Pi bot policies, preset management and interactive Pi SSH | These should remain in DualMesh even without equivalent KiekR screens. |

The first emulator run opened the supplied KiekR APK at its Community rules agreement. The crawler recorded that screen and did not agree on the operator's behalf. The resulting comparison has no verified evidence for KiekR's interior screens. For a connected-device pass, open KiekR, review the agreement yourself if prompted, pair the radio, and run the Windows capture.

DualMesh's broad emulator pass recorded the existing TEST APK and its signed in-place upgrade. It confirmed 24 of 25 route markers on the first pass. The focused audit verified that the remaining marker, Restart radio, appears after scrolling the radio-controls page. The upgrade's pairing hierarchy still showed the saved pairing.

- [Broad before-and-after comparison](https://github.com/BlackRabbitMesh/DualMesh-Android/releases/download/dualmesh-hub-test-comparison-1/comparison.md)
- [Focused radio-controls and KiekR launch audit](https://github.com/BlackRabbitMesh/DualMesh-Android/actions/runs/46316937511)

Use the comparison report's captured screen inventories, bounding boxes and palette samples to review UI groupings and find navigation gaps. Font family and size need a visual review. A missing control can also be a permission prompt, connection state, localization difference or a selector gap.
