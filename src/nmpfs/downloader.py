"""Motor de descarga y conversión de audio basado en yt-dlp y ffmpeg."""

from __future__ import annotations

import os
import re
import subprocess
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
from .organizer import UNKNOWN_ALBUM_DIR, UNKNOWN_ARTIST_DIR, resolve_track_output_dir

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
    # En Windows, evitar nombres reservados
    if os.name == "nt":
        reserved = {"CON", "PRN", "AUX", "NUL", "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
                    "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"}
        upper = cleaned.upper()
        if upper in reserved or upper.rstrip(".") in reserved:
            cleaned = "_" + cleaned
    return cleaned[:160] or "audio_track"


def _enable_long_paths(path: Path) -> Path:
    """En Windows, habilita rutas largas (>260 chars) si el SO lo soporta."""
    if os.name == "nt":
        try:
            # Usar prefijo \\?\ para rutas largas en Windows 10 1607+
            abs_path = path.resolve()
            if len(str(abs_path)) > 240:
                return Path("\\\\?\\" + str(abs_path))
        except Exception:
            pass
    return path


def _output_template(track: TrackInfo, config: AppConfig) -> str:
    base_dir = _enable_long_paths(Path(config.output_dir))
    if config.organize_by_artist_album and track.direct_url and not track.artist and not track.album:
        base_dir.mkdir(parents=True, exist_ok=True)
        return str(
            base_dir
            / f"%(artist,uploader|{UNKNOWN_ARTIST_DIR})s"
            / f"%(album|{UNKNOWN_ALBUM_DIR})s"
            / "%(title)s.%(ext)s"
        )
    target_dir = (
        resolve_track_output_dir(base_dir, track.artist, track.album)
        if config.organize_by_artist_album
        else base_dir
    )
    target_dir.mkdir(parents=True, exist_ok=True)
    filename = "%(title)s.%(ext)s" if track.direct_url else f"{sanitize_filename(track.display_name)}.%(ext)s"
    return str(_enable_long_paths(target_dir / filename))


def _common_yt_dlp_args(yt_dlp_bin: str, ffmpeg_bin: Optional[str]) -> list[str]:
    args = [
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
        ffmpeg_dir = str(Path(ffmpeg_bin).parent)
        # En Windows, asegurar que la ruta no tenga problemas de espacios
        if os.name == "nt" and " " in ffmpeg_dir:
            ffmpeg_dir = f'"{ffmpeg_dir}"'
        args.extend(["--ffmpeg-location", ffmpeg_dir])
    return args


def build_yt_dlp_command(
    track: TrackInfo,
    config: AppConfig,
    yt_dlp_bin: str,
    ffmpeg_bin: Optional[str],
) -> list[str]:
    """Construye el comando yt-dlp para descarga y extracción de audio."""
    template = _output_template(track, config)
    cmd = _common_yt_dlp_args(yt_dlp_bin, ffmpeg_bin)
    cmd.extend(
        [
            "--extract-audio",
            "--audio-format",
            config.audio_format,
            "--audio-quality",
            config.audio_quality,
            "--format",
            "bestaudio[ext=m4a]/bestaudio/best",
            "-o",
            template,
            track.search_query,
        ]
    )
    return cmd


def build_video_yt_dlp_command(
    track: TrackInfo,
    config: AppConfig,
    yt_dlp_bin: str,
    ffmpeg_bin: Optional[str],
) -> list[str]:
    """Construye el comando yt-dlp para descarga de video en múltiples formatos."""
    template = _output_template(track, config)
    if config.video_quality and config.video_quality != "best" and config.video_quality.isdigit():
        h = config.video_quality
        fmt_sel = f"bestvideo[height<={h}]+bestaudio/best[height<={h}]/best"
    else:
        fmt_sel = "bestvideo+bestaudio/best"

    cmd = _common_yt_dlp_args(yt_dlp_bin, ffmpeg_bin)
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


def embed_tags(file_path: Path, track: TrackInfo, embed_cover: bool = True) -> None:
    """Incrusta metadatos (título, artista, álbum, carátula) en el archivo final."""
    if not file_path.is_file():
        return

    cover_bytes: Optional[bytes] = None
    cover_mime = "image/jpeg"
    if embed_cover and track.cover_url:
        try:
            with httpx.Client(timeout=10.0, follow_redirects=True) as client:
                r = client.get(track.cover_url)
                if r.status_code == 200 and r.content:
                    cover_bytes = r.content
                    ct = r.headers.get("content-type", "").lower()
                    if "png" in ct:
                        cover_mime = "image/png"
        except Exception:
            cover_bytes = None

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
        post_label: str,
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
            elif ("[ExtractAudio]" in line or "[Merger]" in line) and on_progress:
                on_progress(98.0, post_label)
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
                    if audio_file.is_file() and self.config.embed_metadata and not track.direct_url:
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
