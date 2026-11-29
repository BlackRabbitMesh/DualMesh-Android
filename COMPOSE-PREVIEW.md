# DualMesh HUB Compose preview

This development branch keeps the Build 7 Android package ID, history database, preference namespaces, and Pi API scopes. The Pi database migration adds a device authorization table and retains existing radio assignments, commands, bot rules, messages, and TLS files.

## Install and pair

Use a staging Pi and a test phone. Download the APK, Pi archive and SHA256SUMS from the same release. On the Pi, unpack and apply the verified archive using the existing service-aware updater.

```sh
(stage=$(mktemp -d "$HOME/dualmesh-compose.XXXXXXXX") && cd "$stage" && base=https://github.com/BlackRabbitMesh/DualMesh-Android/releases/download/dualmesh-hub-compose-preview && curl -fLSsO "$base/SHA256SUMS" && curl -fLSsO "$base/dualmesh-pi-update.tar.gz" && sha256sum --check --ignore-missing SHA256SUMS && tar -xzf dualmesh-pi-update.tar.gz && python3 update.py --check && sudo python3 update.py --apply)
```

Save the updater's backup directory. To roll back, run `sudo python3 update.py --rollback /path/from/updater` from the extracted staging directory. The additive SQLite migration keeps existing and newly recorded history. The Pi must present a trusted HTTPS certificate that matches the hostname or IP address you use.

Verify the Android APK using `sha256sum --check --ignore-missing SHA256SUMS`. If the installed APK uses a different signing certificate, keep it installed and use a separate test phone or emulator. Android will refuse the update across signing keys.

In the app, open **Settings → Pi connection**. Enter the existing Pi address and request pairing. From the Pi console, run the exact approval command shown on the phone as the Pi user who owns the deployment. The request ID is an approval reference. The phone's credential stays in Android Keystore-backed storage. The dialog checks for approval automatically.

The Pi checks the device credential on every administrative request. The credential persists across restarts and can be independently revoked. To revoke a lost phone from the Pi console, run `./.venv/bin/python pairing.py list`, check the device ID, and run `./.venv/bin/python pairing.py revoke DEVICE_ID`. Re-pair an intentionally revoked phone to restore access.

## Optional service discovery

If Avahi is available, advertise `_dualmesh._tcp` on the Pi. Use the hostname on your trusted HTTPS certificate in the TXT record. An advertisement only makes the address selectable. Pairing still requires HTTPS verification and local approval.

```sh
avahi-publish-service "DualMesh HUB" _dualmesh._tcp 8080 "hostname=your-pi.local"
```

## Scope

- Compose owns the launcher and the primary Chats, Nodes, Map, My Nodes and Settings destinations. The existing Android SSH terminal and several advanced management paths are reused during the migration.
- Mesh actions carry an explicit USA or Philly scope. The combined dashboard does not send a message without a specific conversation radio.
- The Pi update protects API writes that previously accepted anonymous clients. Retained legacy server credentials still authorize valid legacy requests. Build 7 clients that sent requests without Authorization need the original Pi server for rollback.
- The terminal uses a saved, verified profile for the Pi address when exactly one is available. Initial SSH setup and OS permissions remain separate from app pairing. The connection page can generate an SSH key on the phone and display its public half for the Pi account owner to authorize. A successful verified connection stores the private key in the encrypted device vault if saving is enabled.
- Automatic installation into the Pi account’s authorized_keys file, authorized MeshMapper uploads and full reference parity are not covered by this preview.
- Use official OpenFreeMap vector styles and on-map attribution. [OpenFreeMap integration documentation](https://openfreemap.org/quick_start/)
- The official KiekR v0.8.2 Beta package was inspected for architectural dependencies. No source license for adapting the app was verified. [KiekR official release](https://kiekr.app/)
