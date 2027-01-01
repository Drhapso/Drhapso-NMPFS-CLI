"""Resolución de metadatos para enlaces de Spotify, URLs directas y búsquedas."""

from __future__ import annotations

import base64
import hashlib
import json
import re
import secrets
import threading
import time
from concurrent.futures import ThreadPoolExecutor, as_completed
from dataclasses import dataclass, field
from typing import Callable, Optional
from urllib.parse import urlencode

import httpx

SPOTIFY_URL_RE = re.compile(
    r"https?://open\.spotify\.com/(?:[^/]+/)*(track|album|playlist|episode|show|artist)/([a-zA-Z0-9]+)"
)
SPOTIFY_URI_RE = re.compile(r"spotify:(track|album|playlist|episode|show|artist):([a-zA-Z0-9]+)")
NEXT_DATA_RE = re.compile(
    r'<script[^>]*id="__NEXT_DATA__"[^>]*>(.*?)</script>', re.DOTALL | re.IGNORECASE
)

DEFAULT_HEADERS = {
    "User-Agent": (
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
        "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    )
}


@dataclass
class TrackInfo:
    """Representa una pista o episodio listo para descargar y etiquetar."""

    title: str
    artist: str = ""
    album: str = ""
    duration_ms: Optional[int] = None
    cover_url: Optional[str] = None
    direct_url: Optional[str] = None
    track_number: Optional[int] = None
    track_id: Optional[str] = None
    artist_ids: list[str] = field(default_factory=list)
    genres: list[str] = field(default_factory=list)

    @property
    def search_query(self) -> str:
        if self.direct_url:
            return self.direct_url
        if self.artist:
            return f"ytsearch1:{self.artist} - {self.title} audio"
        return f"ytsearch1:{self.title}"

    @property
    def display_name(self) -> str:
        return f"{self.artist} - {self.title}" if self.artist else self.title


@dataclass
class ResolveResult:
    """Resultado de resolución con origen y posibles advertencias."""

    tracks: list[TrackInfo]
    source: str = "direct"  # "spotify_api" | "spotify_embed" | "direct"
    warning: Optional[str] = None


def parse_spotify_target(text: str) -> Optional[tuple[str, str]]:
    """Extrae (tipo, id) de una URL o URI de Spotify."""
    cleaned = text.strip()
    m = SPOTIFY_URL_RE.search(cleaned) or SPOTIFY_URI_RE.search(cleaned)
    if not m:
        return None
    return m.group(1).lower(), m.group(2)


class MetadataResolver:
    """Resuelve enlaces de Spotify (API oficial o embed público), URLs y texto."""

    def __init__(
        self,
        client_id: str = "",
        client_secret: str = "",
        refresh_token: str = "",
        timeout: float = 15.0,
    ) -> None:
        self.client_id = client_id.strip()
        self.client_secret = client_secret.strip()
        self.refresh_token = refresh_token.strip()
        self.refresh_token_changed = False
        self.timeout = timeout
        self._token: Optional[str] = None

    def validate_credentials(self) -> tuple[bool, str]:
        """Prueba las credenciales contra Spotify OAuth2 y devuelve (ok, mensaje)."""
        if not self.client_id or not self.client_secret:
            return False, "Falta Client ID o Client Secret."
        try:
            with httpx.Client(timeout=self.timeout, headers=DEFAULT_HEADERS) as client:
                self._token = None
                self._get_spotify_token(client)
            return True, "Credenciales válidas: token de Spotify API obtenido correctamente."
        except httpx.HTTPStatusError as exc:
            detail = ""
            try:
                detail = exc.response.json().get("error_description") or exc.response.text
            except Exception:
                detail = str(exc)
            return False, f"Spotify rechazó las credenciales (HTTP {exc.response.status_code}): {detail}"
        except Exception as exc:
            return False, f"Error de red al validar credenciales: {exc}"

    def resolve_detailed(
        self,
        raw_input: str,
        on_status: Optional[Callable[[str], None]] = None,
    ) -> ResolveResult:
        """Resuelve una entrada devolviendo pistas, fuente usada y advertencias."""
        text = raw_input.strip()
        if not text:
            return ResolveResult(tracks=[], source="empty")

        sp = parse_spotify_target(text)
        if sp:
            kind, sp_id = sp
            warning: Optional[str] = None
            if self.client_id and self.client_secret:
                try:
                    tracks = self._resolve_spotify_api(kind, sp_id, on_status=on_status)
                    if tracks:
                        return ResolveResult(tracks=tracks, source="spotify_api")
                    warning = "Spotify API devolvió 0 pistas para este enlace."
                except httpx.HTTPStatusError as exc:
                    status = exc.response.status_code
                    if status in (400, 401):
                        warning = f"Credenciales inválidas o rechazadas por Spotify (HTTP {status}). Revisa la Opción 8."
                    elif status == 404:
                        warning = (
                            "Spotify API devolvió HTTP 404 (las playlists editoriales/algorítmicas de Spotify "
                            "están restringidas para Client Credentials; solo playlists de usuarios son accesibles vía API)."
                        )
                    elif status == 403:
                        warning = "Spotify API devolvió HTTP 403 (acceso denegado para esta app/región)."
                    else:
                        warning = f"Error de Spotify API (HTTP {status})."
                except Exception as exc:
                    warning = f"Error al consultar Spotify API: {exc}"
            else:
                warning = "No hay credenciales de Spotify API configuradas (usando embed público limitado a 100 pistas)."

            tracks = self._resolve_spotify_public(kind, sp_id)
            return ResolveResult(tracks=tracks, source="spotify_embed", warning=warning)

        if text.startswith(("http://", "https://")):
            return ResolveResult(tracks=[TrackInfo(title=text, direct_url=text)], source="direct")

        return ResolveResult(tracks=[TrackInfo(title=text)], source="search")

    def resolve(self, raw_input: str) -> list[TrackInfo]:
        """Convierte una entrada (URL de Spotify, URL directa o texto) en pistas."""
        return self.resolve_detailed(raw_input).tracks

    @staticmethod
    def build_pkce_auth(client_id: str, redirect_uri: str) -> tuple[str, str]:
        """Genera (auth_url, code_verifier) para login OAuth2 PKCE de Spotify."""
        verifier = secrets.token_urlsafe(64)
        digest = hashlib.sha256(verifier.encode("ascii")).digest()
        challenge = base64.urlsafe_b64encode(digest).rstrip(b"=").decode("ascii")
        params = urlencode(
            {
                "client_id": client_id.strip(),
                "response_type": "code",
                "redirect_uri": redirect_uri,
                "code_challenge_method": "S256",
                "code_challenge": challenge,
                "scope": "playlist-read-private playlist-read-collaborative",
            }
        )
        return f"https://accounts.spotify.com/authorize?{params}", verifier

    @staticmethod
    def exchange_pkce_code(
        client_id: str,
        code: str,
        code_verifier: str,
        redirect_uri: str,
        timeout: float = 15.0,
    ) -> str:
        """Intercambia el code OAuth2 PKCE por un refresh_token."""
        with httpx.Client(timeout=timeout, headers=DEFAULT_HEADERS) as client:
            resp = client.post(
                "https://accounts.spotify.com/api/token",
                data={
                    "grant_type": "authorization_code",
                    "code": code,
                    "redirect_uri": redirect_uri,
                    "client_id": client_id.strip(),
                    "code_verifier": code_verifier,
                },
                headers={"Content-Type": "application/x-www-form-urlencoded"},
            )
            resp.raise_for_status()
            data = resp.json()
            rt = data.get("refresh_token", "")
            if not rt:
                raise RuntimeError("Spotify no devolvió refresh_token.")
            return rt

    def _get_spotify_token(self, client: httpx.Client) -> str:
        if self._token:
            return self._token
        if self.refresh_token:
            payload = {
                "grant_type": "refresh_token",
                "refresh_token": self.refresh_token,
                "client_id": self.client_id,
            }
            if self.client_secret:
                payload["client_secret"] = self.client_secret
        else:
            payload = {
                "grant_type": "client_credentials",
                "client_id": self.client_id,
                "client_secret": self.client_secret,
            }
        resp = client.post(
            "https://accounts.spotify.com/api/token",
            data=payload,
            headers={"Content-Type": "application/x-www-form-urlencoded"},
        )
        resp.raise_for_status()
        body = resp.json()
        token = body.get("access_token", "")
        if not token:
            raise RuntimeError("Spotify no devolvió access_token")
        if body.get("refresh_token") and body["refresh_token"] != self.refresh_token:
            self.refresh_token = body["refresh_token"]
            self.refresh_token_changed = True
        self._token = token
        return token

    def _api_get(self, client: httpx.Client, url: str, auth: dict[str, str]) -> dict:
        """GET con manejo automático de rate limit (HTTP 429)."""
        for attempt in range(4):
            resp = client.get(url, headers=auth)
            if resp.status_code == 429 and attempt < 3:
                retry_after = int(resp.headers.get("Retry-After", "2"))
                time.sleep(min(max(retry_after, 1), 15))
                continue
            resp.raise_for_status()
            return resp.json()
        resp.raise_for_status()
        return {}

    def _resolve_spotify_api(
        self,
        kind: str,
        sp_id: str,
        on_status: Optional[Callable[[str], None]] = None,
    ) -> list[TrackInfo]:
        with httpx.Client(timeout=self.timeout, headers=DEFAULT_HEADERS) as client:
            if on_status:
                on_status("Autenticando con Spotify API...")
            token = self._get_spotify_token(client)
            auth = {"Authorization": f"Bearer {token}"}

            if kind == "track":
                data = self._api_get(client, f"https://api.spotify.com/v1/tracks/{sp_id}", auth)
                return [self._track_from_api(data)]

            if kind == "album":
                data = self._api_get(client, f"https://api.spotify.com/v1/albums/{sp_id}", auth)
                album_name = data.get("name", "")
                cover = self._first_image(data.get("images"))
                tracks: list[TrackInfo] = []
                page = data.get("tracks") or data.get("items") or {}
                while page:
                    for item in page.get("items", []):
                        tracks.append(
                            self._track_from_api(item, album_name=album_name, cover_url=cover, idx=len(tracks) + 1)
                        )
                    next_url = page.get("next")
                    if not next_url:
                        break
                    page = self._api_get(client, next_url, auth)
                return tracks

            if kind == "playlist":
                data = self._api_get(client, f"https://api.spotify.com/v1/playlists/{sp_id}", auth)
                playlist_name = data.get("name", "")
                tracks: list[TrackInfo] = []
                page = data.get("items") or data.get("tracks") or {}
                last_sub_err: Optional[str] = None
                if not isinstance(page, dict) or not page.get("items"):
                    for suffix in ("items?limit=100", "tracks?limit=100"):
                        try:
                            page = self._api_get(
                                client, f"https://api.spotify.com/v1/playlists/{sp_id}/{suffix}", auth
                            )
                            if isinstance(page, dict) and page.get("items"):
                                break
                        except httpx.HTTPStatusError as exc:
                            last_sub_err = f"HTTP {exc.response.status_code}"
                            continue

                total = page.get("total") if isinstance(page, dict) else None
                page_num = 1
                while isinstance(page, dict) and page:
                    for entry in page.get("items", []):
                        if not isinstance(entry, dict):
                            continue
                        t = entry.get("track") or entry.get("item")
                        if t is None and entry.get("name"):
                            t = entry
                        if isinstance(t, dict) and t.get("name"):
                            tracks.append(
                                self._track_from_api(
                                    t,
                                    album_name=(t.get("album") or {}).get("name", playlist_name),
                                    idx=len(tracks) + 1,
                                )
                            )
                    if on_status:
                        total_txt = f"/{total}" if total else ""
                        on_status(f"Cargando playlist vía API (página {page_num}: {len(tracks)}{total_txt} pistas)...")
                    next_url = page.get("next")
                    if not next_url:
                        break
                    page_num += 1
                    page = self._api_get(client, next_url, auth)
                if not tracks:
                    if last_sub_err:
                        raise ValueError(
                            f"Spotify API bloqueó las pistas ({last_sub_err}). "
                            "Inicia sesión con tu cuenta de Spotify en la Opción 8 (OAuth usuario) para leer playlists completas."
                        )
                    keys = ", ".join(sorted(data.keys()))
                    raise ValueError(f"Spotify API devolvió 0 pistas (claves recibidas: {keys})")
                return tracks

            if kind == "artist":
                data = self._api_get(
                    client,
                    f"https://api.spotify.com/v1/artists/{sp_id}/top-tracks?market=US",
                    auth,
                )
                return [self._track_from_api(t) for t in data.get("tracks", [])]

            if kind == "episode":
                ep = self._api_get(client, f"https://api.spotify.com/v1/episodes/{sp_id}", auth)
                return [
                    TrackInfo(
                        title=ep.get("name", sp_id),
                        artist=ep.get("show", {}).get("publisher", ""),
                        album=ep.get("show", {}).get("name", ""),
                        duration_ms=ep.get("duration_ms"),
                        cover_url=self._first_image(ep.get("images")),
                    )
                ]

            if kind == "show":
                episodes: list[TrackInfo] = []
                next_url: Optional[str] = f"https://api.spotify.com/v1/shows/{sp_id}/episodes?limit=50"
                while next_url:
                    data = self._api_get(client, next_url, auth)
                    for ep in data.get("items", []):
                        if isinstance(ep, dict) and ep.get("name"):
                            episodes.append(
                                TrackInfo(
                                    title=ep.get("name", ""),
                                    duration_ms=ep.get("duration_ms"),
                                    cover_url=self._first_image(ep.get("images")),
                                    track_id=ep.get("id"),
                                )
                            )
                    if on_status:
                        on_status(f"Cargando episodios del podcast ({len(episodes)})...")
                    next_url = data.get("next")
                return episodes
        return []

    def _resolve_spotify_public(self, kind: str, sp_id: str) -> list[TrackInfo]:
        """Resolución pública sin API key mediante la página embed de Spotify."""
        embed_url = f"https://open.spotify.com/embed/{kind}/{sp_id}"
        with httpx.Client(timeout=self.timeout, headers=DEFAULT_HEADERS, follow_redirects=True) as client:
            resp = client.get(embed_url)
            if resp.status_code == 200:
                m = NEXT_DATA_RE.search(resp.text)
                if m:
                    try:
                        payload = json.loads(m.group(1))
                        entity = (
                            payload.get("props", {})
                            .get("pageProps", {})
                            .get("state", {})
                            .get("data", {})
                            .get("entity", {})
                        )
                        tracks = self._parse_embed_entity(entity)
                        if tracks:
                            return tracks
                    except json.JSONDecodeError:
                        pass

            # Fallback mínimo via oEmbed
            oembed = client.get(
                "https://open.spotify.com/oembed",
                params={"url": f"https://open.spotify.com/{kind}/{sp_id}"},
            )
            if oembed.status_code == 200:
                data = oembed.json()
                title = data.get("title", "").strip()
                if title:
                    return [
                        TrackInfo(
                            title=title,
                            cover_url=data.get("thumbnail_url"),
                        )
                    ]
        raise RuntimeError(
            f"No se pudieron obtener metadatos de Spotify para {kind}/{sp_id}. "
            "Verifica la conexión o configura SPOTIFY_CLIENT_ID / SPOTIFY_CLIENT_SECRET."
        )

    @staticmethod
    def _parse_embed_entity(entity: dict) -> list[TrackInfo]:
        if not entity:
            return []
        entity_type = entity.get("type", "")
        cover = MetadataResolver._first_image(
            entity.get("coverArt", {}).get("sources") or entity.get("visualIdentity", {}).get("image")
        )
        if entity_type in ("track", "episode"):
            artists = ", ".join(a.get("name", "") for a in entity.get("artists", []) if a.get("name"))
            if not artists:
                artists = entity.get("subtitle", "")
            return [
                TrackInfo(
                    title=entity.get("name") or entity.get("title", ""),
                    artist=artists,
                    duration_ms=entity.get("duration"),
                    cover_url=cover,
                )
            ]

        track_list = entity.get("trackList") or []
        album_name = entity.get("name") or entity.get("title", "")
        results: list[TrackInfo] = []
        for idx, item in enumerate(track_list, start=1):
            title = item.get("title") or item.get("name", "")
            if not title:
                continue
            results.append(
                TrackInfo(
                    title=title,
                    artist=item.get("subtitle", ""),
                    album=album_name,
                    duration_ms=item.get("duration"),
                    cover_url=cover,
                    track_number=idx,
                )
            )
        return results

    @staticmethod
    def _first_image(images: Optional[list]) -> Optional[str]:
        if not images:
            return None
        first = images[0]
        if isinstance(first, dict):
            return first.get("url")
        return None

    @staticmethod
    def _track_from_api(
        item: dict,
        album_name: Optional[str] = None,
        cover_url: Optional[str] = None,
        idx: Optional[int] = None,
    ) -> TrackInfo:
        artists = ", ".join(a.get("name", "") for a in item.get("artists", []) if a.get("name"))
        album_obj = item.get("album") or {}
        return TrackInfo(
            title=item.get("name", ""),
            artist=artists,
            album=album_name or album_obj.get("name", ""),
            duration_ms=item.get("duration_ms"),
            cover_url=cover_url or MetadataResolver._first_image(album_obj.get("images")),
            track_number=idx or item.get("track_number"),
            track_id=item.get("id"),
            artist_ids=[a["id"] for a in item.get("artists", []) if isinstance(a, dict) and a.get("id")],
        )

    def enrich_genres(
        self,
        tracks: list[TrackInfo],
        on_status: Optional[Callable[[str], None]] = None,
    ) -> None:
        """Enriquece el campo genres de las pistas usando Spotify API o iTunes."""
        if not tracks:
            return

        artist_genres_by_id: dict[str, list[str]] = {}
        unique_ids = list({aid for t in tracks for aid in t.artist_ids if aid})
        if unique_ids and self.client_id and self.client_secret:
            try:
                with httpx.Client(timeout=self.timeout, headers=DEFAULT_HEADERS) as client:
                    token = self._get_spotify_token(client)
                    auth = {"Authorization": f"Bearer {token}"}
                    for start in range(0, len(unique_ids), 50):
                        batch = unique_ids[start : start + 50]
                        if on_status:
                            on_status(
                                f"Consultando géneros en Spotify ({min(start + 50, len(unique_ids))}/{len(unique_ids)} artistas)..."
                            )
                        data = self._api_get(
                            client,
                            f"https://api.spotify.com/v1/artists?ids={','.join(batch)}",
                            auth,
                        )
                        for art in data.get("artists") or []:
                            if isinstance(art, dict) and art.get("id"):
                                artist_genres_by_id[art["id"]] = [
                                    str(g).strip() for g in (art.get("genres") or []) if g
                                ]
            except Exception:
                pass

        for t in tracks:
            if t.artist_ids:
                gset: list[str] = []
                for aid in t.artist_ids:
                    for g in artist_genres_by_id.get(aid, []):
                        if g not in gset:
                            gset.append(g)
                if gset:
                    t.genres = gset

        missing_artists = list(
            {
                t.artist.split(",")[0].strip()
                for t in tracks
                if not t.genres and t.artist.strip()
            }
        )
        if missing_artists:
            artist_genres_by_name: dict[str, list[str]] = {}
            total_missing = len(missing_artists)
            lock = threading.Lock()
            completed = 0

            with httpx.Client(timeout=10.0, headers=DEFAULT_HEADERS) as client:
                def _lookup_artist(art_name: str) -> tuple[str, Optional[str]]:
                    for attempt in range(3):
                        try:
                            r = client.get(
                                "https://itunes.apple.com/search",
                                params={"term": art_name, "entity": "musicArtist", "limit": 1},
                            )
                            if r.status_code == 429 and attempt < 2:
                                time.sleep(1.5 * (attempt + 1))
                                continue
                            if r.status_code == 200:
                                res = r.json().get("results") or []
                                if res and res[0].get("primaryGenreName"):
                                    return art_name.lower(), str(res[0]["primaryGenreName"])
                            break
                        except Exception:
                            if attempt == 2:
                                break
                            time.sleep(0.5)
                    return art_name.lower(), None

                with ThreadPoolExecutor(max_workers=4) as pool:
                    futures = [pool.submit(_lookup_artist, name) for name in missing_artists]
                    for fut in as_completed(futures):
                        key, genre_name = fut.result()
                        with lock:
                            completed += 1
                            if genre_name:
                                artist_genres_by_name[key] = [genre_name]
                            if on_status:
                                on_status(f"Consultando géneros ({completed}/{total_missing} artistas)...")

            for t in tracks:
                if not t.genres and t.artist.strip():
                    primary = t.artist.split(",")[0].strip().lower()
                    if primary in artist_genres_by_name:
                        t.genres = list(artist_genres_by_name[primary])


def filter_tracks_by_artist(tracks: list[TrackInfo], query: str) -> list[TrackInfo]:
    """Filtra pistas de una lista por nombre de artista (acepta múltiples separados por coma)."""
    terms = [q.strip().lower() for q in query.split(",") if q.strip()]
    if not terms:
        return list(tracks)
    return [t for t in tracks if any(term in t.artist.lower() for term in terms)]


def filter_tracks_by_genre(tracks: list[TrackInfo], query: str) -> list[TrackInfo]:
    """Filtra pistas de una lista por género musical (acepta múltiples separados por coma)."""
    terms = [q.strip().lower() for q in query.split(",") if q.strip()]
    if not terms:
        return list(tracks)
    return [
        t
        for t in tracks
        if any(term in g.lower() for g in t.genres for term in terms)
    ]
