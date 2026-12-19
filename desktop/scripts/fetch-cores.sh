#!/usr/bin/env bash
# Downloads the core binaries that ARAL VPN Desktop bundles (Linux x64).
#
#   desktop/bin/linux/xray      Xray-core (XTLS/Xray-core, MPL-2.0)
#   desktop/bin/linux/fox-core  FOX core from armanlife/arman-vpn-client (GPL-3.0)
#
# Usage: npm run fetch-cores   (or: bash scripts/fetch-cores.sh)
# Override versions with XRAY_VERSION / FOX_VERSION.
set -euo pipefail

cd "$(dirname "$0")/.."
DEST="bin/linux"
mkdir -p "$DEST"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

XRAY_VERSION="${XRAY_VERSION:-26.11.9}"
FOX_VERSION="${FOX_VERSION:-1.0.24}"
XRAY_URL="https://github.com/XTLS/Xray-core/releases/download/v${XRAY_VERSION}/Xray-linux-64.zip"
FOX_URL="https://github.com/armanlife/arman-vpn-client/releases/download/v${FOX_VERSION}/arman-vpn-core-linux-amd64.tar.gz"

if [ ! -x "$DEST/xray" ]; then
  echo "Downloading Xray-core v${XRAY_VERSION}..."
  curl -fL --retry 3 -o "$TMP/xray.zip" "$XRAY_URL"
  if command -v unzip >/dev/null 2>&1; then
    unzip -q "$TMP/xray.zip" xray -d "$TMP/xray"
    install -m 0755 "$TMP/xray/xray" "$DEST/xray"
  else
    python3 - "$TMP/xray.zip" "$DEST/xray" <<'PY'
import sys, zipfile, os
z = zipfile.ZipFile(sys.argv[1])
data = z.read('xray')
open(sys.argv[2], 'wb').write(data)
os.chmod(sys.argv[2], 0o755)
PY
  fi
else
  echo "xray already present: $DEST/xray"
fi

if [ ! -x "$DEST/fox-core" ]; then
  echo "Downloading FOX core (arman-vpn-core) v${FOX_VERSION}..."
  curl -fL --retry 3 -o "$TMP/foxcore.tar.gz" "$FOX_URL"
  tar -xzf "$TMP/foxcore.tar.gz" -C "$TMP"
  BIN="$(find "$TMP" -maxdepth 3 -type f -name 'arman-vpn-core' | head -n 1)"
  if [ -z "$BIN" ]; then echo "arman-vpn-core not found in archive" >&2; exit 1; fi
  install -m 0755 "$BIN" "$DEST/fox-core"
else
  echo "fox-core already present: $DEST/fox-core"
fi

echo "Cores ready in $DEST:"
ls -la "$DEST"
