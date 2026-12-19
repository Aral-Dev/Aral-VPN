#!/usr/bin/env bash
# Downloads the core binaries for ARAL VPN Desktop (Linux x64 and Windows x64).
#
#   desktop/bin/linux/xray            Xray-core (XTLS/Xray-core, MPL-2.0)
#   desktop/bin/linux/fox-core        FOX core from armanlife/arman-vpn-client (GPL-3.0)
#   desktop/bin/win/xray.exe          Xray-core for Windows
#   desktop/bin/win/fox-core.exe      FOX core for Windows
#   desktop/bin/win/aether.exe        WARP engine used by the FOX core on Windows
#
# Usage: npm run fetch-cores   (or: bash scripts/fetch-cores.sh)
# Override versions with XRAY_VERSION / FOX_VERSION.
set -euo pipefail

cd "$(dirname "$0")/.."
DEST="bin/linux"
DEST_WIN="bin/win"
mkdir -p "$DEST" "$DEST_WIN"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

XRAY_VERSION="${XRAY_VERSION:-26.11.9}"
FOX_VERSION="${FOX_VERSION:-1.0.24}"
XRAY_LINUX_URL="https://github.com/XTLS/Xray-core/releases/download/v${XRAY_VERSION}/Xray-linux-64.zip"
XRAY_WIN_URL="https://github.com/XTLS/Xray-core/releases/download/v${XRAY_VERSION}/Xray-windows-64.zip"
FOX_LINUX_URL="https://github.com/armanlife/arman-vpn-client/releases/download/v${FOX_VERSION}/arman-vpn-core-linux-amd64.tar.gz"
FOX_WIN_URL="https://github.com/armanlife/arman-vpn-client/releases/download/v${FOX_VERSION}/Arman-VPN-Windows-x64.zip"

# unzip_entry <zip> <entry> <dest> [mode]
unzip_entry() {
  if command -v unzip >/dev/null 2>&1; then
    unzip -p "$1" "$2" > "$3"
  else
    python3 - "$1" "$2" "$3" <<'PY'
import sys, zipfile
data = zipfile.ZipFile(sys.argv[1]).read(sys.argv[2])
open(sys.argv[3], 'wb').write(data)
PY
  fi
  chmod "${4:-0644}" "$3"
}

# ---- Linux ----
if [ ! -x "$DEST/xray" ]; then
  echo "Downloading Xray-core v${XRAY_VERSION} (Linux)..."
  curl -fL --retry 3 -o "$TMP/xray-linux.zip" "$XRAY_LINUX_URL"
  unzip_entry "$TMP/xray-linux.zip" xray "$DEST/xray" 0755
else
  echo "xray already present: $DEST/xray"
fi

if [ ! -x "$DEST/fox-core" ]; then
  echo "Downloading FOX core (arman-vpn-core) v${FOX_VERSION} (Linux)..."
  curl -fL --retry 3 -o "$TMP/foxcore.tar.gz" "$FOX_LINUX_URL"
  mkdir -p "$TMP/foxlinux" && tar -xzf "$TMP/foxcore.tar.gz" -C "$TMP/foxlinux"
  BIN="$(find "$TMP/foxlinux" -maxdepth 3 -type f -name 'arman-vpn-core' | head -n 1)"
  if [ -z "$BIN" ]; then echo "arman-vpn-core not found in archive" >&2; exit 1; fi
  install -m 0755 "$BIN" "$DEST/fox-core"
else
  echo "fox-core already present: $DEST/fox-core"
fi

# ---- Windows ----
if [ ! -f "$DEST_WIN/xray.exe" ]; then
  echo "Downloading Xray-core v${XRAY_VERSION} (Windows)..."
  curl -fL --retry 3 -o "$TMP/xray-win.zip" "$XRAY_WIN_URL"
  unzip_entry "$TMP/xray-win.zip" xray.exe "$DEST_WIN/xray.exe" 0755
else
  echo "xray.exe already present: $DEST_WIN/xray.exe"
fi

if [ ! -f "$DEST_WIN/fox-core.exe" ] || [ ! -f "$DEST_WIN/aether.exe" ]; then
  echo "Downloading FOX core v${FOX_VERSION} (Windows)..."
  curl -fL --retry 3 -o "$TMP/fox-win.zip" "$FOX_WIN_URL"
  unzip_entry "$TMP/fox-win.zip" "Arman VPN/core/arman-vpn-core.exe" "$DEST_WIN/fox-core.exe" 0755
  unzip_entry "$TMP/fox-win.zip" "Arman VPN/core/aether.exe" "$DEST_WIN/aether.exe" 0755
else
  echo "fox-core.exe and aether.exe already present: $DEST_WIN"
fi

echo "Cores ready:"
ls -la "$DEST" "$DEST_WIN"
