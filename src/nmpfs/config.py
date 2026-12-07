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
    audio_format: str = "mp3"
    audio_quality: str = "0"  # 0 = mejor calidad en yt-dlp
    embed_metadata: bool = True
    embed_cover: bool = True
    organize_by_artist_album: bool = False
    concurrent_downloads: int = 2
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
            return cfg
        except (OSError, json.JSONDecodeError, TypeError):
            return cls()
