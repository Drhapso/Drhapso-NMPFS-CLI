"""Configuración persistente y detección de binarios (yt-dlp / ffmpeg) para NMPFS."""

from __future__ import annotations

import ctypes
import json
import os
import re
import shutil
import subprocess
import sys
from dataclasses import asdict, dataclass, field
from pathlib import Path
from typing import Optional

SUPPORTED_FORMATS = ("mp3", "m4a", "flac", "opus", "wav", "aac", "ogg")
SUPPORTED_VIDEO_FORMATS = ("mp4", "mkv", "webm", "mov", "avi")
SUPPORTED_MEDIA_MODES = ("audio", "video", "both")
SUPPORTED_VIDEO_QUALITIES = ("best", "2160", "1440", "1080", "720", "480", "360")
SUPPORTED_BROWSERS = ("brave", "chrome", "chromium", "edge", "firefox", "opera", "safari", "vivaldi", "whale")
SUPPORTED_JS_RUNTIMES = ("deno", "node", "bun", "quickjs")
AUDIO_FORMAT_ALIASES = {"ogg": "vorbis"}
YT_DLP_AUDIO_FORMATS = ("best", "aac", "alac", "flac", "m4a", "mp3", "opus", "vorbis", "wav")
YT_DLP_VIDEO_FORMATS = ("avi", "flv", "mkv", "mov", "mp4", "webm")
AUDIO_QUALITY_RE = re.compile(r"^(?:10|[0-9]|\d+[kKmM])$")


def is_valid_audio_quality(quality: str) -> bool:
    """Valida la calidad de audio para yt-dlp/ffmpeg (0-10 VBR o bitrate ej. 192K, 320K)."""
    cleaned = (quality or "").strip()
    return bool(cleaned and AUDIO_QUALITY_RE.match(cleaned))


def detect_js_runtime(configured: Optional[str] = None) -> Optional[str]:
    """Detecta un runtime JS compatible con yt-dlp --js-runtimes (deno, node, bun, quickjs)."""
    raw = (configured or "").strip()
    if raw:
        return raw
    candidates = (
        ("deno", "deno"),
        ("node", "node"),
        ("bun", "bun"),
        ("quickjs", "qjs"),
        ("quickjs", "quickjs"),
    )
    for rt_name, exe in candidates:
        found = shutil.which(exe)
        if found:
            return rt_name
    return None


def get_yt_dlp_version(yt_dlp_bin: Optional[str]) -> Optional[str]:
    """Obtiene la versión de yt-dlp sin lanzar excepciones."""
    if not yt_dlp_bin:
        return None
    creation_flags = subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0
    try:
        res = subprocess.run(
            [yt_dlp_bin, "--version"],
            capture_output=True,
            text=True,
            timeout=10,
            creationflags=creation_flags,
        )
        if res.returncode == 0 and res.stdout.strip():
            return res.stdout.strip().splitlines()[0]
    except Exception:
        pass
    return None


def resolve_yt_dlp_audio_format(fmt: str) -> str:
    """Normaliza el formato de audio al nombre esperado por yt-dlp (ej. ogg -> vorbis)."""
    cleaned = (fmt or "").strip().lower()
    return AUDIO_FORMAT_ALIASES.get(cleaned, cleaned)


def is_valid_audio_format(fmt: str) -> bool:
    """Valida si el formato de audio es compatible con yt-dlp --audio-format."""
    return resolve_yt_dlp_audio_format(fmt) in YT_DLP_AUDIO_FORMATS


def is_valid_video_format(fmt: str) -> bool:
    """Valida si el contenedor de video es compatible con yt-dlp --merge-output-format."""
    return (fmt or "").strip().lower() in YT_DLP_VIDEO_FORMATS


def is_valid_browser_spec(spec: str) -> bool:
    """Valida un valor para yt-dlp --cookies-from-browser (ej. chrome, edge, firefox:perfil)."""
    cleaned = (spec or "").strip()
    if not cleaned:
        return True
    base = cleaned.split(":", 1)[0].split("+", 1)[0].strip().lower()
    return base in SUPPORTED_BROWSERS

