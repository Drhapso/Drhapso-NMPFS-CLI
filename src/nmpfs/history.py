"""Historial de playlists descargadas para detectar únicamente pistas nuevas."""

from __future__ import annotations

import json
from dataclasses import asdict, dataclass, field
from datetime import datetime, timezone
from pathlib import Path
from typing import Optional

from .config import DEFAULT_CONFIG_DIR, SUPPORTED_FORMATS, SUPPORTED_VIDEO_FORMATS, AppConfig
from .downloader import resolve_target_dir, sanitize_filename
from .metadata import TrackInfo, parse_spotify_target

DEFAULT_HISTORY_PATH = DEFAULT_CONFIG_DIR / "history.json"
DEFAULT_LOGS_DIR = DEFAULT_CONFIG_DIR / "logs"
LATEST_JOB_PATH = DEFAULT_LOGS_DIR / "latest_job.json"


def normalize_playlist_key(target: str) -> Optional[str]:
    """Devuelve una clave canónica si el enlace corresponde a una playlist o álbum."""
    sp = parse_spotify_target(target)
    if sp:
        kind, sp_id = sp
        if kind in ("playlist", "album", "show"):
            return f"spotify:{kind}:{sp_id}"
    return None


def track_key(track: TrackInfo) -> str:
    """Identificador estable de una pista para comparar descargas previas."""
    if track.track_id:
        return f"id:{track.track_id}"
    artist = track.artist.strip().lower()
    title = track.title.strip().lower()
    return f"name:{artist}::{title}"


@dataclass
class PlaylistRecord:
    """Registro de una playlist previamente descargada."""

    url: str
    title: str = ""
    last_updated: str = ""
    track_keys: list[str] = field(default_factory=list)


@dataclass
class PlaylistHistory:
    """Gestiona el historial persistente de playlists en ~/.nmpfs/history.json."""

    last_playlist_key: str = ""
    playlists: dict[str, PlaylistRecord] = field(default_factory=dict)

    def get_last_playlist(self) -> Optional[PlaylistRecord]:
        if not self.last_playlist_key:
            return None
        return self.playlists.get(self.last_playlist_key)

    def find_new_tracks(self, key: str, tracks: list[TrackInfo]) -> tuple[bool, list[TrackInfo]]:
        """Devuelve (existe_en_historial, pistas_nuevas) para la clave dada."""
        rec = self.playlists.get(key)
        if not rec or not rec.track_keys:
            return False, list(tracks)
        known = set(rec.track_keys)
        new_tracks = [t for t in tracks if track_key(t) not in known]
        return True, new_tracks

    def record_downloads(
        self,
        key: str,
        url: str,
        downloaded_tracks: list[TrackInfo],
        title: str = "",
    ) -> None:
        """Agrega las pistas descargadas con éxito al historial de la playlist."""
        existing = self.playlists.get(key)
        keys = list(existing.track_keys) if existing else []
        seen = set(keys)
        for t in downloaded_tracks:
            k = track_key(t)
            if k not in seen:
                seen.add(k)
                keys.append(k)

        self.playlists[key] = PlaylistRecord(
            url=url,
            title=title or (existing.title if existing else ""),
            last_updated=datetime.now(timezone.utc).isoformat(timespec="seconds"),
            track_keys=keys,
        )
        self.last_playlist_key = key

    def save(self, path: Path = DEFAULT_HISTORY_PATH) -> None:
        path.parent.mkdir(parents=True, exist_ok=True)
        payload = {
            "last_playlist_key": self.last_playlist_key,
            "playlists": {k: asdict(v) for k, v in self.playlists.items()},
        }
        path.write_text(json.dumps(payload, indent=2, ensure_ascii=False), encoding="utf-8")

    @classmethod
    def load(cls, path: Path = DEFAULT_HISTORY_PATH) -> "PlaylistHistory":
        if not path.is_file():
            return cls()
        try:
            data = json.loads(path.read_text(encoding="utf-8"))
            playlists: dict[str, PlaylistRecord] = {}
            for k, v in (data.get("playlists") or {}).items():
                if isinstance(v, dict):
                    playlists[k] = PlaylistRecord(
                        url=str(v.get("url", "")),
                        title=str(v.get("title", "")),
                        last_updated=str(v.get("last_updated", "")),
                        track_keys=list(v.get("track_keys") or []),
                    )
            return cls(
                last_playlist_key=str(data.get("last_playlist_key", "")),
                playlists=playlists,
            )
        except (OSError, json.JSONDecodeError, TypeError):
            return cls()


