# DualMesh HUB · Android Build 3

DualMesh HUB connects your Android phone to your existing Build 2 Raspberry Pi server and shows the two MeshCore radios as separate USA and Philly networks.

## Install or update

1. Download `DualMesh-HUB.apk` from [Build 3](https://github.com/BlackRabbitMesh/DualMesh-Android/releases/tag/dualmesh-hub-build-3).
2. Install the APK. This development build uses debug signing. If Android reports a signature conflict with Build 2, save the previous APK and note your Pi address before uninstalling the old app. An uninstall clears local data. Messages, contacts, and bot rules are stored on the Pi and can sync again.
3. Open **Settings**, enter the Pi HTTPS address, and save it. If the Pi uses a private CA, install the trusted CA on the phone and use a hostname or address covered by the certificate. Allow message notifications if desired.
4. Tap **USA** or **Philly** to switch networks. Open a channel or contact to chat. The composer displays the character count and the server’s 120-byte UTF-8 limit.
5. Use **Settings → Location → Start GPS** and grant precise location access to add phone fixes to the live map.

Existing Build 2 Pi installations can keep their server. For a fresh Pi installation or rollback, use the [Build 2 deployment guide](https://github.com/BlackRabbitMesh/DualMesh-Android/blob/dualmesh-connect-integration-2/pi/DEPLOY.md).

## Hardware verification

- Confirm both radios stay separate. Send channel and private messages on each network and check submitted, acknowledged, and timed-out states.
- Unplug and reconnect one radio. Verify that the other stays online, history persists, and new messages appear at the bottom after reconnect.
- Check screen-off notifications, notification permission changes, keyboard resize, and back navigation on a handset.
- Test bot replies with the phone disconnected. Verify the full-screen map layers and that phone GPS updates after a network interruption.