def _get_default_output_dir() -> Path:
    """Obtiene la carpeta de salida por defecto compatible con Windows/Linux/macOS."""
    home = Path.home()
    if os.name == "nt":
        # Windows: intentar Music, luego OneDrive/Music, luego Documents/Music
        candidates = [
            home / "Music" / "NMPFS",
            home / "OneDrive" / "Music" / "NMPFS",
            home / "Documents" / "Music" / "NMPFS",
            home / "NMPFS",
        ]
        for c in candidates:
            try:
                c.mkdir(parents=True, exist_ok=True)
                return c
            except OSError:
                continue
        return home / "NMPFS"
    else:
        # Linux/macOS: Music o home
        music = home / "Music" / "NMPFS"
        try:
            music.mkdir(parents=True, exist_ok=True)
            return music
        except OSError:
            return home / "NMPFS"

DEFAULT_CONFIG_DIR = Path.home() / ".nmpfs"
DEFAULT_CONFIG_PATH = DEFAULT_CONFIG_DIR / "config.json"
DEFAULT_OUTPUT_DIR = _get_default_output_dir()

FALLBACK_BIN_DIRS = (
    Path.cwd() / "bin",
    Path(sys.prefix) / "Scripts" if os.name == "nt" else Path(sys.prefix) / "bin",
    Path(r"C:\Program Files (x86)\SpotifyBee\bin"),
    Path(r"C:\Program Files\SpotifyBee\bin"),
    Path(os.environ.get("LOCALAPPDATA", "")) / "Programs" / "Python" / "Python*" / "Scripts",
    Path(os.environ.get("APPDATA", "")) / "Python" / "Python*" / "Scripts",
)


def find_binary(name: str, configured: Optional[str] = None) -> Optional[str]:
    """Localiza un ejecutable en la ruta configurada, PATH, ./bin o directorios conocidos."""
    if configured:
        p = Path(configured)
        if p.is_file():
            return str(p)

    found = shutil.which(name)
    if found:
        return found

    # En Windows, los entry points de pip crean .exe en Scripts/
    exe_name = f"{name}.exe" if os.name == "nt" and not name.endswith(".exe") else name
    
    # Buscar en el directorio del ejecutable de Python actual (venv)
    venv_bin = Path(sys.executable).resolve().parent / exe_name
    if venv_bin.is_file():
        return str(venv_bin)

    # Buscar en directorios fallback con expansión de comodines
    for folder in FALLBACK_BIN_DIRS:
        if "*" in str(folder):
            # Expandir comodines (ej. Python*)
            import glob
            for match in glob.glob(str(folder)):
                candidate = Path(match) / exe_name
                if candidate.is_file():
                    return str(candidate)
        else:
            candidate = folder / exe_name
            if candidate.is_file():
                return str(candidate)
    
    # Último intento: buscar en PATH con where (Windows) o which (Unix)
    if os.name == "nt":
        try:
            result = subprocess.run(["where", name], capture_output=True, text=True, timeout=5)
            if result.returncode == 0 and result.stdout.strip():
                return result.stdout.strip().splitlines()[0]
        except Exception:
            pass
    else:
        try:
            result = subprocess.run(["which", name], capture_output=True, text=True, timeout=5)
            if result.returncode == 0 and result.stdout.strip():
                return result.stdout.strip()
        except Exception:
            pass

    return None


