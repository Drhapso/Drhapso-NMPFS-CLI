"""Buscador interno multiplataforma (YouTube, SoundCloud e iTunes)."""

from __future__ import annotations

import json
import os
import subprocess
from dataclasses import dataclass
from typing import Optional

import httpx

from .metadata import DEFAULT_HEADERS, TrackInfo


@dataclass
class SearchResult:
    """Resultado unificado de búsqueda en la red."""

    platform: str
    title: str
    artist: str = ""
    album: str = ""
    duration_ms: Optional[int] = None
    url: Optional[str] = None
    cover_url: Optional[str] = None

    def to_track_info(self) -> TrackInfo:
        return TrackInfo(
            title=self.title,
            artist=self.artist,
            album=self.album,
            duration_ms=self.duration_ms,
            cover_url=self.cover_url,
            direct_url=self.url,
        )


class MediaSearcher:
    """Busca canciones por nombre o artista en múltiples plataformas disponibles."""

    def __init__(self, yt_dlp_bin: Optional[str] = None, timeout: float = 15.0) -> None:
        self.yt_dlp_bin = yt_dlp_bin
        self.timeout = timeout

    def search_itunes(self, query: str, limit: int = 6) -> list[SearchResult]:
        """Busca metadatos oficiales en el catálogo público de iTunes."""
        try:
            with httpx.Client(timeout=self.timeout, headers=DEFAULT_HEADERS) as client:
                r = client.get(
                    "https://itunes.apple.com/search",
                    params={"term": query, "entity": "song", "limit": limit},
                )
                r.raise_for_status()
                items = r.json().get("results", [])
        except Exception:
            return []

        results: list[SearchResult] = []
        for item in items:
            title = item.get("trackName", "").strip()
            if not title:
                continue
            art = item.get("artworkUrl100", "")
            if art:
                art = art.replace("100x100bb", "600x600bb")
            results.append(
                SearchResult(
                    platform="iTunes",
                    title=title,
                    artist=item.get("artistName", ""),
                    album=item.get("collectionName", ""),
                    duration_ms=item.get("trackTimeMillis"),
                    url=None,  # Usa búsqueda de audio + tags oficiales
                    cover_url=art or None,
                )
            )
        return results

    def search_ytdlp(
        self,
        prefix: str,
        platform_name: str,
        query: str,
        limit: int = 6,
    ) -> list[SearchResult]:
        """Busca en YouTube o SoundCloud usando yt-dlp sin API keys."""
        if not self.yt_dlp_bin:
            return []
        cmd = [
            self.yt_dlp_bin,
            "--dump-single-json",
            "--flat-playlist",
            "--no-warnings",
            "--ignore-config",
            f"{prefix}{limit}:{query}",
        ]
        creation_flags = subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0
        try:
            proc = subprocess.run(
                cmd,
                capture_output=True,
                text=True,
                encoding="utf-8",
                errors="replace",
                timeout=25,
                creationflags=creation_flags,
            )
            if proc.returncode != 0 or not proc.stdout.strip():
                return []
            data = json.loads(proc.stdout)
        except Exception:
            return []

        results: list[SearchResult] = []
        for entry in data.get("entries") or []:
            if not isinstance(entry, dict):
                continue
            title = (entry.get("title") or "").strip()
            url = entry.get("webpage_url") or entry.get("url")
            if not title or not url:
                continue
            dur = entry.get("duration")
            results.append(
                SearchResult(
                    platform=platform_name,
                    title=title,
                    artist=(entry.get("uploader") or entry.get("channel") or "").strip(),
                    album="",
                    duration_ms=int(dur * 1000) if isinstance(dur, (int, float)) else None,
                    url=url,
                )
            )
        return results

    def search_all(
        self,
        query: str,
        platforms: tuple[str, ...] = ("youtube", "soundcloud", "itunes"),
        limit_per_platform: int = 5,
    ) -> list[SearchResult]:
        """Ejecuta la búsqueda en todas las plataformas solicitadas."""
        combined: list[SearchResult] = []
        if "youtube" in platforms:
            combined.extend(self.search_ytdlp("ytsearch", "YouTube", query, limit=limit_per_platform))
        if "soundcloud" in platforms:
            combined.extend(self.search_ytdlp("scsearch", "SoundCloud", query, limit=limit_per_platform))
        if "itunes" in platforms:
            combined.extend(self.search_itunes(query, limit=limit_per_platform))
        return combined
