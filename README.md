# DualMesh HUB · Build 5

1. Download the Android APK, Pi archive and SHA-256 manifest from [Build 5](https://github.com/BlackRabbitMesh/DualMesh-Android/releases/tag/dualmesh-hub-build-5).
2. Verify downloads with `sha256sum -c SHA256SUMS --ignore-missing`. Save your Pi address and previous APK. If Android reports a signing conflict, uninstall the previous app before installing. Uninstall clears phone-only history, settings, credentials and drafts. Pi history remains intact.
3. Use [Pi deployment and rollback](pi/DEPLOY.md). The update preserves the existing service names, database, certificate and USB assignments. Use `python3 update.py --check` before `sudo python3 update.py --apply`.
4. In **More → Settings**, restore the Pi HTTPS address, notifications and location permissions. Use the top-left reception control to open the packet monitor.
5. **More → Pi terminal** opens direct SSH. Verify the fingerprint independently on the Pi, for example with `ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub`. Enter this fingerprint in Android. If sshd negotiates another host key, verify that key on the Pi before trusting it. Saved account credentials use Android Keystore. Forwarded SSH input is sent only to the authenticated SSH session.

The Pi collects traffic continuously. Monitor retention applies to the new packet table and leaves the legacy events database intact for existing mapping consumers. Discovered channels begin muted and do not occupy or change radio slots. Configure a firmware slot explicitly before transmitting on a discovered channel.

## Maps and sources

Street is the default OpenStreetMap basemap. Light and Dark apply visual styling to the same tiles. Terrain uses OpenTopoMap. Preserve each provider’s visible attribution and follow its usage policy. For offline maps, install tiles you are licensed to redistribute or render yourself under `/home/pi/dualmesh/tiles/{z}/{x}/{y}.png`. The app does not bulk-download public tile servers. For attribution and cache terms, see [OSM tile policy](https://operations.osmfoundation.org/policies/tiles/) and [OpenTopoMap](https://opentopomap.org/). The Pi has no integrated MeshMapper uploader, so MeshMapper authentication and upload counters are unavailable.

Preset values come from the [official MeshCore feed](https://api.meshcore.nz/api/v1/config) and [PhillyMesh](https://phillymesh.net/), retrieved November 29, 2026. The preset list preserves published hash sizes as reference. The current Pi validator permits applying supported US-band settings only. Firmware and protocol references include [companion protocol](https://github.com/meshcore-dev/MeshCore/blob/main/docs/companion_protocol.md), [remote CLI](https://github.com/meshcore-dev/MeshCore/blob/main/docs/cli_commands.md), and the pinned [MeshCore Python package](https://pypi.org/project/meshcore/2.3.19/). [KiekR](https://kiekr.app/) and [NOTORYX Connect](https://github.com/TheLogsAreScreaming/notoryx-connect-releases) informed the interface. The command library references [agessaman’s MeshCore bot](https://github.com/agessaman/meshcore-bot/blob/main/docs/command-reference.md). SSH uses [mwiede/JSch](https://github.com/mwiede/jsch) and local [xterm.js](https://github.com/xtermjs/xterm.js) 5.5.0 assets. License text ships with the xterm assets.

## Signing

Create an offline backup of an RSA PKCS#12 signing store with alias `dualmesh`. Use the same strong password for the key and store.

```sh
keytool -genkeypair -keystore dualmesh.p12 -storetype PKCS12 -alias dualmesh -keyalg RSA -keysize 3072 -validity 10000
base64 -w0 dualmesh.p12 | gh secret set DUALMESH_SIGNING_STORE -R BlackRabbitMesh/DualMesh-Android
gh secret set DUALMESH_SIGNING_PASSWORD -R BlackRabbitMesh/DualMesh-Android
```

Run the last command interactively and enter the PKCS#12 password. Alternatively, add both through the repository’s [Actions secrets settings](https://github.com/BlackRabbitMesh/DualMesh-Android/settings/secrets/actions). Keep the store and password out of Git. When these secrets are unavailable CI uses its debug signing fallback. The first release signed with the permanent key needs a clean install. Later releases signed by that same key can update in place.

## Physical hardware checklist

- Verify USB detach/reattach and concurrent USA and Philly reception, signal values and captured packet paths on the two Heltec V4s.
- Send direct, public, and enabled hashtag messages. Confirm ACKs, background notifications, forwarded duplicate detection and per-network channel history.
- Verify authorized guest and administrator repeater operations on an isolated repeater. Confirm readback after changes and independently confirm reboot.
- Check map tile policy, attribution, fallback, phone tracking and real advertised positions.
- Verify SSH against the Pi, including a host fingerprint mismatch, reconnect, key authentication, sudo and Nano.
- Test a real backup, compatibility check, upgrade and rollback on a staging Pi before deploying to a production mesh.
