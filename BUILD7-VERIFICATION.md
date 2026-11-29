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
