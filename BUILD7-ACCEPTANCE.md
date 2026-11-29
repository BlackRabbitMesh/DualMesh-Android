# Build 7 acceptance checklist

This checklist covers the scope visible in the Build 7 request. The full master checklist was provided after the first candidate. This file records section-level evidence and open work. Each section separates implementation evidence from release acceptance.

| Area | Evidence and remaining acceptance |
| --- | --- |
| 1. Interface | Full-screen repeater and radio detail pages implemented. The entire interface replacement, bottom-sheet audit, and screenshots for every page remain open. |
| 2. Dual radios | Build 6 independent collectors and automatic recovery retained. Verify concurrent USA and Philly reception and disconnect/reconnect on physical USB companions. |
| 3. Direct reception | Build 6 per-radio indicators and reception lists retained. Compare identified last hops against known repeaters and test identifier collisions on air. |
| 4. Traffic | Verify filters, retained history and export across both networks. Encrypted packets require valid keys. Inspect decoded message and path handling with real traffic. |
| 5. Hashtag discovery | Build 6 passive discovery retained. Verify candidates on both networks, muted defaults, and preservation of history when a slot is reused. |
| 6. Chats and nodes | Exercise direct, room, public and hashtag messaging, ACKs, notifications, search, drafts and contact management. Full redesign pending. |
| 7. Maps and GPS | Existing map and GPS retained. Verify tile fallback, clustering, map attribution and live phone position. |
| 8. Repeater administration | Full-screen Network, State, Console and Radio tabs added. Validate guest/admin access and command readback on firmware. Unified remote editor and richer confirmed state still open. |
| 9. Radios and presets | Shared manual radio editor and local and remote preset matching added. Physical confirmation remains open. Verify permanent readback and temporary settings on devices. |
| 10. Bots | Existing Pi-hosted handlers retained. New healthcheck uses per-radio collector freshness. Solar uses timestamped NOAA F10.7 observations. Verify enabled templates, rate limiting, weather configuration and stale data handling. |
| 11. Terminal and authentication | Saved SSH profiles use the existing encrypted credential store. The first-connection flow shows the presented key for explicit verification before authentication. Verify password and key authentication, host pinning, reconnect, Nano and sudo. Verify existing Pi admin token survives an upgrade. |
| 12. MeshMapper and release | Independent authenticated coverage reads added. Both-radio upload integration remains open. Persistent signing requires repository secrets. Release acceptance includes migration, rollback, Android and Pi tests, emulator captures, checksums, package installation and a GitHub prerelease. |
