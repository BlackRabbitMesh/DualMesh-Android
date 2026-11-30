#!/usr/bin/env bash
# Generate a replacement HUB TEST signing store on an operator-controlled Chromebook.
# Never writes private key material into the Git checkout and never prints credentials.
set -euo pipefail
umask 077

REPO_SLUG="BlackRabbitMesh/DualMesh-Android"
REPO_SPEC="github.com/$REPO_SLUG"
ALIAS="dualmesh-test"
HISTORICAL_DIGEST="95bc82be944720f06b1f8970f6fb1ae49a7806808b122f2ce402b0425fb919f2"
SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd -- "$SCRIPT_DIR/.." && pwd)"
MANIFEST="$REPO_ROOT/tools/comparison_manifest.json"

usage() {
  cat <<'EOF'
Usage: setup-test-signing-chromebook.sh --backup-dir DIR --gpg-recipient FPR

  --backup-dir DIR      Directory OUTSIDE the Git checkout for the encrypted backup.
  --gpg-recipient FPR   Full 40-hex fingerprint of an operator-controlled GPG key.

The manifest is updated by default with the public signer digest, one-time
bootstrap mode and the separate rotated release tag. Use --no-update-manifest
only for recovery after a partially completed rotation.

This creates a NEW TEST signer. Android will not upgrade an existing TEST
installation across this signer change; the operator must approve a clean install.
Production signing secrets are never referenced or changed.
EOF
}

die() { echo "ERROR: $*" >&2; exit 1; }

backup_dir=""
recipient=""
update_manifest=1
while [[ $# -gt 0 ]]; do
  case "$1" in
    --backup-dir) backup_dir="${2:-}"; shift 2 ;;
    --gpg-recipient) recipient="${2:-}"; shift 2 ;;
    --update-manifest) update_manifest=1; shift ;;
    --no-update-manifest) update_manifest=0; shift ;;
    -h|--help) usage; exit 0 ;;
    *) usage >&2; die "Unknown argument: $1" ;;
  esac
done
[[ -n "$backup_dir" && -n "$recipient" ]] || { usage >&2; exit 2; }
[[ "$recipient" =~ ^[0-9A-Fa-f]{40}$ ]] || die "Use the full 40-character GPG fingerprint, not a user ID or short ID"
recipient="${recipient^^}"

for cmd in openssl keytool gh base64 sha256sum gpg tar python3 realpath git; do
  command -v "$cmd" >/dev/null 2>&1 || die "Missing required command: $cmd (install it in the Chromebook Linux container)"
done
command -v shred >/dev/null 2>&1 || die "Missing required command: shred"