def _target_extensions(config: AppConfig) -> set[str]:
    if config.media_mode == "audio":
        return {f".{config.audio_format.lower()}"}
    if config.media_mode == "video":
        return {f".{config.video_format.lower()}"}
    return {f".{config.audio_format.lower()}", f".{config.video_format.lower()}"}


def scan_existing_downloads(
    tracks: list[TrackInfo],
    config: AppConfig,
) -> tuple[list[TrackInfo], list[tuple[TrackInfo, Path]]]:
    """Escanea la carpeta de salida para detectar pistas ya descargadas y evitar duplicados."""
    base_dir = Path(config.output_dir)
    if not base_dir.is_dir():
        return list(tracks), []

    all_media_exts = {f".{e}" for e in (*SUPPORTED_FORMATS, *SUPPORTED_VIDEO_FORMATS)}
    target_exts = _target_extensions(config)

    # Indexar archivos existentes en disco (omitiendo temporales .part / .ytdl)
    disk_by_stem: dict[str, Path] = {}
    for file_path in base_dir.rglob("*"):
        if not file_path.is_file():
            continue
        ext = file_path.suffix.lower()
        if ext not in all_media_exts or ext not in target_exts:
            continue
        if file_path.stat().st_size <= 0:
            continue
        disk_by_stem.setdefault(file_path.stem.strip().lower(), file_path)

    pending: list[TrackInfo] = []
    duplicates: list[tuple[TrackInfo, Path]] = []

    for t in tracks:
        expected_dir = resolve_target_dir(t, config)
        safe_display = sanitize_filename(t.display_name).lower()
        safe_title = sanitize_filename(t.title).lower()

        matched_path: Optional[Path] = None
        for ext in target_exts:
            exact = expected_dir / f"{sanitize_filename(t.display_name)}{ext}"
            if exact.is_file() and exact.stat().st_size > 0:
                matched_path = exact
                break

        if not matched_path:
            matched_path = disk_by_stem.get(safe_display)
            if not matched_path and not t.artist:
                matched_path = disk_by_stem.get(safe_title)

        if matched_path:
            duplicates.append((t, matched_path))
        else:
            pending.append(t)

    return pending, duplicates


@dataclass
class JobTrackEntry:
    """Estado persistente de una pista dentro de un trabajo masivo."""

    key: str
    title: str
    artist: str = ""
    album: str = ""
    duration_ms: Optional[int] = None
    cover_url: Optional[str] = None
    direct_url: Optional[str] = None
    track_number: Optional[int] = None
    track_id: Optional[str] = None
    status: str = "pending"  # pending | completed | skipped_duplicate | failed
    file_path: str = ""
    error: str = ""

    def to_track_info(self) -> TrackInfo:
        return TrackInfo(
            title=self.title,
            artist=self.artist,
            album=self.album,
            duration_ms=self.duration_ms,
            cover_url=self.cover_url,
            direct_url=self.direct_url,
            track_number=self.track_number,
            track_id=self.track_id,
        )


