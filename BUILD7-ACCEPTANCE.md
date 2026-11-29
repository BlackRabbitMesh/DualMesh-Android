# Build 7 acceptance record

This candidate starts at Build 6 commit `84834b6`. The acceptance record follows the supplied master checklist. The candidate branch produces test artifacts and has no publish permission. All open release gates must close before promoting the candidate to the integration branch and publishing Build 7.

| Master section | Candidate evidence | Open acceptance |
| --- | --- | --- |
| 1. Complete User Interface Overhaul | Original DualMesh styling, established dark and light palettes, full-screen reception, radio, repeater and coverage pages. | Whole-app redesign, bottom sheets, keyboard and navigation regression on every page, and Galaxy Ultra layout verification. |
| 2. Dual-Radio Management | Independent USA and Philly collectors, stable USB paths, reconnection, and separate signal observations retained. | Physical dual-radio and disconnected-phone tests, complete supported telemetry, and a verified regional capability model beyond the current US profile. |
| 3. My Nodes and Radio Configuration | Shared editor, unit labels, local matching against actual radio settings, maintained MeshCore and Offband catalogs, offline Pi cache and refresh. USA, Southern California, Philly Mesh, Arizona, OKI-Mesh and QueenCityCon have published sources. | Dedicated complete My Nodes pages, settings dropdowns, one-screen preset integration and end-to-end verification of every device setting. |
| 4. Complete Repeater Administration | Full-screen Network, State, Console and Radio panels. Common radio editor, documented readback parsing, and matching from actual settings. Verifies persisted settings separately from application after reboot. | Dedicated session management, secure saved repeater profiles, complete routing/regions/neighbor UIs, graphs, temporary-duration controls, and firmware validation. Some ACL operations require serial access. |
| 5. Direct Reception and Packet Monitor | Independent reception pages show attributed last hop, RSSI/SNR, age and expandable history. Sort by age, RSSI or name. Existing Pi packet history and timing retained. | Full traffic screen redesign, routes visualization and comprehensive on-air packet fixtures for all supported payloads. Encrypted content requires valid keys. |
| 6. Channels and Automatic Hashtag Discovery | Retained Build 6 passive discovery, default candidate set, slot generation and archive isolation. | Verify both radios with live hashtag traffic, historical rescans, notification preferences and all channel management interactions. |
| 7. Messaging and Node Management | Existing Pi-synchronized direct and channel chats, ACK states, combined inbox, drafts and contact filtering retained. | Whole messaging and node redesign, forwarding, full-screen contact management and end-to-end notification and upgrade testing. |
| 8. Complete Dynamic Bot System | Disabled-by-default Pi templates retained. Dynamic ping uses available reception metadata. Solar uses timestamped NOAA F10.7 observations. Healthcheck uses per-radio collector freshness. Added forecast alias, battery telemetry and per-network info text. | Separate current weather, actual Pi uptime, neighbors, argument-aware location, preview/testing UI, full route provenance, private replies, channel-name controls and configurable rate limits. Verify responses on air. |
| 9. Maps, GPS and MeshMapper Integration | Existing GPS and map fallback, separate regional coverage reads with read-only keys, cached results and an authenticated phone page. | The official upload contract and authorization for an external observer are unverified. No upload queue is enabled. Geographic route, timed GPS and disconnected-network regression remain open. |
| 10. Raspberry Pi Terminal and Authentication | Saved SSH profiles keep passwords and keys in the Keystore-backed store. First connection displays the presented key for verification before credentials are sent. Existing Pi token and repeater separation retained. | Verify SSH keys, reconnect, sudo, Nano, trust revocation and saved profile use on a real Pi. Pi admin pairing and revocation remain to be exercised end to end. |
| 11. Raspberry Pi Server, Reliability and Data Management | Additive schema migration and a staged Build 6 apply and rollback preserved certificate, radio assignments, history and bot rule using SQLite and simulated services. The Build 6 downloader accepts the candidate bundle shape. | Staging Pi service startup and reboot, serial concurrency under load, log and storage growth checks, and full data-preservation acceptance against a deployed database. |
| 12. Testing, Verification and Release | Candidate workflow builds the APK and Pi package and runs the Pi, Android and emulator checks. The local Pi suite and map fallback checks pass. Existing releases and default branch remain preserved. | Every redesigned screen needs capture and validation. Persistent signing needs repository access, and the Build 6 debug signer is unavailable. Full regression, acceptance and prerelease publication are open. |

