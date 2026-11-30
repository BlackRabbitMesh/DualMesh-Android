#!/usr/bin/env bash
# Generate a replacement HUB TEST signing store on an operator-controlled Chromebook.
# Never writes private key material into the Git checkout and never prints credentials.
set -euo pipefail
umask 077

REPO="BlackRabbitMesh/DualMesh-Android"
ALIAS="dualmesh-test"
HISTORICAL_DIGEST="95bc82be944720f06b1f8970f6fb1ae49a7806808b122f2ce402b0425fb919f2"
SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd -- "$SCRIPT_DIR/.." && pwd)"
MANIFEST="$REPO_ROOT/tools/comparison_manifest.json"

usage() {
  cat <<'EOF'
Usage: setup-test-signing-chromebook.sh --backup-dir DIR --gpg-recipient FPR [--update-manifest]

  --backup-dir DIR      Directory OUTSIDE the Git checkout for the encrypted backup.
  --gpg-recipient FPR   GPG key fingerprint or user ID for that backup.
  --update-manifest     Also set expected_test_signer_digest and enable one-time
                        bootstrap mode in tools/comparison_manifest.json.

The script generates a NEW TEST signer. Android will not upgrade an existing TEST
installation across this signer change; the operator must approve a clean install.
Production signing secrets are never referenced or changed.
EOF
}

die() { echo "ERROR: $*" >&2; exit 1; }

backup_dir=""
recipient=""
update_manifest=0
while [[ $# -gt 0 ]]; do
  case "$1" in
    --backup-dir) backup_dir="${2:-}"; shift 2 ;;
    --gpg-recipient) recipient="${2:-}"; shift 2 ;;
    --update-manifest) update_manifest=1; shift ;;
    -h|--help) usage; exit 0 ;;
    *) usage >&2; die "Unknown argument: $1" ;;
  esac
done
[[ -n "$backup_dir" && -n "$recipient" ]] || { usage >&2; exit 2; }

for cmd in openssl keytool gh base64 sha256sum gpg tar python3 realpath; do
  command -v "$cmd" >/dev/null 2>&1 || die "Missing required command: $cmd (install it in the Chromebook Linux container)"
done

