"""Organización de descargas existentes y futuras por Artista / Álbum."""

from __future__ import annotations

import re
import shutil
from dataclasses import dataclass, field
from pathlib import Path
from typing import Optional

import mutagen

from .config import SUPPORTED_FORMATS

UNKNOWN_ARTIST_DIR = "Artista desconocido"
UNKNOWN_ALBUM_DIR = "Álbum desconocido"
INVALID_DIR_RE = re.compile(r'[<>:"/\\|?*\x00-\x1f]')


@dataclass
class OrganizeItemResult:
    """Resultado individual al organizar un archivo existente."""

    source: Path
    destination: Optional[Path]
    status: str  # "moved" | "already_organized" | "skipped" | "error"
    detail: str = ""


@dataclass
class OrganizeSummary:
    """Resumen global de la organización de archivos ya descargados."""

    moved: int = 0
    already_organized: int = 0
    skipped: int = 0
    errors: int = 0
    items: list[OrganizeItemResult] = field(default_factory=list)


def sanitize_dir_name(name: str, fallback: str) -> str:
    """Limpia un nombre de artista o álbum para usarlo como carpeta."""
    cleaned = INVALID_DIR_RE.sub("_", (name or "").strip()).strip(" .")
    return cleaned[:160] or fallback


def resolve_track_output_dir(base_dir: Path, artist: str = "", album: str = "") -> Path:
    """Calcula la subcarpeta base_dir/Artista/Álbum para una pista."""
    artist_dir = sanitize_dir_name(artist, UNKNOWN_ARTIST_DIR)
    album_dir = sanitize_dir_name(album, UNKNOWN_ALBUM_DIR)
    return base_dir / artist_dir / album_dir


def _first_tag(tags: object, *keys: str) -> str:
    if not tags:
        return ""
    for key in keys:
        try:
            val = tags.get(key)  # type: ignore[attr-defined]
        except Exception:
            val = None
        if isinstance(val, (list, tuple)) and val:
            text = str(val[0]).strip()
            if text:
                return text
        elif isinstance(val, str) and val.strip():
            return val.strip()
    return ""


def extract_audio_artist_album(file_path: Path) -> tuple[str, str]:
    """Extrae (artista, álbum) desde metadatos incrustados o nombre de archivo."""
    artist = ""
    album = ""
    try:
        audio = mutagen.File(file_path, easy=True)
        artist = _first_tag(audio, "artist", "albumartist")
        album = _first_tag(audio, "album")
    except Exception:
        pass

    if not artist and " - " in file_path.stem:
        artist = file_path.stem.split(" - ", 1)[0].strip()

    return artist, album


def organize_downloaded_files(base_dir: Path) -> OrganizeSummary:
    """Reorganiza los archivos de audio existentes en base_dir/Artista/Álbum."""
    summary = OrganizeSummary()
    if not base_dir.is_dir():
        return summary

    audio_exts = {f".{ext.lower()}" for ext in SUPPORTED_FORMATS}
    candidates = [
        p
        for p in sorted(base_dir.rglob("*"))
        if p.is_file() and p.suffix.lower() in audio_exts
    ]

    for file_path in candidates:
        artist, album = extract_audio_artist_album(file_path)
        target_dir = resolve_track_output_dir(base_dir, artist, album)
        target_path = target_dir / file_path.name

        if file_path.resolve() == target_path.resolve():
            summary.already_organized += 1
            summary.items.append(
                OrganizeItemResult(file_path, target_path, "already_organized")
            )
            continue

        if target_path.exists():
            summary.skipped += 1
            summary.items.append(
                OrganizeItemResult(
                    file_path,
                    target_path,
                    "skipped",
                    "Ya existe un archivo con el mismo nombre en destino",
                )
            )
            continue

        try:
            target_dir.mkdir(parents=True, exist_ok=True)
            shutil.move(str(file_path), str(target_path))
            summary.moved += 1
            summary.items.append(OrganizeItemResult(file_path, target_path, "moved"))
        except Exception as exc:
            summary.errors += 1
            summary.items.append(
                OrganizeItemResult(file_path, target_path, "error", str(exc))
            )

    for dir_path in sorted(
        (p for p in base_dir.rglob("*") if p.is_dir()),
        key=lambda p: len(p.parts),
        reverse=True,
    ):
        try:
            if not any(dir_path.iterdir()):
                dir_path.rmdir()
        except OSError:
            pass

    return summary