backup_dir="$(realpath -m "$backup_dir")"
repo_root="$(realpath -m "$REPO_ROOT")"
[[ -d "$backup_dir" ]] || die "Backup directory does not exist: $backup_dir"
case "$backup_dir" in
  "$repo_root"|"$repo_root"/*) die "Backup directory must be outside the Git checkout" ;;
esac

branch="$(git -C "$REPO_ROOT" rev-parse --abbrev-ref HEAD 2>/dev/null || true)"
[[ "$branch" == "dualmesh-hub-development" ]] || die "Run from a clean dualmesh-hub-development checkout (found: ${branch:-unknown})"
[[ -z "$(git -C "$REPO_ROOT" status --porcelain)" ]] || die "Commit or stash local changes before rotating the TEST signer"

[[ -z "${GH_HOST:-}" || "$GH_HOST" == "github.com" ]] || die "GH_HOST must be github.com; refusing an ambiguous GitHub host"
export GH_HOST=github.com
gh auth status --hostname github.com >/dev/null 2>&1 || die "Log in with 'gh auth login --hostname github.com' before running this script"
admin="$(gh api --hostname github.com "repos/$REPO_SLUG" --jq '.permissions.admin // false' 2>/dev/null || true)"
[[ "$admin" == "true" ]] || die "The gh account must be an administrator of $REPO_SLUG to set Actions secrets"

work="$(mktemp -d "${TMPDIR:-/tmp}/dualmesh-test-signing.XXXXXX")"
cleanup() {
  shred -u "$work/signer.p12" "$work/password.txt" "$work/backup.tar.gz" 2>/dev/null || true
  rm -rf "$work"
}
trap cleanup EXIT

gpg --batch --with-colons --list-keys "$recipient" > "$work/gpg-keys.txt" 2>/dev/null \
  || die "GPG recipient key not found: $recipient"
pub_line="$(awk -F: '$1 == "pub" { print; exit }' "$work/gpg-keys.txt")"
[[ -n "$pub_line" ]] || die "GPG recipient key not found: $recipient"
fpr_line="$(awk -F: -v f="$recipient" '$1 == "fpr" && tolower($10) == tolower(f) { print; exit }' "$work/gpg-keys.txt")"
[[ -n "$fpr_line" ]] || die "GPG key $recipient does not match the resolved recipient"
validity="$(printf '%s\n' "$pub_line" | cut -d: -f2)"
[[ "$validity" != "r" && "$validity" != "e" && "$validity" != "d" ]] || die "GPG recipient key is revoked, expired or disabled"
expiry="$(printf '%s\n' "$pub_line" | cut -d: -f7)"
if [[ -n "$expiry" && "$expiry" != "0" && "$expiry" -le "$(date -u +%s)" ]]; then
  die "GPG recipient key has expired"
fi

# A primary key may be SC-only; encrypt to a valid encryption-capable subkey.
encryption_recipient="$(awk -F: -v now="$(date -u +%s)" '
  $1 == "sub" {
    want = 0
    valid = ($2 != "r" && $2 != "e" && $2 != "d")
    expires = $7
    if (expires != "" && expires != "0" && expires + 0 <= now + 0) valid = 0
    if (valid && index(tolower($12), "e") > 0) want = 1
    next
  }
  $1 == "fpr" && want { print "0x" $10 "!"; want = 0 }
' "$work/gpg-keys.txt")"
[[ -n "$encryption_recipient" ]] || die "GPG key $recipient has no usable encryption subkey"

if [[ "$update_manifest" == "1" ]]; then
  python3 - "$MANIFEST" "$HISTORICAL_DIGEST" <<'PY'
import json
import sys
from pathlib import Path

path = Path(sys.argv[1])
historical = sys.argv[2]
manifest = json.loads(path.read_text(encoding="utf8"))
if manifest.get("expected_test_signer_digest") != historical:
    raise SystemExit("Manifest is not at the historical signer; refusing a second rotation")
if manifest.get("test_signer_bootstrap") is not False:
    raise SystemExit("Manifest bootstrap mode must be false before rotation")
PY
fi

echo "Repository:   $REPO_SPEC"
echo "TEST alias:   $ALIAS (production alias is untouched)"
echo "Backup to:    $backup_dir"
echo "GPG recipient:$recipient"
echo
echo "This creates a NEW TEST certificate. The installed TEST app cannot be upgraded"
echo "in place and its local data cannot be migrated automatically. Do not continue"
echo "unless the operator has accepted a clean install and re-pairing."
read -r -p "Type ROTATE TEST KEY to continue: " confirmation
[[ "$confirmation" == "ROTATE TEST KEY" ]] || die "Confirmation not given; nothing was changed"

# Random store/key password stays in a 0600 temporary file and the encrypted backup.
openssl rand -base64 32 | tr -d '\n' > "$work/password.txt"
[[ "$(wc -c < "$work/password.txt")" -ge 32 ]] || die "Could not generate a strong signing password"

keytool -genkeypair \
  -alias "$ALIAS" -keystore "$work/signer.p12" -storetype PKCS12 \
  -keyalg RSA -keysize 3072 -validity 3650 \
  -dname "CN=DualMesh HUB TEST rotated, OU=TEST, O=BlackRabbitMesh" \
  -storepass:file "$work/password.txt" -keypass:file "$work/password.txt" >/dev/null

keytool -exportcert -alias "$ALIAS" -keystore "$work/signer.p12" -storetype PKCS12 \
  -storepass:file "$work/password.txt" -rfc -file "$work/cert.pem" >/dev/null
openssl x509 -in "$work/cert.pem" -noout -subject -dates
digest="$(openssl x509 -in "$work/cert.pem" -outform DER | sha256sum | cut -d' ' -f1)"
[[ "$digest" =~ ^[0-9a-f]{64}$ ]] || die "Could not compute a valid certificate digest"
[[ "$digest" != "$HISTORICAL_DIGEST" ]] || die "Generated the historical signer; refusing to continue"

tar -C "$work" -czf "$work/backup.tar.gz" signer.p12 password.txt
backup_file="$backup_dir/dualmesh-test-signing-$(date -u +%Y%m%dT%H%M%SZ)-$$-$RANDOM.tar.gz.gpg"
[[ ! -e "$backup_file" ]] || die "Refusing to overwrite an existing backup"
gpg --batch --recipient "$encryption_recipient" --output "$backup_file" --encrypt "$work/backup.tar.gz"
chmod 600 "$backup_file"
# Prove the operator can decrypt the backup before old secrets are replaced.
gpg --batch --decrypt "$backup_file" >/dev/null || die "Encrypted backup could not be decrypted"

if [[ "$update_manifest" == "1" ]]; then
  python3 - "$MANIFEST" "$digest" <<'PY'
import json
import os
import sys
import tempfile
from pathlib import Path

path = Path(sys.argv[1])
manifest = json.loads(path.read_text(encoding="utf8"))
manifest["expected_test_signer_digest"] = sys.argv[2]
manifest["test_signer_bootstrap"] = True
manifest["development_test_release_tag"] = "dualmesh-hub-development-test-rotated"
fd, tmp_name = tempfile.mkstemp(prefix=".comparison_manifest.", suffix=".tmp", dir=str(path.parent))
try:
    with os.fdopen(fd, "w", encoding="utf8") as handle:
        json.dump(manifest, handle, indent=2)
        handle.write("\n")
    os.chmod(tmp_name, path.stat().st_mode & 0o777)
    os.replace(tmp_name, path)
except BaseException:
    Path(tmp_name).unlink(missing_ok=True)
    raise
PY
  echo "Updated $MANIFEST with the new digest, one-time bootstrap mode and a separate release tag"
fi

# gh encrypts locally; stdin keeps both values out of argv and shell history.
base64 -w0 "$work/signer.p12" | gh secret set DUALMESH_TEST_SIGNING_STORE -R "$REPO_SPEC"
cat "$work/password.txt" | gh secret set DUALMESH_TEST_SIGNING_PASSWORD -R "$REPO_SPEC"
gh secret list -R "$REPO_SPEC" | grep -Fx DUALMESH_TEST_SIGNING_STORE >/dev/null
gh secret list -R "$REPO_SPEC" | grep -Fx DUALMESH_TEST_SIGNING_PASSWORD >/dev/null

echo
echo "New TEST signer SHA-256 digest: $digest"
echo "Encrypted backup: $backup_file"
echo "Repository TEST secrets were set; values were not printed."
echo "Production secrets and signing configuration were not touched."
echo
echo "Next: commit the manifest change, push dualmesh-hub-development, and let the"
echo "one-time bootstrap publish verify a clean install. The rotated build uses the"
echo "new dualmesh-hub-development-test-rotated tag and preserves the old prerelease."
echo "Afterwards set test_signer_bootstrap to false and"
echo "development_baseline_test_release to dualmesh-hub-development-test-rotated."
echo "Bump development_test_release_tag to dualmesh-hub-development-test-rotated-1"
echo "before the next publish; the workflow never replaces an existing release."
