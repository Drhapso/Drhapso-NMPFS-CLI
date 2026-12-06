#!/usr/bin/env bash
set -euo pipefail

APP_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
NMPFS_BIN="$APP_DIR/.venv/bin/nmpfs"

export LANG="${LANG:-C.UTF-8}"
export LC_ALL="${LC_ALL:-C.UTF-8}"

if [ ! -x "$NMPFS_BIN" ]; then
    echo "[!] NMPFS aun no esta instalado en Linux."
    echo "    Ejecuta primero: chmod +x install-linux.sh && ./install-linux.sh"
    exit 1
fi

exec "$NMPFS_BIN" "$@"