## Reference and access

- Interface and monitoring references. [KiekR](https://kiekr.app/) · [NOTORYX Connect](https://github.com/TheLogsAreScreaming/notoryx-connect-releases)
- Radio configuration and published presets. [Offband radio guide](https://docs.offband.org/app/guides/radio-settings/) · [Offband configuration profiles](https://github.com/OffbandMesh/config-profiles)
- Repeater radio readback format. [MeshCore CommonRadioPrefs](https://github.com/meshcore-dev/MeshCore/blob/main/src/helpers/CommonRadioPrefs.cpp)
- MeshMapper Coverage credentials authorize read queries. Upload authorization requires a supported external submission contract and approved credentials. [Coverage API](https://wiki.meshmapper.net/coverage-api/) · [Third-party forwarding API](https://wiki.meshmapper.net/app_third_party_api/)
- Repository Actions secrets public-key access returned HTTP 403. A repository administrator must configure the release signing secrets using the existing signing procedure. [Signing setup](README.md#signing)

## Candidate continuation

- **Implemented and tested** · Pi uptime uses the kernel uptime, and authenticated preview exercises the same reply renderer and byte limit without adding an outbox entry.
- **Implemented but awaiting physical verification** · The radio editor has named choices and preset search. Bot rule editing uses cached channel names where available. Neighbor responses report attributable recent observations.
- **Blocked by an external dependency** · Live MeshMapper submission requires an approved ingest contract and credentials. Persistent signing requires a repository administrator and a backed-up signing key.
- **Incomplete** · The full redesign, comprehensive per-item acceptance, all remaining repeater/bot workflows, and capture for every nested page remain open. The table above identifies gaps by master section.

[Signing steps and physical procedure](BUILD7-VERIFICATION.md)
- **Implemented and tested** · Repeater login reports the firmware-authenticated role without sending a CLI command. The Pi credential lookup rejects an operation prepared for a different active Pi address.
- **Implemented but awaiting physical verification** · Repeater credentials can be saved or cleared per Pi, network, and public key. Temporary settings use the same radio editor with an explicit 1–30 minute duration and confirmation.
- **Implemented and tested** · Network-specific bot rate limits require Pi administration and preserve existing defaults. Compact shared rows now carry the same visual treatment across list screens. The emulator capture includes light and dark at the same standard viewport.

## Resumed candidate

- **Implemented and tested** · Live Traffic search covers packet IDs and resolved aliases. Direct bot replies default to disabled, require an explicit authenticated policy update, and use the same duplicate and rate controls as channel replies. The simulated collector test verifies exact sender resolution, network isolation, and rejection of CLI responses.
- **Implemented but awaiting physical verification** · The contact details screen is now full-screen with copy, message, map and save actions. Forwarding creates a reviewable draft on the active network without overwriting a saved draft. The terminal follows the app theme.
- **Incomplete** · Comprehensive on-device redesign and per-item verification, connected emulator capture of all nested screens, and remaining firmware-specific management workflows are still open.
- **Implemented and tested** · Local node name and coordinates require confirmation and firmware readback. Flood advert uses the firmware flood flag. The collector tests cover a mismatched name and advert submission.
- **Implemented but awaiting physical verification** · Both USB radios have a full-screen management entry with preset, channel, identity, position, power and advertisement operations scoped to the selected radio.
- **Implemented and tested** · Adding a discovered hashtag to an empty slot now checks both cached state at queue time and live firmware state immediately before the write. The regression fixture verifies that a newly occupied slot is preserved.
- **Implemented but awaiting physical verification** · Packet details show each observed hop in order with decoded content and expandable hex. Discovered channel history and preferences have a full-screen view.
- **Implemented but awaiting physical verification** · Channel list and editor are full-screen and distinguish confirmed firmware slots from unavailable ones. Settings clearly distinguishes the appearance and connection page from navigation, and switching Pi address clears the unlocked in-memory credential.
- **Implemented and tested** · Current-weather state is network-scoped, tied to NWS observation time, and withheld after two hours. The separate forecast template remains available where configured.
- **Implemented but awaiting physical verification** · SSH host trust can be cleared per endpoint, including copies stored with saved profiles. The next connection requires independent fingerprint verification.
