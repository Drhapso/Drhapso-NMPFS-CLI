"""Motor de descarga y conversión de audio basado en yt-dlp y ffmpeg."""

from __future__ import annotations

import os
import re
import subprocess
import threading
from dataclasses import dataclass, field
from pathlib import Path
from typing import Callable, Optional

import httpx
from mutagen.flac import FLAC, Picture
from mutagen.id3 import APIC, COMM, ID3, TALB, TENC, TIT2, TPE1, TRCK, ID3NoHeaderError
from mutagen.mp3 import MP3
from mutagen.mp4 import MP4, MP4Cover

from .config import AppConfig
from .metadata import DEFAULT_HEADERS, TrackInfo

PROGRESS_RE = re.compile(r"\[download\]\s+(\d+(?:\.\d+)?)%")
INVALID_FILENAME_RE = re.compile(r'[<>:"/\\|?*\x00-\x1f]')
FINAL_FILE_PREFIX = "__FINAL_FILE__:"


@dataclass
class DownloadResult:
    """Resultado individual de descarga y conversión."""

    track: TrackInfo
    success: bool
    file_path: Optional[Path] = None
    extra_files: list[Path] = field(default_factory=list)
    error: Optional[str] = None


def sanitize_filename(name: str) -> str:
    """Limpia caracteres inválidos para rutas de Windows/POSIX."""
    cleaned = INVALID_FILENAME_RE.sub("_", name).strip(" .")
    return cleaned[:160] or "audio_track"


def resolve_target_dir(track: TrackInfo, config: AppConfig) -> Path:
    """Resuelve la carpeta de destino, opcionalmente organizada por Artista/Álbum."""
    base = Path(config.output_dir)
    if config.organize_by_artist_album:
        artist_dir = sanitize_filename(track.artist or "Artista desconocido")
        album_dir = sanitize_filename(track.album or "Sencillos")
        target = base / artist_dir / album_dir
    else:
        target = base
    target.mkdir(parents=True, exist_ok=True)
    return target


def _common_yt_dlp_args(
    config: AppConfig,
    yt_dlp_bin: str,
    ffmpeg_bin: Optional[str],
) -> list[str]:
    cmd = [
        yt_dlp_bin,
        "--newline",
        "--progress",
        "--no-warnings",
        "--ignore-config",
        "--force-ipv4",
        "--retries",
        "3",
        "--fragment-retries",
        "5",
        "--retry-sleep",
        "1",
        "--concurrent-fragments",
        "4",
        "--no-abort-on-unavailable-fragments",
        "--extractor-args",
        "youtube:player_client=android,web",
        "--print",
        f"after_move:{FINAL_FILE_PREFIX}%(filepath)s",
        "--user-agent",
        DEFAULT_HEADERS["User-Agent"],
    ]
    if ffmpeg_bin:
        cmd.extend(["--ffmpeg-location", str(Path(ffmpeg_bin).parent)])
    if config.cookies_browser:
        cmd.extend(["--cookies-from-browser", config.cookies_browser])
    elif config.cookies_file and Path(config.cookies_file).is_file():
        cmd.extend(["--cookies", config.cookies_file])
    return cmd


def _output_template(track: TrackInfo, out_dir: Path) -> str:
    if track.direct_url and track.title == track.direct_url:
        return str(out_dir / "%(title)s.%(ext)s")
    safe_name = sanitize_filename(track.display_name)
    return str(out_dir / f"{safe_name}.%(ext)s")


def _lossless_ffmpeg_args(audio_format: str, profile: str) -> list[str]:
    """Devuelve argumentos de FFmpeg para 16/24-bit y 44.1/48/96/192 kHz en FLAC o WAV."""
    if audio_format not in ("flac", "wav") or profile == "auto":
        return []

    spec = {
        "hifi_16_44": (16, 44100),
        "hires_24_48": (24, 48000),
        "hires_24_96": (24, 96000),
        "hires_24_192": (24, 192000),
    }.get(profile)
    if not spec:
        return []

    bits, rate = spec
    if audio_format == "flac":
        if bits == 24:
            return ["-sample_fmt", "s32", "-bits_per_raw_sample", "24", "-ar", str(rate)]
        return ["-sample_fmt", "s16", "-bits_per_raw_sample", "16", "-ar", str(rate)]

    # WAV PCM sin compresión
    codec = "pcm_s24le" if bits == 24 else "pcm_s16le"
    return ["-c:a", codec, "-ar", str(rate)]


