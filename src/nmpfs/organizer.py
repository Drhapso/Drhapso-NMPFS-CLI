"""Organización de descargas existentes y futuras por Artista / Álbum."""

from __future__ import annotations

import os
import re
import shutil
from dataclasses import dataclass, field
from pathlib import Path
from typing import Optional

import mutagen

from .config import SUPPORTED_FORMATS, SUPPORTED_VIDEO_FORMATS
from .metadata import TrackInfo

UNKNOWN_ARTIST_DIR = "Artista desconocido"
UNKNOWN_ALBUM_DIR = "Álbum desconocido"
INVALID_DIR_RE = re.compile(r'[<>:"/\\|?*\x00-\x1f]')


@dataclass
class OrganizeItemResult:
    """Resultado individual al organizar un archivo existente."""

    source: Path
    destination: Optional[Path]
    status: str  # "moved" | "overwritten" | "already_organized" | "skipped" | "error"
    detail: str = ""


@dataclass
class OrganizeSummary:
    """Resumen global de la organización de archivos ya descargados."""

    moved: int = 0
    overwritten: int = 0
    already_organized: int = 0
    skipped: int = 0
    errors: int = 0
    items: list[OrganizeItemResult] = field(default_factory=list)


def sanitize_dir_name(name: str, fallback: str) -> str:
    """Limpia un nombre de artista o álbum para usarlo como carpeta."""
    cleaned = INVALID_DIR_RE.sub("_", (name or "").strip()).strip(" .")
    # En Windows, evitar nombres reservados
    if os.name == "nt":
        reserved = {"CON", "PRN", "AUX", "NUL", "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
                    "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"}
        upper = cleaned.upper()
        if upper in reserved or upper.rstrip(".") in reserved:
            cleaned = "_" + cleaned
    return cleaned[:160] or fallback


def _enable_long_paths(path: Path) -> Path:
    """En Windows, habilita rutas largas (>260 chars) si el SO lo soporta."""
    if os.name == "nt":
        try:
            abs_path = path.resolve()
            if len(str(abs_path)) > 240:
                return Path("\\\\?\\" + str(abs_path))
        except Exception:
            pass
    return path


def resolve_track_output_dir(base_dir: Path, artist: str = "", album: str = "") -> Path:
    """Calcula la subcarpeta base_dir/Artista/Álbum para una pista."""
    base_dir = _enable_long_paths(base_dir)
    artist_dir = sanitize_dir_name(artist, UNKNOWN_ARTIST_DIR)
    album_dir = sanitize_dir_name(album, UNKNOWN_ALBUM_DIR)
    return _enable_long_paths(base_dir / artist_dir / album_dir)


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


def _norm_text(value: str) -> str:
    return " ".join((value or "").split()).casefold()


def _sanitize_name(value: str) -> str:
    return INVALID_DIR_RE.sub("_", (value or "").strip()).strip(" .")[:160]


def _extract_audio_artist_title(file_path: Path) -> tuple[str, str]:
    """Extrae (artista, título) desde metadatos o nombre de archivo."""
    artist = ""
    title = ""
    try:
        audio = mutagen.File(file_path, easy=True)
        artist = _first_tag(audio, "artist", "albumartist")
        title = _first_tag(audio, "title")
    except Exception:
        pass

    if " - " in file_path.stem:
        stem_artist, stem_title = file_path.stem.split(" - ", 1)
        if not artist:
            artist = stem_artist.strip()
        if not title:
            title = stem_title.strip()

    return artist, title