@dataclass
class DownloadJobLog:
    """Log persistente de una descarga masiva para validar, reanudar o reintentar."""

    job_id: str
    source_label: str
    created_at: str
    output_dir: str
    media_mode: str
    entries: list[JobTrackEntry] = field(default_factory=list)
    log_path: str = ""

    @classmethod
    def create(
        cls,
        source_label: str,
        tracks: list[TrackInfo],
        config: AppConfig,
        skipped_duplicates: Optional[list[tuple[TrackInfo, Path]]] = None,
        logs_dir: Path = DEFAULT_LOGS_DIR,
    ) -> "DownloadJobLog":
        now = datetime.now(timezone.utc)
        job_id = now.strftime("%Y%m%d_%H%M%S")
        dup_map = {track_key(t): str(p) for t, p in (skipped_duplicates or [])}

        entries: list[JobTrackEntry] = []
        for t in tracks:
            k = track_key(t)
            is_dup = k in dup_map
            entries.append(
                JobTrackEntry(
                    key=k,
                    title=t.title,
                    artist=t.artist,
                    album=t.album,
                    duration_ms=t.duration_ms,
                    cover_url=t.cover_url,
                    direct_url=t.direct_url,
                    track_number=t.track_number,
                    track_id=t.track_id,
                    status="skipped_duplicate" if is_dup else "pending",
                    file_path=dup_map.get(k, ""),
                )
            )
        log_file = logs_dir / f"job_{job_id}.json"
        return cls(
            job_id=job_id,
            source_label=source_label,
            created_at=now.isoformat(timespec="seconds"),
            output_dir=config.output_dir,
            media_mode=config.media_mode,
            entries=entries,
            log_path=str(log_file),
        )

    def mark_result(self, track: TrackInfo, success: bool, file_path: Optional[Path], error: Optional[str]) -> None:
        k = track_key(track)
        for e in self.entries:
            if e.key == k and e.status in ("pending", "failed"):
                e.status = "completed" if success else "failed"
                e.file_path = str(file_path or "")
                e.error = error or ""
                break

    def validate_against_disk(self) -> dict[str, int]:
        """Revalida el log contra los archivos reales en disco antes de reanudar."""
        for e in self.entries:
            if e.status in ("completed", "skipped_duplicate") and e.file_path:
                if not Path(e.file_path).is_file():
                    e.status = "pending"
                    e.file_path = ""
        return self.counts()

    def counts(self) -> dict[str, int]:
        summary = {"completed": 0, "skipped_duplicate": 0, "failed": 0, "pending": 0}
        for e in self.entries:
            summary[e.status] = summary.get(e.status, 0) + 1
        return summary

    def retryable_tracks(self) -> list[TrackInfo]:
        return [e.to_track_info() for e in self.entries if e.status in ("pending", "failed")]

    def save(self, latest_path: Path = LATEST_JOB_PATH) -> None:
        latest_path.parent.mkdir(parents=True, exist_ok=True)
        payload = {
            "job_id": self.job_id,
            "source_label": self.source_label,
            "created_at": self.created_at,
            "output_dir": self.output_dir,
            "media_mode": self.media_mode,
            "log_path": self.log_path,
            "entries": [asdict(e) for e in self.entries],
        }
        text = json.dumps(payload, indent=2, ensure_ascii=False)
        if self.log_path:
            lp = Path(self.log_path)
            lp.parent.mkdir(parents=True, exist_ok=True)
            lp.write_text(text, encoding="utf-8")
        latest_path.write_text(text, encoding="utf-8")

    @classmethod
    def load_latest(cls, latest_path: Path = LATEST_JOB_PATH) -> Optional["DownloadJobLog"]:
        if not latest_path.is_file():
            return None
        try:
            data = json.loads(latest_path.read_text(encoding="utf-8"))
            entries = [JobTrackEntry(**e) for e in (data.get("entries") or []) if isinstance(e, dict)]
            return cls(
                job_id=str(data.get("job_id", "")),
                source_label=str(data.get("source_label", "")),
                created_at=str(data.get("created_at", "")),
                output_dir=str(data.get("output_dir", "")),
                media_mode=str(data.get("media_mode", "audio")),
                entries=entries,
                log_path=str(data.get("log_path", "")),
            )
        except (OSError, json.JSONDecodeError, TypeError):
            return None
