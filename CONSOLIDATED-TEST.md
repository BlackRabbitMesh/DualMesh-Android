# DualMesh HUB consolidated test release

## Installation

Use a test phone and a staging Raspberry Pi where available. Download the APK, Pi archive and SHA256SUMS from the same prerelease. In the download directory run `sha256sum -c SHA256SUMS`. Review the included Android APK signer report.

The app keeps package ID `com.dualmesh.hub`, existing databases, preference keys and Android Keystore aliases. Android can preserve these during an in-place update only if the candidate signer matches the installed APK signer. Compare both with `apksigner verify --print-certs` using Android SDK Build Tools. The included report compares against the published Build 7 APK. Install over the working copy only after verifying that its signer matches. If Android reports a signature conflict, keep the working installation and use a separate device or Android user profile with its own installation.

On the Pi, extract the verified archive into a fresh directory. Run `python3 update.py --check`, then `sudo python3 update.py --apply`. If your installation differs from `/home/pi/dualmesh`, supply `--root /path/to/dualmesh` with both commands. Save the backup directory printed by the updater. The services retain their USB assignments, TLS files and existing SQLite database.

In Android Settings, open **Pi connection**, enter the Pi's trusted HTTPS address and retain an existing working pairing or follow the displayed pairing command. In **Pi Terminal**, scroll the terminal shortcut row to **Authorize paired SSH**. Run the displayed command as the intended non-root SSH account. This enrollment uses OpenSSH on port 22, the stock RSA host key file and the account's standard authorized_keys file. Tap **Check authorization**. Subsequent terminal opens can authenticate with the enrolled device key. Existing verified SSH profiles continue to work. Admins can run `./.venv/bin/python pairing.py revoke-ssh DEVICE_ID` as the authorized SSH account to remove only that key. Use `revoke DEVICE_ID` from that account to remove the key and the app pairing together.

## Rollback

On the Pi, use the candidate's extracted updater and run `sudo python3 update.py --rollback /path/to/printed-backup`. Add `--root` for a non-default installation. Revoke an enrolled SSH key before rolling back so the old service cannot leave that OS authorization unmanaged. The updater keeps recorded data in the database. Android normally blocks installing a lower version over a newer production install. Retain the production APK and use a separate test installation if you need an immediately reversible Android test. Do not uninstall the working app to work around a signature mismatch.

## Changelog

- Compose navigation for contacts, discovered channels, device settings, radio preset management, advanced radio controls, and coverage and release links.
- Per-radio controls for identity, advertisements, power, path hash mode, location policy and restart with Pi command readback.
- SSH enrollment added to HTTPS device pairing, local approval for the OS account, encrypted phone key storage and pinned SSH host verification.
- SSH session switching clears prior shortcut and clipboard-selection state, resizes the active shell and caps retained output.
- Added bot rule deletion and per-network response limits and direct reply controls. Added preset import and export, preserved drafts edited during a send, and stopped canceled traffic queries from replacing a newer view.
- Repair-branch CI builds and verifies Android, runs Pi and Android regression suites, captures emulator evidence and packages release checksums.

## Acceptance on your hardware

- Install or upgrade and verify existing messages, drafts, contact aliases, presets, settings, pairing and SSH profiles.
- Power both Heltec V4s over their assigned USB connections. Confirm USA and Philly radio identity, telemetry and persistence after reboot.
- Send and receive channel and private messages on each network. Check ACK and delivery states, notifications, muted conversations and reconnect after unplugging each radio separately.
- Confirm hashtag discovery and scope, then use a spare slot to test installation and readback. Test a reversible change to a preset and radio configuration.
- Watch traffic, inspect raw packets and decoded routes, verify GPS freshness and compare positions and reception paths on the map.
- On a repeater you administer, test login, status, routing and a reversible setting. Verify radio commands and bot replies on each network.
- Enroll SSH, reconnect automatically, check terminal input and control keys, then revoke the authorization and confirm the key fails to reconnect.
- Check coverage with authorized MeshMapper regional credentials. Live uploads are outside this candidate and require a supported ingestion agreement and credentials.
- Test signing against your exact installed APK and rehearse rollback on staging.

The CI emulator uses an isolated HTTPS Pi fixture and a local OpenSSH fixture. It validates application behavior with controlled data. USB and RF operation, field GPS, and your exact Pi SSH configuration require the steps above.