def scan_existing_tracks(
    tracks: list[TrackInfo],
    base_dir: Path,
    target_exts: Optional[set[str]] = None,
) -> tuple[list[TrackInfo], list[tuple[TrackInfo, Path]]]:
    """Escanea base_dir (y subcarpetas) para omitir pistas válidas que ya existen."""
    if not base_dir.is_dir():
        return list(tracks), []

    all_exts = {f".{ext.lower()}" for ext in (*SUPPORTED_FORMATS, *SUPPORTED_VIDEO_FORMATS)}
    allowed_exts = (
        {e.lower() if e.startswith(".") else f".{e.lower()}" for e in target_exts}
        if target_exts
        else all_exts
    )
    by_stem: dict[str, Path] = {}
    disk_files: list[Path] = []

    for file_path in sorted(base_dir.rglob("*")):
        if not file_path.is_file() or file_path.suffix.lower() not in allowed_exts:
            continue
        try:
            if file_path.stat().st_size <= 0:
                continue
        except OSError:
            continue
        disk_files.append(file_path)
        stem_key = _norm_text(file_path.stem)
        if stem_key and stem_key not in by_stem:
            by_stem[stem_key] = file_path

    # Paso 1 (rápido, sin abrir Mutagen): coincidencia por nombre de archivo
    matched_by_idx: dict[int, Path] = {}
    unresolved_idxs: list[int] = []
    for idx, track in enumerate(tracks):
        matched_path: Optional[Path] = None
        if not track.direct_url or track.artist:
            stem_key = _norm_text(_sanitize_name(track.display_name))
            matched_path = by_stem.get(stem_key)
        if matched_path is not None:
            matched_by_idx[idx] = matched_path
        else:
            unresolved_idxs.append(idx)

    # Paso 2: solo leer etiquetas Mutagen si quedan pistas sin coincidencia por nombre
    if unresolved_idxs and disk_files:
        by_artist_title: dict[tuple[str, str], Path] = {}
        for file_path in disk_files:
            artist, title = _extract_audio_artist_title(file_path)
            if artist and title:
                for a_cand, t_cand in (
                    (artist, title),
                    (_sanitize_name(artist), _sanitize_name(title)),
                ):
                    pair = (_norm_text(a_cand), _norm_text(t_cand))
                    if pair[0] and pair[1] and pair not in by_artist_title:
                        by_artist_title[pair] = file_path

        for idx in unresolved_idxs:
            track = tracks[idx]
            if track.artist and track.title:
                for a_cand, t_cand in (
                    (track.artist, track.title),
                    (_sanitize_name(track.artist), _sanitize_name(track.title)),
                ):
                    pair = (_norm_text(a_cand), _norm_text(t_cand))
                    if pair in by_artist_title:
                        matched_by_idx[idx] = by_artist_title[pair]
                        break

    pending: list[TrackInfo] = []
    existing: list[tuple[TrackInfo, Path]] = []
    for idx, track in enumerate(tracks):
        mp = matched_by_idx.get(idx)
        if mp is not None:
            existing.append((track, mp))
        else:
            pending.append(track)

    return pending, existing


def organize_downloaded_files(base_dir: Path) -> OrganizeSummary:
    """Reorganiza los archivos de audio existentes en base_dir/Artista/Álbum."""
    summary = OrganizeSummary()
    base_dir = _enable_long_paths(base_dir)
    if not base_dir.is_dir():
        return summary

    audio_exts = {f".{ext.lower()}" for ext in (*SUPPORTED_FORMATS, *SUPPORTED_VIDEO_FORMATS)}
    candidates = [
        p
        for p in sorted(base_dir.rglob("*"))
        if p.is_file() and p.suffix.lower() in audio_exts
    ]

    for file_path in candidates:
        artist, album = extract_audio_artist_album(file_path)
        target_dir = resolve_track_output_dir(base_dir, artist, album)
        target_path = target_dir / file_path.name

        try:
            # Usar resolve() solo para comparación, no para mover
            if file_path.resolve() == target_path.resolve():
                summary.already_organized += 1
                summary.items.append(
                    OrganizeItemResult(file_path, target_path, "already_organized")
                )
                continue
        except Exception:
            pass

        try:
            target_dir.mkdir(parents=True, exist_ok=True)
            overwritten = target_path.exists()
            if overwritten:
                target_path.unlink()
            # En Windows con rutas largas, usar shutil.move con strings
            shutil.move(str(file_path), str(target_path))
            if overwritten:
                summary.overwritten += 1
                summary.items.append(
                    OrganizeItemResult(
                        file_path,
                        target_path,
                        "overwritten",
                        "Archivo existente sobrescrito",
                    )
                )
            else:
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
