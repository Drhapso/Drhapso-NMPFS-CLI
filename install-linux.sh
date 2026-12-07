#!/usr/bin/env bash
set -euo pipefail

APP_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
VENV_DIR="$APP_DIR/.venv"
LOCAL_BIN="$HOME/.local/bin"

echo "=================================================="
echo "  Drhapso Download Center - NMPFS (Instalador Linux)"
echo "=================================================="

# 1. Detectar gestor de paquetes e instalar dependencias del sistema (python3, venv, ffmpeg)
run_pkg_install() {
    local sudo_cmd=""
    if [ "$(id -u)" -ne 0 ] && command -v sudo >/dev/null 2>&1; then
        sudo_cmd="sudo"
    fi

    if command -v apt-get >/dev/null 2>&1; then
        echo "[*] Detectado APT (Debian/Ubuntu/Mint). Instalando dependencias..."
        $sudo_cmd apt-get update -qq
        $sudo_cmd apt-get install -y python3 python3-venv python3-pip ffmpeg
    elif command -v dnf >/dev/null 2>&1; then
        echo "[*] Detectado DNF (Fedora/RHEL/Rocky/Alma). Instalando dependencias..."
        $sudo_cmd dnf install -y python3 python3-pip ffmpeg || $sudo_cmd dnf install -y python3 python3-pip
    elif command -v pacman >/dev/null 2>&1; then
        echo "[*] Detectado Pacman (Arch/SteamOS/Manjaro). Instalando dependencias..."
        $sudo_cmd pacman -Sy --noconfirm python python-pip ffmpeg
    elif command -v zypper >/dev/null 2>&1; then
        echo "[*] Detectado Zypper (openSUSE/SLES). Instalando dependencias..."
        $sudo_cmd zypper --non-interactive install python3 python3-pip ffmpeg
    elif command -v apk >/dev/null 2>&1; then
        echo "[*] Detectado APK (Alpine Linux). Instalando dependencias..."
        $sudo_cmd apk add --no-cache python3 py3-pip ffmpeg bash
    else
        echo "[!] No se detecto un gestor de paquetes conocido. Asegurate de tener Python >= 3.9 y ffmpeg."
    fi
}

if ! command -v python3 >/dev/null 2>&1 || ! command -v ffmpeg >/dev/null 2>&1; then
    run_pkg_install
fi

# 2. Verificar version de Python >= 3.9
if ! python3 -c "import sys; raise SystemExit(0 if sys.version_info >= (3, 9) else 1)"; then
    echo "[ERROR] Se requiere Python 3.9 o superior. Version actual:"
    python3 --version
    exit 1
fi

# 3. Crear o actualizar entorno virtual e instalar NMPFS + yt-dlp actualizado
echo "[*] Preparando entorno virtual en $VENV_DIR..."
if [ ! -d "$VENV_DIR" ]; then
    python3 -m venv "$VENV_DIR"
fi
"$VENV_DIR/bin/python" -m pip install --upgrade pip -q
"$VENV_DIR/bin/python" -m pip install --upgrade -e "$APP_DIR" yt-dlp -q

# 4. Crear comando global en ~/.local/bin/nmpfs
mkdir -p "$LOCAL_BIN"
ln -sf "$VENV_DIR/bin/nmpfs" "$LOCAL_BIN/nmpfs"
chmod +x "$APP_DIR/nmpfs.sh" "$APP_DIR/install-linux.sh"

echo ""
echo "[OK] Instalacion completada."
echo " - Ejecuta con: ./nmpfs.sh"
if [[ ":$PATH:" != *":$LOCAL_BIN:"* ]]; then
    echo " - Para usar 'nmpfs' desde cualquier carpeta, agrega ~/.local/bin a tu PATH:"
    echo "   export PATH=\"\$HOME/.local/bin:\$PATH\""
else
    echo " - O escribe directamente: nmpfs"
fi
"$VENV_DIR/bin/nmpfs" --doctor