def build_yt_dlp_command(
    track: TrackInfo,
    config: AppConfig,
    yt_dlp_bin: str,
    ffmpeg_bin: Optional[str],
) -> list[str]:
    """Construye el comando yt-dlp para descarga/extracción de audio."""
    out_dir = resolve_target_dir(track, config)
    template = _output_template(track, out_dir)

    is_lossless = config.audio_format in ("flac", "wav")
    audio_sel = (
        "bestaudio[acodec=flac]/bestaudio[acodec=alac]/bestaudio[acodec=wav]/bestaudio/best"
        if is_lossless
        else "bestaudio[ext=m4a]/bestaudio/best"
    )

    cmd = _common_yt_dlp_args(config, yt_dlp_bin, ffmpeg_bin)
    cmd.extend(
        [
            "--extract-audio",
            "--audio-format",
            config.audio_format,
            "--audio-quality",
            "0" if is_lossless else config.audio_quality,
            "--format",
            audio_sel,
        ]
    )

    ff_args = _lossless_ffmpeg_args(config.audio_format, config.lossless_profile)
    if ff_args:
        cmd.extend(["--postprocessor-args", f"ExtractAudio+ffmpeg:{' '.join(ff_args)}"])

    cmd.extend(["-o", template, track.search_query])
    return cmd


def build_video_yt_dlp_command(
    track: TrackInfo,
    config: AppConfig,
    yt_dlp_bin: str,
    ffmpeg_bin: Optional[str],
) -> list[str]:
    """Construye el comando yt-dlp para descarga de video en múltiples formatos."""
    out_dir = resolve_target_dir(track, config)
    template = _output_template(track, out_dir)

    if config.video_quality and config.video_quality != "best" and config.video_quality.isdigit():
        h = config.video_quality
        fmt_sel = f"bestvideo[height<={h}]+bestaudio/best[height<={h}]/best"
    else:
        fmt_sel = "bestvideo+bestaudio/best"

    cmd = _common_yt_dlp_args(config, yt_dlp_bin, ffmpeg_bin)
    cmd.extend(
        [
            "--format",
            fmt_sel,
            "--merge-output-format",
            config.video_format,
            "-o",
            template,
            track.search_query,
        ]
    )
    return cmd


_COVER_CACHE: dict[str, tuple[bytes, str]] = {}
_COVER_CACHE_LOCK = threading.Lock()
_HTTP_CLIENT: Optional[httpx.Client] = None


def _get_http_client() -> httpx.Client:
    global _HTTP_CLIENT
    if _HTTP_CLIENT is None:
        _HTTP_CLIENT = httpx.Client(timeout=10.0, follow_redirects=True, headers=DEFAULT_HEADERS)
    return _HTTP_CLIENT


def _fetch_cover_cached(cover_url: str) -> tuple[Optional[bytes], str]:
    """Descarga la carátula una sola vez por URL y la reutiliza en toda la cola."""
    with _COVER_CACHE_LOCK:
        cached = _COVER_CACHE.get(cover_url)
        if cached is not None:
            return cached

    try:
        r = _get_http_client().get(cover_url)
        if r.status_code == 200 and r.content:
            ct = r.headers.get("content-type", "").lower()
            mime = "image/png" if "png" in ct else "image/jpeg"
            with _COVER_CACHE_LOCK:
                if len(_COVER_CACHE) > 512:
                    _COVER_CACHE.clear()
                _COVER_CACHE[cover_url] = (r.content, mime)
            return r.content, mime
    except Exception:
        pass
    return None, "image/jpeg"


def embed_tags(file_path: Path, track: TrackInfo, embed_cover: bool = True) -> None:
    """Incrusta metadatos (título, artista, álbum, carátula) en el archivo final."""
    if not file_path.is_file():
        return

    cover_bytes: Optional[bytes] = None
    cover_mime = "image/jpeg"
    if embed_cover and track.cover_url:
        cover_bytes, cover_mime = _fetch_cover_cached(track.cover_url)

    ext = file_path.suffix.lower()
    if ext == ".mp3":
        _tag_mp3(file_path, track, cover_bytes, cover_mime)
    elif ext in (".m4a", ".mp4", ".aac"):
        _tag_mp4(file_path, track, cover_bytes, cover_mime)
    elif ext == ".flac":
        _tag_flac(file_path, track, cover_bytes, cover_mime)


def _tag_mp3(path: Path, track: TrackInfo, cover: Optional[bytes], mime: str) -> None:
    try:
        audio = MP3(path, ID3=ID3)
        try:
            audio.add_tags()
        except Exception:
            pass
        if track.title:
            audio.tags.add(TIT2(encoding=3, text=track.title))
        if track.artist:
            audio.tags.add(TPE1(encoding=3, text=track.artist))
        if track.album:
            audio.tags.add(TALB(encoding=3, text=track.album))
        if track.track_number:
            audio.tags.add(TRCK(encoding=3, text=str(track.track_number)))
        audio.tags.add(TENC(encoding=3, text="Drhapso Download Center NMPFS"))
        audio.tags.add(COMM(encoding=3, lang="eng", desc="", text="Downloaded by NMPFS (No More Paid For Streaming)"))
        if cover:
            audio.tags.add(APIC(encoding=3, mime=mime, type=3, desc="Cover", data=cover))
        audio.save(v2_version=3)
    except ID3NoHeaderError:
        pass


