# DualMesh HUB native interface testing

This Android branch keeps Build 7's Pi API, database, and production release. Use the existing Build 7 Pi installation. Compare APK signing certificates before attempting an in-place installation. If Android reports a different signer, use a separate test device to retain the production installation and local data.

## Reference comparison

| Area | Build 7 screenshot finding | Native interface implementation to verify |
| --- | --- | --- |
| Chats | Repeated network and channel controls push down the list. | A single toolbar, collapsible search, overflow actions, one segmented filter and flat conversation rows. |
| Conversations | Small messages inherit the same bordered card treatment as management pages. | The composer and message surface have distinct shapes and the existing history and delivery states stay visible. |
| Nodes | Type filters sit behind another control and each contact is boxed. | Inline category selection, flat role avatars, right-aligned signal and favorites. |
| Repeater | Password and several login commands remain permanently visible. Most functions are listed as buttons. | Compact identity, persistent tabs, credentials in a sheet and separate advertisement, routing, ping, neighbour and region groups. |
| Map | Street tiles show in dark mode and six controls stack along one edge. | Theme-matched default tiles, primary bottom controls, secondary top layer controls and Pi overlays. |
| My Nodes | Two long tables bury radio identity and configuration actions. | One identity-first dashboard at a time, explicit radio selection, advertisement access and grouped telemetry. |
| Radio | Preset chooser is below the radio fields. | Current values, automatic preset matching and searchable presets precede proposed settings. |
| Live Traffic | Raw text summary and separate action buttons. | Native toolbar actions, per-radio telemetry summary panels, route labels and colored detail cards. Clearing the display leaves the Pi archive intact. |
| Settings | Unrelated controls share a page and theme uses a generic dialog. | Grouped destination rows for Pi connection, appearance, notifications, GPS and tools. |
| Bots and SSH | Bot command library is a modal and saved SSH profiles sit inside the connection form. | Searchable full-page library and dedicated saved SSH profiles with the original host-key verification. |

The supplied screen sheets are comparison references only. They are not embedded in the application or redistributed with this review. Use the connected emulator ZIP to inspect both themes and the compact, standard and wide captures. The emulator uses clearly labeled synthetic data. Physical USB and RF operation remain device checks.
