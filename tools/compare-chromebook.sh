#!/usr/bin/env bash
set -euo pipefail
root=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
for tool in adb python3 timeout; do
  if ! command -v "$tool" >/dev/null; then
    echo "Missing $tool. Install prerequisites with: sudo apt update && sudo apt install -y adb python3 coreutils" >&2
    exit 1
  fi
done
serial=${ANDROID_SERIAL:-}
device_args=()
if [[ -n "$serial" ]]; then device_args=(--serial "$serial"); fi
echo "Checking the Samsung ADB connection (USB or previously paired wireless debugging)..."
adb_args=()
if [[ -n "$serial" ]]; then adb_args=(-s "$serial"); fi
if [[ $(timeout 12 adb "${adb_args[@]}" get-state 2>/dev/null) != device ]]; then
  adb devices
  echo "Connect the phone to Chromebook Linux, enable USB debugging, and accept the authorization prompt." >&2
  exit 1
fi
stamp=$(date +%Y%m%d-%H%M%S)
out="$PWD/DualMesh-Comparison-$stamp"
mkdir -p "$out"
archive() {
  python3 - "$out" <<'PY'
import shutil
import sys
from pathlib import Path
folder = Path(sys.argv[1])
shutil.make_archive(str(folder), "zip", root_dir=folder)
print(f"Capture ZIP: {folder}.zip")
PY
}
trap archive EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
for app in kiekr dualmesh; do
  echo "Starting $app. Live radio and app data stay on your phone."
  if timeout --kill-after=8s 10m python3 -u "$root/android_comparison.py" "${device_args[@]}" \
    --app "$app" --run-label physical --reference-limit 36 --output "$out/$app" 2>&1 | tee "$out/$app.log"; then
    echo "Finished $app"
  else
    echo "$app stopped or timed out. Partial results will be included."
  fi
done
echo "Review the captures for private messages and location details before sharing."
