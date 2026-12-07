"""Configuración persistente y detección de binarios (yt-dlp / ffmpeg) para NMPFS."""

from __future__ import annotations

import json
import os
import shutil
import sys
from dataclasses import asdict, dataclass, field
from pathlib import Path
from typing import Optional

SUPPORTED_FORMATS = ("mp3", "m4a", "flac", "opus", "wav", "aac", "ogg")
SUPPORTED_VIDEO_FORMATS = ("mp4", "mkv", "webm", "mov", "avi")
SUPPORTED_MEDIA_MODES = ("audio", "video", "both")
SUPPORTED_VIDEO_QUALITIES = ("best", "2160", "1440", "1080", "720", "480", "360")
SUPPORTED_LOSSLESS_PROFILES = ("auto", "hifi_16_44", "hires_24_48", "hires_24_96", "hires_24_192")
LOSSLESS_PROFILE_LABELS = {
    "auto": "Nativo de la fuente (sin reescalar)",
    "hifi_16_44": "HiFi CD (16-bit / 44.1 kHz)",
    "hires_24_48": "Hi-Res (24-bit / 48 kHz)",
    "hires_24_96": "Hi-Res Studio (24-bit / 96 kHz)",
    "hires_24_192": "Hi-Res Master (24-bit / 192 kHz)",
}
SUPPORTED_BROWSERS = ("", "chrome", "chromium", "edge", "firefox", "brave", "opera", "vivaldi")
DEFAULT_CONFIG_DIR = Path.home() / ".nmpfs"
DEFAULT_CONFIG_PATH = DEFAULT_CONFIG_DIR / "config.json"
DEFAULT_OUTPUT_DIR = Path.home() / "Music" / "NMPFS"

FALLBACK_BIN_DIRS = (
    Path.cwd() / "bin",
    Path(r"C:\Program Files (x86)\SpotifyBee\bin"),
    Path(r"C:\Program Files\SpotifyBee\bin"),
)


def find_binary(name: str, configured: Optional[str] = None) -> Optional[str]:
    """Localiza un ejecutable en la ruta configurada, PATH, ./bin o SpotifyBee/bin."""
    if configured:
        p = Path(configured)
        if p.is_file():
            return str(p)

    found = shutil.which(name)
    if found:
        return found

    exe_name = f"{name}.exe" if os.name == "nt" and not name.endswith(".exe") else name
    venv_bin = Path(sys.executable).resolve().parent / exe_name
    if venv_bin.is_file():
        return str(venv_bin)

    for folder in FALLBACK_BIN_DIRS:
        candidate = folder / exe_name
        if candidate.is_file():
            return str(candidate)
    return None


@dataclass
class AppConfig:
    """Preferencias de usuario para Drhapso Download Center NMPFS."""

    output_dir: str = field(default_factory=lambda: str(DEFAULT_OUTPUT_DIR))
    media_mode: str = "audio"  # "audio" | "video" | "both"
    audio_format: str = "mp3"
    audio_quality: str = "0"  # 0 = mejor calidad en yt-dlp
    lossless_profile: str = "auto"  # auto | hifi_16_44 | hires_24_48 | hires_24_96 | hires_24_192
    video_format: str = "mp4"
    video_quality: str = "best"
    organize_by_artist_album: bool = False  # Opcional, desactivado por defecto
    embed_metadata: bool = True
    embed_cover: bool = True
    cookies_browser: str = ""  # chrome, edge, firefox, brave, opera
    cookies_file: str = ""
    concurrent_downloads: int = 3
    spotify_client_id: str = ""
    spotify_client_secret: str = ""
    spotify_refresh_token: str = ""
    yt_dlp_path: str = ""
    ffmpeg_path: str = ""

    def resolved_yt_dlp(self) -> Optional[str]:
        return find_binary("yt-dlp", self.yt_dlp_path or None)

    def resolved_ffmpeg(self) -> Optional[str]:
        return find_binary("ffmpeg", self.ffmpeg_path or None)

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
            if cfg.lossless_profile not in SUPPORTED_LOSSLESS_PROFILES:
                cfg.lossless_profile = "auto"
            if cfg.video_format not in SUPPORTED_VIDEO_FORMATS:
                cfg.video_format = "mp4"
            if cfg.media_mode not in SUPPORTED_MEDIA_MODES:
                cfg.media_mode = "audio"
            cfg.concurrent_downloads = max(1, min(int(cfg.concurrent_downloads or 3), 8))
            return cfg
        except (OSError, json.JSONDecodeError, TypeError):
            return cls()
