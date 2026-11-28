# DualMesh HUB · Build 4

DualMesh HUB monitors the USA and Philly MeshCore networks through two USB companions on a Raspberry Pi.

1. Back up your previous APK and record your Pi HTTPS address. Download the APK and Pi update from [Build 4](https://github.com/BlackRabbitMesh/DualMesh-Android/releases/tag/dualmesh-hub-build-4).
2. Compare downloads against the release's SHA256SUMS. Install the APK. If Android reports a signer mismatch, uninstall the previous APK first. Uninstalling clears phone-only data including drafts; messages on the Pi remain available.
3. You can connect to the original Pi with the existing settings. Update the Pi for the complete dashboard, map, bot history, and radio/channel configuration. Follow the [Pi deployment and rollback instructions](pi/DEPLOY.md).
4. In **More → Settings**, save the Pi HTTPS address. Use a CA trusted by Android, allow notifications, and grant precise location when starting GPS.

Screenshots in the release were captured on the Android emulator. A physical Pi and radios were unavailable during those captures.

## Signing

To use the same signer for this and later CI builds, create and back up a PKCS#12 keystore with alias `dualmesh` and one strong password for the store and key. Add `DUALMESH_SIGNING_STORE` as the base64-encoded keystore and `DUALMESH_SIGNING_PASSWORD` as its password using **Settings → Secrets and variables → Actions**. Keep both out of Git and retain an offline backup. CI reconstructs the keystore temporarily. When the secrets are unavailable it publishes a debug-signed development build and identifies it in the release notes. Moving from debug signing to the persistent key requires one clean install.

## Hardware verification

- Compare each dashboard value with the physical Heltec, and verify the other network stays online when one radio is unplugged.
- Verify authorized radio and channel changes on an isolated test network, then restore the previous settings.
- Send private and channel messages on both networks and verify real acknowledgments, replies, and background notifications.
- Trigger a Pi-hosted bot with the phone disconnected and verify recorded activity and rate limits.
- Verify advertised node positions, observed traffic, and GPS freshness after interruption. Packet paths remain observed metadata unless geographic hops can be independently resolved.