@dataclass
class AppConfig:
    """Preferencias de usuario para Drhapso Download Center NMPFS."""

    output_dir: str = field(default_factory=lambda: str(DEFAULT_OUTPUT_DIR))
    media_mode: str = "audio"  # "audio" | "video" | "both"
    audio_format: str = "mp3"
    audio_quality: str = "0"  # 0 = mejor calidad en yt-dlp
    video_format: str = "mp4"
    video_quality: str = "best"
    embed_metadata: bool = True
    embed_cover: bool = True
    organize_by_artist_album: bool = False
    concurrent_downloads: int = 4
    spotify_client_id: str = ""
    spotify_client_secret: str = ""
    spotify_refresh_token: str = ""
    yt_dlp_path: str = ""
    ffmpeg_path: str = ""
    cookies_from_browser: str = ""
    cookies_file: str = ""
    js_runtime: str = ""
    download_timeout_sec: int = 300
    sleep_between_downloads: float = 0.0
    circuit_breaker_threshold: int = 5

    def resolved_yt_dlp(self) -> Optional[str]:
        return find_binary("yt-dlp", self.yt_dlp_path or None)

    def resolved_ffmpeg(self) -> Optional[str]:
        return find_binary("ffmpeg", self.ffmpeg_path or None)

    def resolved_js_runtime(self) -> Optional[str]:
        return detect_js_runtime(self.js_runtime or None)

    def effective_spotify_credentials(self) -> tuple[str, str]:
        cid = os.environ.get("SPOTIFY_CLIENT_ID") or self.spotify_client_id
        csec = os.environ.get("SPOTIFY_CLIENT_SECRET") or self.spotify_client_secret
        return cid.strip(), csec.strip()

    def save(self, path: Path = DEFAULT_CONFIG_PATH) -> None:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(json.dumps(asdict(self), indent=2, ensure_ascii=False), encoding="utf-8")

    @classmethod
    def load(cls, path: Path = DEFAULT_CONFIG_PATH) -> "AppConfig":
        if not path.is_file():
            return cls()
        try:
            data = json.loads(path.read_text(encoding="utf-8"))
            valid_keys = {f.name for f in cls.__dataclass_fields__.values()}
            filtered = {k: v for k, v in data.items() if k in valid_keys}
            cfg = cls(**filtered)
            if cfg.audio_format not in SUPPORTED_FORMATS:
                cfg.audio_format = "mp3"
            if cfg.video_format not in SUPPORTED_VIDEO_FORMATS:
                cfg.video_format = "mp4"
            if cfg.media_mode not in SUPPORTED_MEDIA_MODES:
                cfg.media_mode = "audio"
            vq = str(cfg.video_quality or "").strip().lower()
            if vq != "best" and not vq.isdigit():
                cfg.video_quality = "best"
            else:
                cfg.video_quality = vq
            cfg.cookies_from_browser = str(cfg.cookies_from_browser or "").strip()
            if cfg.cookies_from_browser and not is_valid_browser_spec(cfg.cookies_from_browser):
                cfg.cookies_from_browser = ""
            cfg.cookies_file = str(cfg.cookies_file or "").strip()
            cfg.js_runtime = str(cfg.js_runtime or "").strip()
            try:
                cfg.download_timeout_sec = max(30, int(cfg.download_timeout_sec))
            except (TypeError, ValueError):
                cfg.download_timeout_sec = 300
            try:
                cfg.sleep_between_downloads = max(0.0, float(cfg.sleep_between_downloads))
            except (TypeError, ValueError):
                cfg.sleep_between_downloads = 0.0
            try:
                cfg.circuit_breaker_threshold = max(0, int(cfg.circuit_breaker_threshold))
            except (TypeError, ValueError):
                cfg.circuit_breaker_threshold = 5
            try:
                cfg.concurrent_downloads = max(1, int(cfg.concurrent_downloads))
            except (TypeError, ValueError):
                cfg.concurrent_downloads = 4
            return cfg
        except (OSError, json.JSONDecodeError, TypeError):
            return cls()


@dataclass
class SystemCapacityReport:
    """Análisis de hardware del equipo y recomendación de descargas simultáneas."""

    cpu_count: int
    total_ram_gb: Optional[float]
    available_ram_gb: Optional[float]
    free_disk_gb: Optional[float]
    recommended_downloads: int
    reason: str