def _tag_mp4(path: Path, track: TrackInfo, cover: Optional[bytes], mime: str) -> None:
    audio = MP4(path)
    if track.title:
        audio["\xa9nam"] = [track.title]
    if track.artist:
        audio["\xa9ART"] = [track.artist]
    if track.album:
        audio["\xa9alb"] = [track.album]
    if track.track_number:
        audio["trkn"] = [(track.track_number, 0)]
    audio["\xa9too"] = ["Drhapso Download Center NMPFS"]
    if cover:
        fmt = MP4Cover.FORMAT_PNG if "png" in mime else MP4Cover.FORMAT_JPEG
        audio["covr"] = [MP4Cover(cover, imageformat=fmt)]
    audio.save()


def _tag_flac(path: Path, track: TrackInfo, cover: Optional[bytes], mime: str) -> None:
    audio = FLAC(path)
    if track.title:
        audio["title"] = track.title
    if track.artist:
        audio["artist"] = track.artist
    if track.album:
        audio["album"] = track.album
    if track.track_number:
        audio["tracknumber"] = str(track.track_number)
    audio["encoded_by"] = "Drhapso Download Center NMPFS"
    if cover:
        pic = Picture()
        pic.type = 3
        pic.mime = mime
        pic.desc = "Cover"
        pic.data = cover
        audio.clear_pictures()
        audio.add_picture(pic)
    audio.save()


class AudioDownloader:
    """Orquesta descargas individuales o en lote con reporte de progreso."""

    def __init__(self, config: AppConfig) -> None:
        self.config = config

    def _run_cmd(
        self,
        cmd: list[str],
        convert_label: str,
        on_progress: Optional[Callable[[float, str], None]] = None,
    ) -> tuple[bool, Optional[Path], Optional[str]]:
        creation_flags = subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0
        final_file: Optional[Path] = None
        last_error_lines: list[str] = []

        proc = subprocess.Popen(
            cmd,
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            text=True,
            encoding="utf-8",
            errors="replace",
            creationflags=creation_flags,
        )
        assert proc.stdout is not None
        for raw_line in proc.stdout:
            line = raw_line.strip()
            if not line:
                continue
            if line.startswith(FINAL_FILE_PREFIX):
                candidate = line[len(FINAL_FILE_PREFIX) :].strip()
                if candidate:
                    final_file = Path(candidate)
                continue
            m = PROGRESS_RE.search(line)
            if m and on_progress:
                on_progress(float(m.group(1)), "Descargando...")
            elif "[ExtractAudio]" in line or "[Merger]" in line:
                if on_progress:
                    on_progress(98.0, convert_label)
            elif line.startswith("ERROR:"):
                last_error_lines.append(line)

        rc = proc.wait()
        if rc != 0:
            msg = last_error_lines[-1] if last_error_lines else f"yt-dlp salió con código {rc}"
            return False, None, msg
        return True, final_file, None

    def download_track(
        self,
        track: TrackInfo,
        on_progress: Optional[Callable[[float, str], None]] = None,
    ) -> DownloadResult:
        yt_dlp_bin = self.config.resolved_yt_dlp()
        if not yt_dlp_bin:
            return DownloadResult(
                track=track,
                success=False,
                error="No se encontró yt-dlp. Instálalo o configúralo en Ajustes.",
            )

        ffmpeg_bin = self.config.resolved_ffmpeg()
        mode = self.config.media_mode
        downloaded_files: list[Path] = []

        try:
            if mode in ("audio", "both"):
                cmd_audio = build_yt_dlp_command(track, self.config, yt_dlp_bin, ffmpeg_bin)
                ok, audio_file, err = self._run_cmd(
                    cmd_audio,
                    f"Convirtiendo a {self.config.audio_format.upper()}...",
                    on_progress=on_progress,
                )
                if not ok:
                    return DownloadResult(track=track, success=False, error=err)
                if audio_file:
                    if audio_file.is_file() and self.config.embed_metadata and track.title != track.direct_url:
                        if on_progress:
                            on_progress(99.0, "Incrustando metadatos y carátula...")
                        try:
                            embed_tags(audio_file, track, embed_cover=self.config.embed_cover)
                        except Exception:
                            pass
                    downloaded_files.append(audio_file)

            if mode in ("video", "both"):
                cmd_video = build_video_yt_dlp_command(track, self.config, yt_dlp_bin, ffmpeg_bin)
                ok, video_file, err = self._run_cmd(
                    cmd_video,
                    f"Uniendo video {self.config.video_format.upper()}...",
                    on_progress=on_progress,
                )
                if not ok:
                    return DownloadResult(
                        track=track,
                        success=False,
                        file_path=downloaded_files[0] if downloaded_files else None,
                        extra_files=downloaded_files,
                        error=err,
                    )
                if video_file:
                    downloaded_files.append(video_file)

            if on_progress:
                on_progress(100.0, "Completado")
            return DownloadResult(
                track=track,
                success=True,
                file_path=downloaded_files[0] if downloaded_files else None,
                extra_files=downloaded_files,
            )

        except Exception as exc:
            return DownloadResult(track=track, success=False, error=str(exc))
