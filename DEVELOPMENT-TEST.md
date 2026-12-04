# DualMesh HUB TEST

This prerelease is for controlled testing with a staging Raspberry Pi and the two MeshCore companion radios. Android installs it as **DualMesh HUB TEST** (`com.dualmesh.hub.test`), alongside the production app (`com.dualmesh.hub`). The two apps keep separate local messages, settings, pairing, and SSH profiles.

## Install or update Android

1. Download `DualMesh-HUB-TEST.apk`, `SHA256SUMS`, and `signing.txt` from the same GitHub release. Run `sha256sum -c SHA256SUMS --ignore-missing` in the download directory and confirm it reports the APK as **OK**.
2. Run `apksigner verify --print-certs DualMesh-HUB-TEST.apk` with the Android SDK build-tools. Compare the APK certificate digest to `signing.txt` and `expected_test_signer_digest` in `tools/comparison_manifest.json` at the release commit. For an installed TEST app, verify its certificate too before updating, if there is any doubt about which version is installed.
3. Install using the phone's package installer or `adb install -r DualMesh-HUB-TEST.apk`. A compatible signed update retains TEST data. If Android reports a signature conflict or version downgrade, leave the app and its data installed. Use a separate test device or emulator. The one-time pre-rotation transition requires an explicit decision about loss of local data. [TEST signer migration](https://github.com/BlackRabbitMesh/DualMesh-Android/blob/dualmesh-hub-development/TEST-DATA-MIGRATION.md)

Keep the previous signed TEST APK and its manifest. An older APK may be rejected as a downgrade even with the same signer. Avoid uninstalling either app to force a rollback. Pi and Android rollback are separate.

## Update the staging Pi

If the release includes `dualmesh-pi-update.tar.gz`, download it and the checksum manifest from the same release. Keep the existing deployment owner, TLS credentials, virtual environment, and USB assignments. The updater expects an existing DualMesh installation with `dualmesh.service`, `dualmesh-dashboard.service`, and MeshCore 2.3.19. It restarts both units on the staging Pi.

From the directory containing the downloads, run:

```sh
(
expected=$(awk '$2 == "dualmesh-pi-update.tar.gz" { print $1 }' SHA256SUMS)
case "$expected" in
  *[!0123456789abcdefABCDEF]*|'') echo "Invalid archive hash"; exit 1 ;;
esac
[ "${#expected}" -eq 64 ] &&
  printf '%s  %s\n' "$expected" dualmesh-pi-update.tar.gz | sha256sum -c - &&
  stage=$(mktemp -d) &&
  tar -xzf dualmesh-pi-update.tar.gz -C "$stage" &&
  cd "$stage" &&
  printf 'Staging directory: %s\n' "$stage" &&
  python3 update.py --check &&
  sudo python3 update.py --apply
)
```