def _get_memory_gb() -> tuple[Optional[float], Optional[float]]:
    """Obtiene (ram_total_gb, ram_disponible_gb) usando APIs nativas del SO."""
    if os.name == "nt":
        try:
            class _MEMORYSTATUSEX(ctypes.Structure):
                _fields_ = [
                    ("dwLength", ctypes.c_ulong),
                    ("dwMemoryLoad", ctypes.c_ulong),
                    ("ullTotalPhys", ctypes.c_ulonglong),
                    ("ullAvailPhys", ctypes.c_ulonglong),
                    ("ullTotalPageFile", ctypes.c_ulonglong),
                    ("ullAvailPageFile", ctypes.c_ulonglong),
                    ("ullTotalVirtual", ctypes.c_ulonglong),
                    ("ullAvailVirtual", ctypes.c_ulonglong),
                    ("ullAvailExtendedVirtual", ctypes.c_ulonglong),
                ]

            stat = _MEMORYSTATUSEX()
            stat.dwLength = ctypes.sizeof(_MEMORYSTATUSEX)
            if ctypes.windll.kernel32.GlobalMemoryStatusEx(ctypes.byref(stat)):  # type: ignore[attr-defined]
                gib = 1024**3
                return stat.ullTotalPhys / gib, stat.ullAvailPhys / gib
        except Exception:
            pass

    meminfo = Path("/proc/meminfo")
    if meminfo.is_file():
        try:
            values: dict[str, int] = {}
            for line in meminfo.read_text(encoding="utf-8", errors="ignore").splitlines():
                if ":" not in line:
                    continue
                key, rest = line.split(":", 1)
                parts = rest.strip().split()
                if parts and parts[0].isdigit():
                    values[key] = int(parts[0])
            total_kb = values.get("MemTotal")
            avail_kb = values.get("MemAvailable") or values.get("MemFree")
            kib_in_gib = 1024 * 1024
            return (
                total_kb / kib_in_gib if total_kb else None,
                avail_kb / kib_in_gib if avail_kb else None,
            )
        except Exception:
            pass

    return None, None


def _get_free_disk_gb(target_dir: Optional[Path]) -> Optional[float]:
    path = target_dir or Path.home()
    while not path.exists() and path.parent != path:
        path = path.parent
    try:
        usage = shutil.disk_usage(path)
        return usage.free / (1024**3)
    except OSError:
        return None


def recommend_concurrent_downloads(output_dir: Optional[Path] = None) -> SystemCapacityReport:
    """Analiza CPU, RAM disponible y disco para recomendar descargas simultáneas sin saturar el equipo."""
    cpu_count = max(1, os.cpu_count() or 1)
    total_ram_gb, available_ram_gb = _get_memory_gb()
    free_disk_gb = _get_free_disk_gb(output_dir)

    if cpu_count <= 2:
        cpu_limit = 1
    elif cpu_count <= 4:
        cpu_limit = 2
    else:
        cpu_limit = min(8, cpu_count // 2)

    ram_limit = 8
    if available_ram_gb is not None:
        ram_limit = 1 if available_ram_gb <= 1.5 else max(1, int((available_ram_gb - 1.5) / 0.4))
    elif total_ram_gb is not None:
        ram_limit = max(1, int((total_ram_gb * 0.5) / 0.4))

    disk_limit = 8
    if free_disk_gb is not None:
        if free_disk_gb < 0.5:
            disk_limit = 1
        elif free_disk_gb < 2.0:
            disk_limit = 2

    recommended = max(1, min(cpu_limit, ram_limit, disk_limit, 8))

    if recommended == disk_limit and free_disk_gb is not None and free_disk_gb < 2.0:
        reason = "Limitado por poco espacio libre en disco."
    elif recommended == ram_limit and available_ram_gb is not None and ram_limit < cpu_limit:
        reason = "Limitado por la memoria RAM disponible actualmente."
    elif recommended == 8:
        reason = "Tope óptimo de 8 hilos para evitar saturar red/CPU y bloqueos por tasa."
    else:
        reason = "Equilibrio calculado según núcleos CPU y RAM disponible sin saturar el sistema."

    return SystemCapacityReport(
        cpu_count=cpu_count,
        total_ram_gb=total_ram_gb,
        available_ram_gb=available_ram_gb,
        free_disk_gb=free_disk_gb,
        recommended_downloads=recommended,
        reason=reason,
    )
