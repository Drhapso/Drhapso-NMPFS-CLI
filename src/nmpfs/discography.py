"""Indexador de discografías completas por artista (MusicBrainz + iTunes)."""

from __future__ import annotations

import time
from dataclasses import dataclass
from typing import Callable, Optional

import httpx

from .metadata import TrackInfo

MB_HEADERS = {
    "User-Agent": "NMPFS/1.0 (https://github.com/drhapso/NoMoreSpotiPaid)",
    "Accept": "application/json",
}


@dataclass
class ArtistCandidate:
    """Artista encontrado al indexar."""

    id: str
    name: str
    country: str = ""
    disambiguation: str = ""
    source: str = "musicbrainz"


@dataclass
class AlbumRelease:
    """Lanzamiento (álbum, EP o sencillo) dentro de una discografía."""

    id: str
    title: str
    release_type: str = "Album"
    year: str = ""
    cover_url: Optional[str] = None
    source: str = "musicbrainz"


class DiscographyIndexer:
    """Indexa la discografía completa y detallada de un artista desde fuentes abiertas."""

    def __init__(self, timeout: float = 20.0) -> None:
        self.timeout = timeout
        self._last_mb_req = 0.0

    def _mb_get(self, client: httpx.Client, url: str, params: dict) -> dict:
        elapsed = time.monotonic() - self._last_mb_req
        if elapsed < 1.05:
            time.sleep(1.05 - elapsed)
        r = client.get(url, params=params, headers=MB_HEADERS)
        self._last_mb_req = time.monotonic()
        r.raise_for_status()
        return r.json()

    def search_artists(self, name: str, limit: int = 8) -> list[ArtistCandidate]:
        """Busca un artista por nombre en MusicBrainz con respaldo en iTunes."""
        cleaned = name.strip()
        if not cleaned:
            return []

        try:
            with httpx.Client(timeout=self.timeout) as client:
                data = self._mb_get(
                    client,
                    "https://musicbrainz.org/ws/2/artist/",
                    {"query": cleaned, "fmt": "json", "limit": limit},
                )
            artists: list[ArtistCandidate] = []
            for a in data.get("artists", []):
                if not a.get("id") or not a.get("name"):
                    continue
                artists.append(
                    ArtistCandidate(
                        id=a["id"],
                        name=a["name"],
                        country=a.get("country", ""),
                        disambiguation=a.get("disambiguation", ""),
                        source="musicbrainz",
                    )
                )
            if artists:
                return artists
        except Exception:
            pass

        return self._search_artists_itunes(cleaned, limit=limit)

    def _search_artists_itunes(self, name: str, limit: int = 8) -> list[ArtistCandidate]:
        try:
            with httpx.Client(timeout=self.timeout) as client:
                r = client.get(
                    "https://itunes.apple.com/search",
                    params={"term": name, "entity": "musicArtist", "limit": limit},
                )
                r.raise_for_status()
                items = r.json().get("results", [])
            return [
                ArtistCandidate(
                    id=str(a["artistId"]),
                    name=a.get("artistName", ""),
                    disambiguation=a.get("primaryGenreName", ""),
                    source="itunes",
                )
                for a in items
                if a.get("artistId") and a.get("artistName")
            ]
        except Exception:
            return []

    def fetch_discography(
        self,
        artist: ArtistCandidate,
        on_status: Optional[Callable[[str], None]] = None,
    ) -> list[AlbumRelease]:
        """Obtiene el listado completo de álbumes, EPs y sencillos del artista."""
        if artist.source == "itunes":
            return self._fetch_discography_itunes(artist.id)

        releases: list[AlbumRelease] = []
        seen: set[tuple[str, str]] = set()
        offset = 0
        limit = 100

        with httpx.Client(timeout=self.timeout) as client:
            while True:
                if on_status:
                    on_status(f"Indexando discografía en MusicBrainz ({len(releases)} lanzamientos)...")
                data = self._mb_get(
                    client,
                    "https://musicbrainz.org/ws/2/release-group",
                    {
                        "artist": artist.id,
                        "fmt": "json",
                        "limit": limit,
                        "offset": offset,
                    },
                )
                groups = data.get("release-groups", [])
                if not groups:
                    break
                for rg in groups:
                    title = (rg.get("title") or "").strip()
                    if not title:
                        continue
                    ptype = rg.get("primary-type") or "Other"
                    sec_types = rg.get("secondary-types") or []
                    if ptype not in ("Album", "EP", "Single"):
                        continue
                    label = f"{ptype} ({', '.join(sec_types)})" if sec_types else ptype
                    key = (title.lower(), label)
                    if key in seen:
                        continue
                    seen.add(key)
                    first_date = rg.get("first-release-date") or ""
                    year = first_date[:4] if len(first_date) >= 4 else ""
                    releases.append(
                        AlbumRelease(
                            id=rg["id"],
                            title=title,
                            release_type=label,
                            year=year,
                            cover_url=f"https://coverartarchive.org/release-group/{rg['id']}/front-500",
                            source="musicbrainz",
                        )
                    )
                total = data.get("release-group-count", 0)
                offset += len(groups)
                if offset >= total:
                    break

        releases.sort(key=lambda r: (r.year or "9999", r.title.lower()))
        return releases

    def _fetch_discography_itunes(self, artist_id: str) -> list[AlbumRelease]:
        try:
            with httpx.Client(timeout=self.timeout) as client:
                r = client.get(
                    "https://itunes.apple.com/lookup",
                    params={"id": artist_id, "entity": "album", "limit": 200},
                )
                r.raise_for_status()
                items = r.json().get("results", [])
        except Exception:
            return []

        releases: list[AlbumRelease] = []
        for item in items:
            if item.get("wrapperType") != "collection":
                continue
            title = item.get("collectionName", "").strip()
            if not title:
                continue
            rdate = item.get("releaseDate", "")
            art = (item.get("artworkUrl100") or "").replace("100x100bb", "600x600bb")
            releases.append(
                AlbumRelease(
                    id=str(item["collectionId"]),
                    title=title,
                    release_type=item.get("collectionType", "Album"),
                    year=rdate[:4] if len(rdate) >= 4 else "",
                    cover_url=art or None,
                    source="itunes",
                )
            )
        releases.sort(key=lambda r: (r.year or "9999", r.title.lower()))
        return releases

    def fetch_album_tracks(self, artist_name: str, release: AlbumRelease) -> list[TrackInfo]:
        """Obtiene la lista completa de canciones de un lanzamiento."""
        if release.source == "itunes":
            return self._fetch_album_tracks_itunes(artist_name, release)

        with httpx.Client(timeout=self.timeout) as client:
            data = self._mb_get(
                client,
                "https://musicbrainz.org/ws/2/release",
                {
                    "release-group": release.id,
                    "inc": "recordings",
                    "fmt": "json",
                    "limit": 10,
                },
            )
        candidates = data.get("releases") or []
        if not candidates:
            return []

        # Elegir la edición con más pistas (edición estándar/completa)
        best = max(
            candidates,
            key=lambda rel: sum(len(m.get("tracks") or []) for m in (rel.get("media") or [])),
        )
        tracks: list[TrackInfo] = []
        for medium in best.get("media") or []:
            for tr in medium.get("tracks") or []:
                title = (tr.get("title") or (tr.get("recording") or {}).get("title") or "").strip()
                if not title:
                    continue
                length = tr.get("length") or (tr.get("recording") or {}).get("length")
                tracks.append(
                    TrackInfo(
                        title=title,
                        artist=artist_name,
                        album=release.title,
                        duration_ms=int(length) if isinstance(length, int) else None,
                        cover_url=release.cover_url,
                        track_number=len(tracks) + 1,
                    )
                )
        return tracks

    def _fetch_album_tracks_itunes(self, artist_name: str, release: AlbumRelease) -> list[TrackInfo]:
        try:
            with httpx.Client(timeout=self.timeout) as client:
                r = client.get(
                    "https://itunes.apple.com/lookup",
                    params={"id": release.id, "entity": "song", "limit": 200},
                )
                r.raise_for_status()
                items = r.json().get("results", [])
        except Exception:
            return []

        tracks: list[TrackInfo] = []
        for item in items:
            if item.get("wrapperType") != "track":
                continue
            title = (item.get("trackName") or "").strip()
            if not title:
                continue
            tracks.append(
                TrackInfo(
                    title=title,
                    artist=item.get("artistName") or artist_name,
                    album=release.title,
                    duration_ms=item.get("trackTimeMillis"),
                    cover_url=release.cover_url,
                    track_number=item.get("trackNumber") or (len(tracks) + 1),
                )
            )
        return tracks
