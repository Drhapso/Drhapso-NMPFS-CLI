"""Catálogo de plataformas soportadas y guías sencillas de configuración."""

from __future__ import annotations

from dataclasses import dataclass


@dataclass(frozen=True)
class PlatformInfo:
    """Descripción amigable de una plataforma soportada por NMPFS."""

    name: str
    media_type: str
    requirement: str
    how_to_configure: str


SUPPORTED_PLATFORMS: tuple[PlatformInfo, ...] = (
    PlatformInfo(
        name="YouTube / YouTube Music",
        media_type="Audio y Video",
        requirement="Listo para usar (sin configuración)",
        how_to_configure="Pega cualquier enlace o usa el Buscador Interno (Opción 2). "
        "Si un video pide iniciar sesión por edad o privacidad, activa 'Cookies del navegador' o 'cookies.txt' en la Opción 6.",
    ),
    PlatformInfo(
        name="Spotify",
        media_type="Audio (vía catálogo)",
        requirement="Opcional para +100 canciones",
        how_to_configure="Sin clave funciona hasta 100 canciones por lista. "
        "Para listas gigantes (ej. 9,000 canciones), vincula tu cuenta gratis en la Opción 8 (Credenciales Spotify).",
    ),
    PlatformInfo(
        name="SoundCloud",
        media_type="Audio",
        requirement="Listo para usar (Go+ requiere cookies)",
        how_to_configure="Pega el enlace o busca directo en la Opción 2. "
        "Si tienes cuenta SoundCloud Go+, selecciona tu navegador o cookies.txt en la Opción 6.",
    ),
    PlatformInfo(
        name="Bandcamp",
        media_type="Audio (álbumes y pistas)",
        requirement="Listo para usar",
        how_to_configure="Pega el enlace de cualquier canción o álbum público de Bandcamp.",
    ),
    PlatformInfo(
        name="TikTok / Instagram / Facebook / X (Twitter)",
        media_type="Video y Audio",
        requirement="Público: listo | Privado: cookies",
        how_to_configure="Los videos públicos funcionan al instante pegando el enlace. "
        "Si la plataforma pide iniciar sesión, usa 'Cookies del navegador' (Firefox) o un archivo cookies.txt en la Opción 6.",
    ),
    PlatformInfo(
        name="Vimeo / Dailymotion / Twitch (Clips y VODs)",
        media_type="Video y Audio",
        requirement="Listo para usar",
        how_to_configure="Pega el enlace del video, clip o repetición directamente en la Opción 1.",
    ),
    PlatformInfo(
        name="Mixcloud / Audiomack / Bilibili",
        media_type="Audio y Video",
        requirement="Listo para usar (HD con cookies en Bilibili)",
        how_to_configure="Pega el enlace en la Opción 1. En Bilibili, activar cookies en la Opción 6 desbloquea 1080p.",
    ),
)
