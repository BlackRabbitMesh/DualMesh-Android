#!/usr/bin/env bash
# One-time signer-rotation evidence: clean install and coexistence, no old-signer upgrade.
set -euo pipefail
scratch="$RUNNER_TEMP/dualmesh-comparison"
mkdir -p "$scratch"/{reference,candidate}

adb install -g dist/kiekr.apk
python tools/android_comparison.py --app kiekr --run-label emulator-no-radio --output "$scratch/reference"

# check_side_by_side installs production and the candidate TEST APK as a clean install.
python .github/check_side_by_side.py
adb shell pm path com.dualmesh.hub
adb shell pm path com.dualmesh.hub.test
python tools/android_comparison.py --app dualmesh --run-label emulator-fixture --output "$scratch/candidate" \
  --only chats compact-radio-label radios radio-controls pairing \
  --require chats compact-radio-label radios radio-controls pairing
python tools/comparison_report.py "$scratch/reference" "$scratch/candidate" "$scratch/candidate" dist/comparison.md
cat >> dist/comparison.md <<'EOF'

## Signer rotation bootstrap

This release uses a new TEST signer. The in-place upgrade assertion was intentionally
skipped for this one publish because Android treats a different signer as a different app.
The emulator verified a clean install, pairing, coexistence with production, and the
required screen inventory. The operator must approve removal of the previous TEST app
before installing this APK on a physical device.
EOF
# Keep KiekR captures off the public artifact. Its derived measurements remain in the report.
repo="$PWD"
(cd "$scratch" && zip -q -r "$repo/dist/comparison-evidence.zip" candidate)
