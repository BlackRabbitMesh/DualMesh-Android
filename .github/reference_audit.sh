#!/usr/bin/env bash
set -euo pipefail
adb install -g dist/kiekr.apk
python tools/android_comparison.py --app kiekr --run-label emulator-no-radio --output "$RUNNER_TEMP/reference" --accept-reference-rules --reference-limit 30 --require route-00
cp -R "$RUNNER_TEMP/reference" evidence/kiekr
python - "$RUNNER_TEMP/reference/inventory.json" <<'PY' | tee evidence/kiekr-launch.txt
import json
import sys

with open(sys.argv[1], encoding="utf8") as stream:
    inventory = json.load(stream)
for screen in inventory["screens"]:
    print(screen["name"], screen.get("scenario"), screen["status"], screen["path"], screen.get("reason", ""))
    labels = list(dict.fromkeys(label for c in screen.get("controls", []) for label in c["labels"]))
    print("Visible labels:", " | ".join(x.replace("\n", " ")[:80] for x in labels[:18]))
PY
python .github/check_side_by_side.py
python tools/android_comparison.py --app dualmesh --run-label emulator-fixture --output evidence/dualmesh \
  --only radio-controls pairing --require radio-controls pairing
