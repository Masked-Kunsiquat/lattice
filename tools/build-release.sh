#!/usr/bin/env bash
# Builds a signed release APK with the owner's key, which never stays on disk.
#
# The keystore file is read from 1Password into a private temp folder, used for
# one build and deleted afterwards (also when the build fails or is interrupted).
# The passwords and alias come from .env.build (op:// references, gitignored)
# through `op run`, so they never touch disk either. Needs 1Password unlocked.
#
# Usage, from the repo root:  bash tools/build-release.sh
# Override the keystore reference with LATTICE_KEYSTORE_REF if it moves.
set -euo pipefail

KEYSTORE_REF="${LATTICE_KEYSTORE_REF:-op://HomeLab/wa25jllrimnsavnh36kq3nn244/hangr-release.jks}"

cd "$(git rev-parse --show-toplevel)"
test -f .env.build || { echo "Missing .env.build (KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD)." >&2; exit 1; }
if grep -q '^KEYSTORE_FILE_PATH=' .env.build; then
  echo "Remove KEYSTORE_FILE_PATH from .env.build: this script supplies it." >&2
  exit 1
fi

TMP_DIR="$(mktemp -d)"
cleanup() { rm -rf "$TMP_DIR"; ./gradlew --stop >/dev/null 2>&1 || true; }
trap cleanup EXIT INT TERM

JKS="$TMP_DIR/release.jks"
op read "$KEYSTORE_REF" --out-file "$JKS" --force >/dev/null

KEYSTORE_FILE_PATH="$JKS" op run --env-file=.env.build -- bash \
  ./gradlew --max-workers=1 --no-parallel :app:assembleRelease

APK="$(ls -t app/build/outputs/apk/release/lattice-*.apk | head -1)"
APKSIGNER="$(ls -d "$ANDROID_HOME"/build-tools/*/ | sort -V | tail -1)apksigner"
[ -f "$APKSIGNER" ] || APKSIGNER="${APKSIGNER}.bat"
"$APKSIGNER" verify --print-certs "$APK" | grep -E 'Signer #1 certificate SHA-256 digest'
echo "Built $APK"