Continue only after the Pi archive reports **OK**. Save the staging directory and backup path printed by the updater. To roll back from that staging directory, run `sudo python3 update.py --rollback /home/pi/dualmesh/.dualmesh-backup-<timestamp>`, substituting the exact printed path. This restores the previous code and keeps current SQLite data. Use the backup snapshot only for database recovery. [Pi deployment details](https://github.com/BlackRabbitMesh/DualMesh-Android/blob/dualmesh-hub-development/pi/DEPLOY.md)

## Pair and authorize SSH

1. In **Settings → Pi connection**, enter the HTTPS name or IP covered by the Pi server certificate. Trust only the expected local CA if the Pi uses one. Keep the Pi behind a private LAN or VPN.
2. Request pairing. On the Pi, run the command shown by the app from the installation directory, using the deployment account. The device ID is a reference to compare, and the phone keeps its credential. Approve only the request visible on your phone.
3. In **Settings → Pi Terminal**, request SSH authorization if needed. Run the displayed `pairing.py authorize-ssh DEVICE_ID` locally as the intended non-root SSH account. Verify the Pi host key when first connecting. A unique verified profile for that Pi enables one-tap connections.
4. To revoke both privileges, run `pairing.py revoke DEVICE_ID` using the `./.venv/bin/python` in the deployment directory and the same SSH account. Use `revoke-ssh` to remove the managed SSH key alone. The Pi does not terminate an SSH session that is already open. Close it separately. Independently added SSH keys remain under the account owner's control.

## Privacy during testing

The phone sends approved operations and optional GPS fixes to your configured Pi. Online, Light and Satellite map styles request external tiles, which disclose the client address and viewed tile area to the provider. Choose **Mesh only** or privately hosted **Pi tiles** for tests that need to avoid external basemap requests. Coverage lookup is a separate read operation. Keep community upload features inactive during testing. Keep exported logs, packet captures, screenshots, database backups, and pairing or SSH material private. The Pi's read endpoints are reachable from its network, so pairing does not replace LAN or VPN access controls.

## Changes included

- This candidate resumes in-place upgrades under the permanent TEST signer after the separate bootstrap release.
- The Pi hosts all twenty community bot templates and retains existing custom rules. New templates start disabled. Choose a radio and channel, review activity, and enable only what you intend to use.
- Bot commands verified with isolated data: `!status`, `!battery`, `!help`, `!info`, `!checkin`, `!repeater`, `!sun`, `!moon`, `!weather`, `!dice`, `!trace`, `!ping`, `!uptime`, `!nodes`, `!heard`, `!forecast`, `!alerts`, `!temp`, `!stats`, and `!time`.
- Reference comparison can open interior KiekR routes after an explicitly authorized consent step in a disposable emulator. Comparison results identify partial coverage and unavailable states.

## Evidence and physical acceptance

The release's emulator results cover isolated HTTPS/SSH and synthetic traffic. Review `emulator-results.txt` and `comparison.md` for the exact scope, including any reference routes that could not be opened. Physical radio, GPS, and field SSH checks remain open until an operator records results.

On a controlled staging setup, verify signed TEST upgrade and production coexistence, HTTPS trust and pairing, per-radio queue and ACK behavior, bot controls, reconnects, and rollback. Run RF and GPS checks only with explicit authorization and with isolated equipment or test channels. [Full physical checklist and verification instructions](https://github.com/BlackRabbitMesh/DualMesh-Android/blob/dualmesh-hub-development/TESTING.md)

## Automatic Pi hotspot

Open **Settings → Pi connection → Configure hotspot**. Enter the exact WPA2 hotspot name and password, save, and approve Android's connection prompt. Keep the checkbox selected only when the Pi itself provides DHCP for that hotspot. The app finds the Pi at the hotspot's DHCP server address, with the IPv4 gateway as a fallback. When unchecked, Pi traffic uses the selected network's DNS and the configured HTTPS address. The saved Pi identity, HTTPS port, TLS verification, pairing, and SSH host-key verification still apply.

The Pi-hotspot network is local-only. Pi HTTPS, GPS uploads, and SSH to the configured Pi host use that network's sockets. Android retains control of its default route for internet traffic. The status panel shows hotspot association, Pi HTTPS reachability, the two radios, and Android's validated default internet route separately. **Pi HTTPS** is the test of whether the Pi is available, since Wi-Fi association alone does not establish it.

Android 10 or newer is required for the automatic request. Android 13 and newer ask for Nearby Wi-Fi permission. Earlier Android versions may also require precise location permission and enabled Location. Android controls the first approval dialog and whether a previously authorized access point needs approval again. Requests start from the visible app. An accepted request stays active while DualMesh is open or an existing foreground mesh/GPS service is running. Android manages reassociation while the request stays registered. After a denied or timed-out request, use **Retry hotspot**. After a reboot, force-stop, or loss of the process, reopen the app to start a new request. Some phones cannot maintain two Wi-Fi associations concurrently. Cellular data must be enabled for cellular internet fallback.

No Pi update is required for this hotspot feature. It uses the existing Pi hotspot, HTTPS, and SSH services and does not rewrite radio assignments or network configuration. To roll back the connection behavior, choose **Turn off automatic hotspot**. Use the prior LAN, phone-hotspot, or manual Pi Wi-Fi connection. Avoid uninstalling the app to preserve its local data.

### Samsung and Pi acceptance

1. With mobile data on and the phone on its usual network, connect from the app. Verify **Hotspot** and **Pi HTTPS**, then check USA and Philly status.
2. In a place with no other validated Wi-Fi, confirm **Internet via cellular**, load a public site in the browser, and check online maps and the update page while receiving mesh traffic. Verify SSH to the saved Pi host and GPS upload, if enabled.
3. Turn the Pi access point off and back on. Check reassociation with the app open and with background messaging enabled under screen lock. If Android retires the request, reopen and tap **Retry hotspot**.
4. A changed DHCP lease on the phone should not require editing the Pi address. If testing with another Pi IP, preserve the original certificate identity and pairing, then verify TLS still rejects an incorrect certificate.
5. Turn automatic hotspot off and confirm the prior connection method works.

The emulator can verify the normal LAN path and in-place TEST upgrade. The HTTPS regression uses a local TLS server to verify a discovered transport destination with the saved TLS identity. These checks do not establish physical Wi-Fi or simultaneous Samsung cellular connectivity.
