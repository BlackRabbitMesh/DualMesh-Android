#!/usr/bin/env bash
set -euo pipefail
scratch="$RUNNER_TEMP/dualmesh-comparison"
mkdir -p "$scratch"/{reference,baseline,candidate}

adb install -g dist/kiekr.apk
python tools/android_comparison.py --app kiekr --run-label emulator-no-radio --output "$scratch/reference"

# Pair the previous TEST build, then update in place to exercise signer and data compatibility.
mv dist/DualMesh-HUB-TEST.apk "$scratch/candidate.apk"
cp dist/baseline.apk dist/DualMesh-HUB-TEST.apk
trap 'mv "$scratch/candidate.apk" dist/DualMesh-HUB-TEST.apk' EXIT
python .github/check_side_by_side.py
python tools/android_comparison.py --app dualmesh --run-label emulator-fixture --output "$scratch/baseline" \
  --only chats compact-radio-label radios radio-controls pairing
adb install -r "$scratch/candidate.apk"
adb shell pm path com.dualmesh.hub
adb shell pm path com.dualmesh.hub.test
python tools/android_comparison.py --app dualmesh --run-label emulator-fixture --output "$scratch/candidate" \
  --only chats compact-radio-label radios radio-controls pairing \
  --require chats compact-radio-label radios radio-controls pairing
python tools/comparison_report.py "$scratch/reference" "$scratch/baseline" "$scratch/candidate" dist/comparison.md
# Keep KiekR captures off the public artifact. Its derived measurements remain in the report.
repo="$PWD"
(cd "$scratch" && zip -q -r "$repo/dist/comparison-evidence.zip" baseline candidate)
