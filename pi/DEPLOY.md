# DualMesh Pi deployment

For the signed community TEST build, start with [TEST installation, pairing, privacy and rollback](../DEVELOPMENT-TEST.md). The numbered instructions below describe the existing deployment and compatibility checks. The Build 4 to Build 7 sections retain context for operators running those versions.

## Current HTTPS trust and device access

Use a staging deployment with a certificate whose subject alternative name covers the server name or IP configured in the app. Keep the server on a private LAN or VPN. Standard pairing protects authorized writes and management operations, while some read endpoints remain available to LAN/VPN clients.

Run pairing operations from the deployed directory, such as `/home/pi/dualmesh`, as the deployment account. Confirm the request ID from the phone before approving. For SSH authorization and revocation, use the account that owns the SSH keys.

```sh
./.venv/bin/python pairing.py list
./.venv/bin/python pairing.py approve DEVICE_ID
# Run only after requesting SSH access from the paired TEST app.
./.venv/bin/python pairing.py authorize-ssh DEVICE_ID
# Remove managed SSH authorization and revoke the device.
./.venv/bin/python pairing.py revoke DEVICE_ID
```

The current TEST app uses a paired device credential for Pi commands. Keep the existing server encryption file protected and in place across updates. Avoid sharing application data, exported packet captures, or logs containing operational details. Use the original production APK and its compatible Pi software if you need to return to that configuration.

## Raspberry Pi

This is an in-place update for the existing DualMesh Pi deployment exported with the project. Keep the existing MeshCore companion firmware, local HTTPS certificate, and the service that writes mapped packets. Use a private LAN or VPN as before. The supplied dashboard and messaging endpoints are reachable by clients that can reach the Pi server.

1. From a temporary directory on the Pi, extract the update with `tar -xzf dualmesh-pi-update.tar.gz`.
2. Run `python3 update.py --check`. The updater expects the two existing systemd units, the existing database and TLS files, and MeshCore 2.3.19 in the Pi virtual environment. If you need to restore the dependencies from the supplied export, run `/home/pi/dualmesh/.venv/bin/python -m pip install -r requirements.txt` as the deployment owner.
3. Run `sudo python3 update.py --apply`. Record the printed backup directory. The updater takes a consistent SQLite backup, retains current data and certificates, and reads the deployed USA and Philly USB assignments into `radios.json`.
4. Verify the dashboard, map, and both network statuses. Use `journalctl -u dualmesh.service -u dualmesh-dashboard.service -n 100` for startup and serial errors. Keep both devices in MeshCore companion USB mode with their existing per-network radio settings.

## Android

Install `DualMesh-HUB.apk`, set the Pi HTTPS address in Settings, and allow notifications for background messages. If HTTPS uses a local CA, install the trusted CA on Android and use the address listed in the server certificate. Grant precise location and tap Start GPS when mapping.

The CI APK is debug-signed. Android requires a matching signer for in-place app updates. If Android reports a signature conflict, retain the previous APK and export any data you need before uninstalling the old app and installing this one. Messages and bot rules live on the Pi.

## Rollback

Run `sudo python3 update.py --rollback /home/pi/dualmesh/.dualmesh-backup-<timestamp>` using the exact directory printed by the updater. This restores the previous files and restarts the original units. The database changes are additive and the rollback keeps newly collected history. If recovering from a damaged database, stop both DualMesh units and any other database writers, save the current database with SQLite's backup command, and restore the snapshot from the backup directory while all writers stay stopped. Preserve the original database ownership and restart the services. On Android, reinstall the previously saved APK after removing the new app if the signer or Android version check requires it.

## Hardware checklist

- With both Heltec V4 units connected, verify their physical USB identities match USA and Philly. Reboot and verify the assignments persist.
- With a peer on each network, send and receive channel messages and private messages. Verify private ACK and timeout, and channel submission status. Confirm no cross-network messages or contacts.
- Advertise a peer, rename it locally, hide and restore it. Configure a bot per network and trigger it with the phone disconnected. Test repeats and a channel restriction.
- Unplug one radio and confirm the other stays online. Plug it back in and verify it reconnects and handles queued messages.
- Lock the Android screen and verify message notifications. Interrupt Wi-Fi and verify reconnect and history without duplicate notifications. Start GPS and confirm fresh fixes appear on the map after internet or LAN loss.
- Confirm mapped packet markers, network filters, and the dashboard still work. Rehearse rollback on a staging Pi where possible.

## Build 4 extensions

