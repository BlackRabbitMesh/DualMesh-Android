# Architecture

The shipped product is a native Android client for a Raspberry Pi HUB. The Pi owns the mesh radios, the authoritative database, and all RF side effects. The phone renders data and sends operator actions over authenticated HTTPS. The phone does not pair directly with a Heltec companion over BLE.

```text
Android (ComposeActivity + services)
    | HTTPS 10.109.146.5:8080, bearer pairing token
    v
Raspberry Pi Flask API (pi/dashboard.py)
    | sqlite3 dualmesh.db + serial companions
    v
Heltec V4 USA + Heltec V4 Philly (USB)
```

## Android modules

- `ComposeActivity.kt` is the launcher and owns Compose navigation, tab content, message entry, and radio/reception header.
- `ComposeData.kt` defines `Dashboard`, `MeshRepository`, and `MeshViewModel`. It polls `/api/monitor`, `/api/reception`, `/api/sync/<radio>`, and `/api/admin/session`, and computes `piReachable`. It persists drafts, favorites, mute preferences, and queued message IDs.
- `ComposeAdministration.kt`, `ComposeDeviceSettings.kt`, `ComposeDiscovery.kt`, `ComposeTerminal.kt`, and `ComposeTools.kt` implement presets, channels, repeater administration, device settings, discovery, SSH terminal, and utilities.
- `HubClient.java` performs HTTPS requests with timeouts, response-size limits, bearer tokens, and stale GPS rejection. `HubStore.java` and `Conversations.java` maintain local history and identity resolution.
- `MeshService.java` is a sticky foreground service that polls both radios, raises notifications, and retries with bounded backoff. It stops itself when background messaging is disabled or the Pi credential is missing. `BootReceiver.java` restores the service only after boot or package replacement when a paired credential still exists and messaging is enabled. `TrackingService.java` queues GPS fixes in SQLite and uploads through `HubClient`.
- `HubApplication.kt` connects stored credentials to `HubClient` and `DevicePairing`. Pairing credentials are stored through Android Keystore helpers in `PiCredentials.java`.
- `OfficialUpdates.java` and `UpdateApkProvider.java` implement checked, repository-restricted update discovery.

## Pi modules

- `pi/dashboard.py` serves the HTTPS API, GPS ingest, and the HTML dashboard; it installs `messaging` and `live_map` routes.
- `pi/pairing.py` approves, revokes, and validates device tokens.
- `pi/collector.py` and `pi/monitoring.py` read the two USB companions and publish events to SQLite.
- `pi/messaging.py`, `pi/bot_library.py`, `pi/repeater.py`, and `pi/presets.py` implement messages, contacts, bots, repeater operations, and radio presets.
- `pi/traffic.py` and `pi/live_map.py` expose packet history, observed nodes, coverage reads, and map tiles.
- `pi/update.py` and `pi/release_update.py` handle staging Pi backup, compatibility check, install, and rollback. They are never run by this development environment.

## Data and failure semantics

- Every request is scoped to a Pi origin and radio name (`USA` or `Philly`). The combined inbox is a view over both scopes, not a merged identity.
- `piReachable` is true if any of monitor, reception, sync, or authenticated session calls succeeded. It is false only when every transport fails or is unavailable.
- When the Pi is unreachable, retained radio readings are labelled `Pi connection unavailable` / `Status unavailable`; they are not presented as live telemetry.
- A revoked or rejected pairing token clears local credentials and stops background messaging. `ComposeActivity` and `BootReceiver` restart `MeshService` only while a pairing exists and background messaging is enabled; `MeshService` independently refuses to poll without that state.
- UI sync uses preview mode only while `mesh_enabled` and a credential exist. Without a service owner it applies events itself, so the chat list cannot remain frozen after revocation or a stop.
- Changing the Pi origin stops `MeshService`. An in-flight poll aborts before applying, notifying or reporting success once the saved origin changes.
- Channel messages require a readback-confirmed name for the target slot; slot 0 is the built-in Public channel. A missing private slot is rejected before queueing and again before claim, so a radio reset cannot send into an unconfigured slot.
- Hidden contacts remain visible for contact settings but cannot open a new private conversation from node detail; retained chats remain writable.
- GPS fixes older or newer than 29 seconds are dropped before queueing. The queue is cleared when the Pi origin changes, and all posts use the shared HTTPS client.
- The map has explicit `Online`, `Pi tiles`, `Mesh only`, `Satellite`, and `Light` base layers plus a coverage-halo overlay derived from filtered receptions. Pi tiles use the validated paired origin and the Pi's local `/tiles/{z}/{x}/{y}.png` route; external basemap tiles are read-only and no observation upload is performed by the phone.
- The HTTPS client trusts user-added CAs on Android so the test phone can trust the Pi certificate. This is a deployment choice, not a blanket disablement of certificate validation.

## Build and release boundaries

`app/build.gradle` defines `sideBySide` with application ID suffix `.test`. The TEST build must be signed with the dedicated key and checked against `expected_test_signer_digest` in `tools/comparison_manifest.json`. Production signing is separate and unaffected by TEST rotation. The development workflow publishes to the manifest-pinned `development_test_release_tag` as a prerelease; it does not promote production. Publishing is limited to `dualmesh-hub-development`, and the workflow creates a release only: it never uploads, edits, retargets or clobbers an existing release. The operator-approved rotation sets that tag to `dualmesh-hub-development-test-rotated`, creates a new release and preserves the older prerelease. A one-time bootstrap mode verifies a clean install when the signer changes; later releases bump the tag to `dualmesh-hub-development-test-rotated-1`.

The legacy Flutter code on `dev` and the MeshMapper queue model there are historical reference only. Any future opt-in MeshMapper contribution must be disabled by default and must not be activated from this repository's automation.
