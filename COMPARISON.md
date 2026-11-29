# DualMesh HUB TEST Android comparison build

Install this APK over the blue TEST application. The production package is separate. This build keeps the same TEST signer and uses a newer version code. No Pi update is required for devices already using the consolidated Pi backend.

- Added automated screenshots, UI hierarchy capture, route inventories, candidate regression assertions, and a baseline-to-candidate upgrade check.
- Shortened the visible radio tab label after the 320-pixel capture showed that the previous label was clipped. The accessibility navigation name is retained.
- Added clearer chat empty states and made the TEST release link open the TEST download, with an error message if the phone has no browser.
- KiekR runs on its own in an emulator without Bluetooth hardware. DualMesh uses the existing two-network Pi fixture. Consult comparison.md and the workflow evidence for coverage and failures. A fixture is not a hardware test.

## Capture radio-gated screens with Windows

Install Android SDK Platform Tools and Python 3 on Windows, with `adb` in PATH. Connect the Samsung over USB, enable USB debugging, and accept the phone's authorization prompt. Open KiekR, review and respond to its Community rules if prompted, then pair the radio normally. Pair the blue DualMesh app with its Pi in the usual way. Close permission prompts before running the captures. In PowerShell from the repository root:

```powershell
adb devices
powershell -ExecutionPolicy Bypass -File .\tools\Compare-Android.ps1
```

The script uses the two installed apps, leaves app storage intact and writes PNGs, XML hierarchies and JSON inventories to a local folder. On a physical phone it brings the app to the foreground without force-stopping it, so an existing Bluetooth session can stay connected. Review captures before sharing because they can include personal messages, device names, or location information. The script does not upload anything.

The reference crawl follows an allowlist of read-only navigation, has a finite depth and screen limit, and reports unobserved routes. It does not click destructive controls, submit data, or infer BLE/RF results. Public CI downloads the official KiekR build only if it matches the supplied APK byte for byte. Raw reference captures remain on the temporary runner.
