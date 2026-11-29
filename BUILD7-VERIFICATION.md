# Build 7 signing and hardware verification

## Configure persistent APK signing

1. Sign in to GitHub as an administrator of `BlackRabbitMesh/DualMesh-Android`. Open **Settings → Secrets and variables → Actions**.
2. If an existing compatible signing store is available, verify its certificate against the installed APK with `apksigner verify --print-certs`. The workflow expects a PKCS#12 store with the alias `dualmesh` and the same key and store password. Preserve the original signing key while adapting its container or alias.
3. If no compatible key is available, create a permanent key on a trusted computer. Back up the resulting store and its password separately.

   ```sh
   keytool -genkeypair -keystore dualmesh.p12 -storetype PKCS12 -alias dualmesh -keyalg RSA -keysize 3072 -validity 10000
   ```

4. Set the two repository secrets. The second command reads the password interactively.

   ```sh
   base64 < dualmesh.p12 | tr -d '\n' | gh secret set DUALMESH_SIGNING_STORE -R BlackRabbitMesh/DualMesh-Android
   gh secret set DUALMESH_SIGNING_PASSWORD -R BlackRabbitMesh/DualMesh-Android
   ```

5. Run **Verify DualMesh integration** on `dualmesh-build-7`. Confirm the package contains the release-signed APK and compare its certificate digest with the key you backed up. Test installation over a previous APK signed by that same key.
6. A different signer requires a one-time clean install. Back up phone-only settings and drafts before uninstalling. The Pi database and credentials on the Pi are unaffected by an Android uninstall.

## Physical verification sequence

1. Back up the staging Pi and note both stable USB assignments. Apply the candidate using the documented staging update workflow. Check that the two systemd units start and that the certificate, contacts, messages and rules persist.
2. Attach both Heltec V4s. Confirm independent USA and Philly reception, then unplug each radio in turn. Verify recovery without interrupting the other session. Repeat with the phone disconnected.
3. Send a direct message and a channel message on each network. Check ACKs, retry, background notifications, and passive hashtag discovery. Verify that changing a channel slot preserves its old history.
4. Read both radio configurations. On an isolated test network, apply a known lawful preset to one radio, verify readback, and restore it. Check that the other radio stays unchanged.
5. Use an authorized repeater. Check guest and administrator behavior, readback, and path telemetry. Keep physical access and the original settings available for recovery.
6. On the phone, verify fresh GPS and stale-fix handling, both themes, and the terminal using host verification, a saved profile, a private key, sudo and Nano.
7. Roll back on the staging Pi. Check that messages recorded after the upgrade remain present and both collectors resume.

## Stage a candidate from GitHub Actions

1. From the candidate workflow run, download and unzip the **DualMesh-integration** artifact. It includes `DualMesh-HUB.apk`, `dualmesh-pi-update.tar.gz` and `SHA256SUMS`.
2. Verify the files together with `sha256sum -c SHA256SUMS`. Treat a mismatch as a failed download.
3. Copy the Pi update archive and checksum file to a staging Pi. Verify the archive again. Extract into a new directory, then run the checks and apply the update.

   ```sh
   sha256sum -c SHA256SUMS --ignore-missing
   mkdir build7-stage
   tar -xzf dualmesh-pi-update.tar.gz -C build7-stage
   cd build7-stage
   python3 update.py --check && sudo python3 update.py --apply
   ```

4. Save the printed backup path. To roll back, run `sudo python3 update.py --rollback "$BACKUP_PATH"` from the extracted directory with `BACKUP_PATH` set to that exact path.
5. Install the candidate APK on a test phone or emulator. If the signing certificate differs from the installed app, use a separate test device to preserve that app's local data. Configure the same staging Pi HTTPS address on the test installation.

## Route and observer checks

- In the repeater Network tab, read the stored companion route first. Try discovery, then set a known manual path on an isolated test network. Compare the reported hash width and path bytes with firmware readback. Restore flood routing when finished. An unknown or ambiguous hop must break a line on the map.
- Before changing region settings, read the exact region name. After the change, check the returned forwarding readback. Save region changes separately. Confirm ACL changes on the serial console.
- For MeshMapper fixed-site publication, obtain the regional observer code and approved device-signing identity for each actual observer from the regional administrator. A mobile observation workflow requires an approved submission contract. Configure read-only keys through the Pi environment for coverage displays. Keep signing material and API keys off GitHub issues and out of messages. [MeshMapper observer onboarding](https://wiki.meshmapper.net/mqtt-main/)

## Install the GitHub prerelease on a staging Pi

Run this as the Pi user. Keep the printed staging and backup paths for rollback.

```sh
(stage=$(mktemp -d "$HOME/dualmesh-build7.XXXXXXXX") && cd "$stage" && printf 'Staging directory: %s\n' "$stage" && base=https://github.com/BlackRabbitMesh/DualMesh-Android/releases/download/dualmesh-hub-build-7 && curl -fLSsO "$base/SHA256SUMS" && curl -fLSsO "$base/dualmesh-pi-update.tar.gz" && sha256sum --check --ignore-missing SHA256SUMS && tar -xzf dualmesh-pi-update.tar.gz && python3 update.py --check && sudo python3 update.py --apply)
```

Download `DualMesh-HUB.apk` and `SHA256SUMS` from the same release. Check the APK with `sha256sum --check --ignore-missing SHA256SUMS`, then open it on the test phone. Android may ask to allow installation from the app used to open the file. Set the app's Pi address to the staging server's HTTPS address. Keep the Build 6 installation on a separate phone or Android profile if its signing key differs.