The Build 4 update provides radio telemetry, additional contact observations, bot activity, and channel slot information. Existing Build 3 clients can continue using the original endpoints. Bot responses have a 30-second per-network cooldown and a maximum of eight per ten minutes per network, alongside repeat suppression.

Radio and channel writes are disabled until the deployment owner provisions a token. On the Pi, run the following as the account that owns the deployment directory. Keep the token private and enter it when Android asks for confirmation.

```sh
cd /home/pi/dualmesh
(umask 077; set -C; openssl rand -hex 32 > radio-admin.token)
```

Before retrying a change marked unconfirmed, inspect the radio's current values. The collector never automatically reapplies commands after a restart. The rollback utility restores the previous code and keeps the additive database changes. Remove the token file if you want to disable remote configuration.

## Build 5

The same `--check`, `--apply` and `--rollback` workflow applies. Build 5 also installs an official-release downloader. After installing Build 5, run `python3 /home/pi/dualmesh/release_update.py --check` to stage the newest official release, verify SHA-256, safely extract, and run compatibility checks. To apply, use `sudo python3 /home/pi/dualmesh/release_update.py --apply` and type `INSTALL` at the prompt. Use `--rollback <backup-directory>` to restore the chosen backup. The Android terminal’s Pi management shortcuts use authenticated SSH. The web API has no operating-system shell endpoint.

Repeater commands require both the existing radio admin token and repeater credentials. Credentials are sealed while queued and discarded when a worker starts. A timeout or reboot submission is unconfirmed until independent radio verification. Changes are sent once. Unsupported commands remain unavailable.

To enable use of the NWS weather template, set `DUALMESH_WEATHER_FORECAST_URL` for both collector and dashboard to a legitimate `https://api.weather.gov/gridpoints/OFFICE/X,Y/forecast` URL for your area and restart those services. Templates are initially disabled, including weather. Existing literal bot rules remain unchanged.

## Build 7 candidate coverage and solar

To enable on-demand MeshMapper coverage, supply regional read-only integration keys through the dashboard service environment as `DUALMESH_MESHMAPPER_USA_KEY` and `DUALMESH_MESHMAPPER_PHILLY_KEY`. Use a root-protected systemd environment file and restart the dashboard service. The Android coverage screen requires Pi administrator authentication. The Pi caches each network's response for fifteen minutes. External uploads require a separate supported submission contract. [MeshMapper Coverage API](https://wiki.meshmapper.net/coverage-api/)

The solar bot reads the [NOAA SWPC 10.7 cm flux summary](https://services.swpc.noaa.gov/products/summary/10cm-flux.json) while the template is enabled. It rejects stale or future observations.

## Offband preset data license

MIT License

Copyright (c) 2026 Offband

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.

For current bot weather, configure `DUALMESH_WEATHER_STATION_USA` and/or `DUALMESH_WEATHER_STATION_PHILLY` with your chosen NWS station IDs in both service environments. The collector caches timestamped observations. `!forecast` continues to use the configured grid-point forecast, which `!weather` also uses when no station is configured for that network. [NWS observations documentation](https://www.weather.gov/documentation/services-web-api)

For location arguments, set `DUALMESH_WEATHER_PLACES_USA` and `DUALMESH_WEATHER_PLACES_PHILLY` in both Pi service environments. Each value is a JSON object of local aliases and approved NWS sources. For example, `{"Airport":{"station":"KPHL"}}` allows `!weather Airport` on that network. Add a `forecast` field with the exact NWS grid-point forecast URL to enable `!forecast Airport`. Location lookups run from a bounded background cache. Mesh messages cannot supply URLs or trigger requests.


### Optional community bot data sources

Configure only the networks that should use external data. Set the same values in the collector and dashboard services. Use `DUALMESH_BOT_LOCATION_USA` or `DUALMESH_BOT_LOCATION_PHILLY` with a fixed `latitude,longitude` value for `!sun`, `!moon` and `!alerts`. The Pi's background worker requests solar and lunar data from USNO and weather alerts from NWS. The configured coordinates are sent to those providers. Choose a public reference point if the site's exact position is private. A mesh message cannot supply a provider URL or change this location.

Set `DUALMESH_WEATHER_STATION_USA` or `DUALMESH_WEATHER_STATION_PHILLY` for temperature observations. Set `DUALMESH_WEATHER_FORECAST_URL_USA` or `DUALMESH_WEATHER_FORECAST_URL_PHILLY` to override the shared forecast URL per network. Unavailable observations remain explicitly unavailable. Test these sources on the staging Pi before enabling their templates.