backup_dir="$(realpath -m "$backup_dir")"
repo_root="$(realpath -m "$REPO_ROOT")"
[[ -d "$backup_dir" ]] || die "Backup directory does not exist: $backup_dir"
case "$backup_dir" in
  "$repo_root"|"$repo_root"/*) die "Backup directory must be outside the Git checkout" ;;
esac

gh auth status >/dev/null 2>&1 || die "Log in with 'gh auth login' before running this script"
admin="$(gh api "repos/$REPO" --jq '.permissions.admin // false' 2>/dev/null || true)"
[[ "$admin" == "true" ]] || die "The gh account must be an administrator of $REPO to set Actions secrets"

gpg --list-keys --with-colons "$recipient" >/dev/null 2>&1 || die "GPG recipient not found: $recipient"
fingerprint="$(gpg --with-colons --fingerprint "$recipient" 2>/dev/null | awk -F: '/^fpr:/ {print $10; exit}')"
[[ -n "$fingerprint" ]] || die "Could not resolve a GPG fingerprint for $recipient"

echo "Repository:   $REPO"
echo "TEST alias:   $ALIAS (production alias is untouched)"
echo "Backup to:    $backup_dir"
echo "GPG recipient:$fingerprint"
echo
echo "This creates a NEW TEST certificate. The installed TEST app cannot be upgraded"
echo "in place and its local data cannot be migrated automatically. Do not continue"
echo "unless the operator has accepted a clean install and re-pairing."
read -r -p "Type ROTATE TEST KEY to continue: " confirmation
[[ "$confirmation" == "ROTATE TEST KEY" ]] || die "Confirmation not given; nothing was changed"

work="$(mktemp -d "${TMPDIR:-/tmp}/dualmesh-test-signing.XXXXXX")"
cleanup() {
  shred -u "$work/signer.p12" "$work/password.txt" "$work/backup.tar.gz" 2>/dev/null || true
  rm -rf "$work"
}
trap cleanup EXIT

# Random store/key password stays in a 0600 temporary file and the encrypted backup.
printf '%s' "$(openssl rand -base64 32)" > "$work/password.txt"
export DUALMESH_P12_PASS
DUALMESH_P12_PASS="$(cat "$work/password.txt")"

keytool -genkeypair \
  -alias "$ALIAS" -keystore "$work/signer.p12" -storetype PKCS12 \
  -keyalg RSA -keysize 3072 -validity 3650 \
  -dname "CN=DualMesh HUB TEST rotated, OU=TEST, O=BlackRabbitMesh" \
  -storepass:env DUALMESH_P12_PASS -keypass:env DUALMESH_P12_PASS >/dev/null

keytool -exportcert -alias "$ALIAS" -keystore "$work/signer.p12" -storetype PKCS12 \
  -storepass:env DUALMESH_P12_PASS -rfc -file "$work/cert.pem" >/dev/null
openssl x509 -in "$work/cert.pem" -noout -subject -dates
digest="$(openssl x509 -in "$work/cert.pem" -outform DER | sha256sum | cut -d' ' -f1)"
[[ "$digest" =~ ^[0-9a-f]{64}$ ]] || die "Could not compute a valid certificate digest"
[[ "$digest" != "$HISTORICAL_DIGEST" ]] || die "Generated the historical signer; refusing to continue"

tar -C "$work" -czf "$work/backup.tar.gz" signer.p12 password.txt
backup_file="$backup_dir/dualmesh-test-signing-$(date -u +%Y%m%dT%H%M%SZ).tar.gz.gpg"
gpg --batch --yes --trust-model always --recipient "$recipient" \
  --output "$backup_file" --encrypt "$work/backup.tar.gz"
# Prove the operator can decrypt the backup before old secrets are replaced.
gpg --batch --decrypt "$backup_file" >/dev/null || die "Encrypted backup could not be decrypted"

# gh encrypts locally; stdin keeps both values out of argv and shell history.
base64 -w0 "$work/signer.p12" | gh secret set DUALMESH_TEST_SIGNING_STORE -R "$REPO"
cat "$work/password.txt" | gh secret set DUALMESH_TEST_SIGNING_PASSWORD -R "$REPO"
gh secret list -R "$REPO" | grep -Fx DUALMESH_TEST_SIGNING_STORE >/dev/null
gh secret list -R "$REPO" | grep -Fx DUALMESH_TEST_SIGNING_PASSWORD >/dev/null

if [[ "$update_manifest" == "1" ]]; then
  python3 - "$MANIFEST" "$digest" <<'PY'
import json
import sys
from pathlib import Path

path = Path(sys.argv[1])
manifest = json.loads(path.read_text(encoding="utf8"))
manifest["expected_test_signer_digest"] = sys.argv[2]
manifest["test_signer_bootstrap"] = True
manifest["development_test_release_tag"] = "dualmesh-hub-development-test-rotated"
path.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf8")
PY
  echo "Updated $MANIFEST with the new digest, one-time bootstrap mode and a separate release tag"
fi

echo
echo "New TEST signer SHA-256 digest: $digest"
echo "Encrypted backup: $backup_file"
echo "Repository TEST secrets were set; values were not printed."
echo "Production secrets and signing configuration were not touched."
echo
echo "Next: commit the manifest change, push dualmesh-hub-development, and let the"
echo "one-time bootstrap publish verify a clean install. The rotated build uses the"
echo "new dualmesh-hub-development-test-rotated tag and preserves the old prerelease."
echo "Afterwards set test_signer_bootstrap to false and set"
echo "development_baseline_test_release to dualmesh-hub-development-test-rotated in"
echo "tools/comparison_manifest.json before the next publish."
