"""Interfaz CLI y menú interactivo en consola con Rich."""

from __future__ import annotations

import argparse
import os
import socket
import sys
import threading
import time
import webbrowser
from collections import Counter
from concurrent.futures import FIRST_COMPLETED, Future, ThreadPoolExecutor, wait
from dataclasses import replace
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path
from typing import Optional
from urllib.parse import parse_qs, urlparse

from rich import box
from rich.align import Align
from rich.console import Console
from rich.panel import Panel
from rich.progress import (
    BarColumn,
    Progress,
    ProgressColumn,
    SpinnerColumn,
    Task,
    TextColumn,
    TimeElapsedColumn,
    TimeRemainingColumn,
)
from rich.prompt import Confirm, Prompt
from rich.table import Table
from rich.text import Text

from . import __version__
from .config import (
    SUPPORTED_BROWSERS,
    SUPPORTED_FORMATS,
    SUPPORTED_MEDIA_MODES,
    SUPPORTED_VIDEO_FORMATS,
    SUPPORTED_VIDEO_QUALITIES,
    YT_DLP_AUDIO_FORMATS,
    YT_DLP_VIDEO_FORMATS,
    AppConfig,
    get_yt_dlp_version,
    is_valid_audio_format,
    is_valid_audio_quality,
    is_valid_browser_spec,
    is_valid_video_format,
    recommend_concurrent_downloads,
)
from .discography import DiscographyIndexer
from .downloader import AudioDownloader, DownloadResult, is_systemic_error
from .history import DownloadJobLog
from .metadata import (
    MetadataResolver,
    TrackInfo,
    filter_tracks_by_artist,
    filter_tracks_by_genre,
)
from .organizer import organize_downloaded_files, scan_existing_tracks
from .platforms import SUPPORTED_PLATFORMS
from .search import MediaSearcher

console = Console()

BANNER = r"""
  _   _ __  __ ____  _____ ____  
 | \ | |  \/  |  _ \|  ___/ ___| 
 |  \| | |\/| | |_) | |_  \___ \ 
 | |\  | |  | |  __/|  _|  ___) |
 |_| \_|_|  |_|_|   |_|   |____/ 
  Drhapso Download Center • No More Paid For Streaming v""" + __version__


def clear_screen() -> None:
    """Limpia por completo la consola y el historial visible."""
    os.system("cls" if os.name == "nt" else "clear")
    console.clear()


def print_sub_header(title: str, subtitle: str = "Escribe '0' en cualquier entrada para volver al menú principal") -> None:
    """Limpia la pantalla y muestra un encabezado compacto de sección."""
    clear_screen()
    console.print(
        Panel(
            f"[bold #f59e0b]{title}[/bold #f59e0b]\n[dim]{subtitle}[/dim]",
            border_style="#f59e0b",
            box=box.ROUNDED,
        )
    )


def print_header(config: AppConfig) -> None:
    banner_text = Text(BANNER, style="bold #f59e0b")
    subtitle = Text(
        "Descargador y conversor de audio libre • Sin DRM • Sin licencias • 100% CLI",
        style="bold white",
    )
    header_panel = Panel(
        Align.center(Text.assemble(banner_text, "\n\n", subtitle)),
        border_style="#f59e0b",
        box=box.DOUBLE_EDGE,
        padding=(1, 2),
    )
    console.print(header_panel)

    yt_ok = config.resolved_yt_dlp() is not None
    ff_ok = config.resolved_ffmpeg() is not None
    cid, csec = config.effective_spotify_credentials()
    if config.spotify_refresh_token and cid:
        sp_mode = "[green]OAuth Usuario (Ilimitado)[/green]"
    elif cid and csec:
        sp_mode = "[yellow]API App (Client Credentials)[/yellow]"
    else:
        sp_mode = "[cyan]Embed Público (máx. 100)[/cyan]"

    if config.media_mode == "audio":
        mode_str = f"[yellow]Audio ({config.audio_format.upper()} • {config.audio_quality})[/yellow]"
    elif config.media_mode == "video":
        mode_str = f"[magenta]Video ({config.video_format.upper()} • {config.video_quality})[/magenta]"
    else:
        mode_str = f"[green]Audio+Video ({config.audio_format.upper()}+{config.video_format.upper()})[/green]"

    status = Table.grid(expand=True)
    status.add_column(ratio=1)
    status.add_column(ratio=1)
    status.add_column(ratio=1)
    status.add_row(
        f"[bold]Modo:[/bold] {mode_str}",
        f"[bold]yt-dlp:[/bold] {'[green]OK[/green]' if yt_ok else '[red]NO[/red]'}  "
        f"[bold]ffmpeg:[/bold] {'[green]OK[/green]' if ff_ok else '[red]NO[/red]'}",
        f"[bold]Spotify:[/bold] {sp_mode}",
    )
    if config.cookies_file:
        cookies_label = f"[green]archivo[/green]"
    elif config.cookies_from_browser:
        cookies_label = f"[green]{config.cookies_from_browser}[/green]"
    else:
        cookies_label = "[dim]No[/dim]"
    status.add_row(
        f"[bold]Salida:[/bold] [dim]{config.output_dir}[/dim]",
        f"[bold]Tags ID3:[/bold] {'Sí' if config.embed_metadata else 'No'}  "
        f"[bold]Carátula:[/bold] {'Sí' if config.embed_cover else 'No'}  "
        f"[bold]Hilos:[/bold] [cyan]{config.concurrent_downloads}[/cyan]",
        f"[bold]Organización:[/bold] {'[green]Artista/Álbum[/green]' if config.organize_by_artist_album else '[dim]Carpeta plana[/dim]'}  "
        f"[bold]Cookies:[/bold] {cookies_label}",
    )
    console.print(Panel(status, title="[bold cyan]Estado actual[/bold cyan]", border_style="cyan"))


def print_menu() -> str:
    table = Table(
        title="[bold #f59e0b]MENÚ PRINCIPAL[/bold #f59e0b]",
        box=box.ROUNDED,
        border_style="#f59e0b",
        show_header=False,
        expand=True,
    )
    table.add_column("Opción", style="bold yellow", width=6, justify="center")
    table.add_column("Acción", style="bold white")
    table.add_column("Descripción", style="dim")

    table.add_row("1", "Descargar enlace o texto", "Spotify, YouTube, SoundCloud, TikTok, Bandcamp, etc.")
    table.add_row("2", "Buscador interno", "Buscar por canción, artista o género en YouTube/SoundCloud/iTunes")
    table.add_row("3", "Discografía completa", "Indexar álbumes, EPs y sencillos de un artista por nombre")
    table.add_row("4", "Descarga por lotes", "Leer múltiples enlaces/canciones desde un archivo .txt")
    table.add_row("5", "Modo, formato y calidad", "Elegir Audio, Video o Ambos (MP3, FLAC, MP4, MKV, etc.)")
    table.add_row("6", "Carpeta, hilos y metadatos", "Ruta de salida, descargas simultáneas, tags ID3 y carátula")
    table.add_row("7", "Organizar biblioteca", "Organizar descargas actuales y futuras por Artista/Álbum")
    table.add_row("8", "Credenciales Spotify", "Configurar Client ID/Secret y login OAuth (+100 pistas)")
    table.add_row("9", "Plataformas y diagnóstico", "Guía de plataformas soportadas y test del sistema")
    table.add_row("0", "Salir", "Cerrar Drhapso Download Center NMPFS")

    console.print(table)
    return Prompt.ask(
        "\n[bold yellow]Selecciona una opción[/bold yellow]",
        choices=["0", "1", "2", "3", "4", "5", "6", "7", "8", "9"],
        default="1",
    )


def format_duration(ms: Optional[int]) -> str:
    if not ms or ms <= 0:
        return "--:--"
    secs = ms // 1000
    return f"{secs // 60:02d}:{secs % 60:02d}"


def show_tracks_preview(tracks: list[TrackInfo]) -> None:
    preview = Table(
        title=f"[bold green]Pistas detectadas ({len(tracks)})[/bold green]",
        box=box.SIMPLE_HEAVY,
        expand=True,
    )
    preview.add_column("#", style="dim", width=4, justify="right")
    preview.add_column("Título", style="bold white")
    preview.add_column("Artista", style="cyan")
    preview.add_column("Álbum / Fuente", style="dim")
    preview.add_column("Duración", justify="right", style="yellow")

    for i, t in enumerate(tracks[:25], start=1):
        preview.add_row(
            str(i),
            t.title,
            t.artist or "-",
            t.album or ("URL directa" if t.direct_url else "Búsqueda"),
            format_duration(t.duration_ms),
        )
    if len(tracks) > 25:
        preview.add_row("...", f"+ {len(tracks) - 25} pistas más", "", "", "")
    console.print(preview)


def _target_extensions_for_config(config: AppConfig) -> set[str]:
    if config.media_mode == "audio":
        return {f".{config.audio_format.lower()}"}
    if config.media_mode == "video":
        return {f".{config.video_format.lower()}"}
    return {f".{config.audio_format.lower()}", f".{config.video_format.lower()}"}


def _filter_existing_before_download(tracks: list[TrackInfo], config: AppConfig) -> list[TrackInfo]:
    base_dir = Path(config.output_dir)
    target_exts = _target_extensions_for_config(config)
    with console.status("[bold yellow]Escaneando descargas existentes...[/bold yellow]", spinner="dots"):
        pending, existing = scan_existing_tracks(tracks, base_dir, target_exts=target_exts)

    if existing:
        skipped_table = Table(
            title=f"[bold yellow]Omitidas por ya existir ({len(existing)})[/bold yellow]",
            box=box.SIMPLE,
            expand=True,
        )
        skipped_table.add_column("Pista", style="white")
        skipped_table.add_column("Archivo encontrado", style="dim")
        for tr, path in existing[:15]:
            rel = path.relative_to(base_dir) if path.is_relative_to(base_dir) else path
            skipped_table.add_row(tr.display_name, str(rel))
        if len(existing) > 15:
            skipped_table.add_row(f"+ {len(existing) - 15} pistas más", "")
        console.print(skipped_table)

    return pending


def compute_progress_percentages(completed: float, total: Optional[float]) -> tuple[float, float]:
    """Calcula (porcentaje_completado, porcentaje_faltante) acotados entre 0 y 100."""
    if not total or total <= 0:
        return 0.0, 100.0
    pct = max(0.0, min(100.0, (completed / total) * 100.0))
    return pct, max(0.0, 100.0 - pct)


class RemainingPercentColumn(ProgressColumn):
    """Muestra el porcentaje completado y el porcentaje faltante en la barra de progreso."""

    def render(self, task: Task) -> Text:
        completed_pct, remaining_pct = compute_progress_percentages(task.completed, task.total)
        return Text.assemble(
            (f"{completed_pct:>5.1f}%", "bold green"),
            (" completado", "dim"),
            (" | ", "dim"),
            (f"{remaining_pct:>5.1f}%", "bold yellow"),
            (" faltante", "dim"),
        )


def run_download_queue(
    tracks: list[TrackInfo],
    config: AppConfig,
    source_label: str = "Descarga",
    save_log: bool = False,
) -> list[DownloadResult]:
    downloader = AudioDownloader(config)
    total = len(tracks)
    ordered_results: list[Optional[DownloadResult]] = [None] * total
    max_workers = max(1, min(int(config.concurrent_downloads or 1), max(1, total)))
    counter_lock = threading.Lock()
    completed_count = 0
    consecutive_systemic = 0
    cb_threshold = max(0, int(getattr(config, "circuit_breaker_threshold", 5) or 0))
    abort_reason: Optional[str] = None
    sleep_sec = max(0.0, float(getattr(config, "sleep_between_downloads", 0.0) or 0.0))

    job_log: Optional[DownloadJobLog] = None
    if save_log and total > 0:
        job_log = DownloadJobLog.create(source_label, tracks, config)
        try:
            job_log.save()
        except OSError:
            job_log = None

    with Progress(
        SpinnerColumn(style="#f59e0b"),
        TextColumn("[bold blue]{task.description}"),
        BarColumn(bar_width=32, complete_style="green", finished_style="bold green"),
        RemainingPercentColumn(),
        TimeElapsedColumn(),
        TimeRemainingColumn(),
        console=console,
    ) as progress:
        overall = progress.add_task(
            f"[white]Cola total (0/{total} • faltan {total} • {max_workers} hilos)",
            total=total,
        )

        def _download_one(idx: int, track: TrackInfo) -> tuple[int, DownloadResult]:
            label = f"[{idx + 1}/{total}] {track.display_name[:42]}"
            track_task = progress.add_task(label, total=100.0)

            def _cb(pct: float, status: str) -> None:
                progress.update(track_task, completed=pct, description=f"{label} • {status}")

            try:
                res = downloader.download_track(track, on_progress=_cb)
                if sleep_sec > 0:
                    time.sleep(sleep_sec)
            finally:
                progress.remove_task(track_task)
            return idx, res

        window_size = max_workers * 2
        next_idx = 0
        pending_futures: set[Future[tuple[int, DownloadResult]]] = set()

        with ThreadPoolExecutor(max_workers=max_workers) as executor:
            try:
                while next_idx < total and len(pending_futures) < window_size:
                    pending_futures.add(executor.submit(_download_one, next_idx, tracks[next_idx]))
                    next_idx += 1

                while pending_futures:
                    done_futs, pending_futures = wait(pending_futures, return_when=FIRST_COMPLETED)
                    for fut in done_futs:
                        idx, res = fut.result()
                        ordered_results[idx] = res
                        if job_log is not None:
                            job_log.mark_result(res.track, res.success, res.file_path, res.error)
                        with counter_lock:
                            completed_count += 1
                            done = completed_count
                            if res.success:
                                consecutive_systemic = 0
                            elif is_systemic_error(res.error):
                                consecutive_systemic += 1
                                if cb_threshold > 0 and consecutive_systemic >= cb_threshold and abort_reason is None:
                                    abort_reason = res.error or "Errores sistémicos consecutivos"
                            else:
                                consecutive_systemic = 0
                        if job_log is not None and done % 10 == 0:
                            try:
                                job_log.save()
                            except OSError:
                                pass
                        remaining = total - done
                        progress.advance(overall, 1)
                        progress.update(
                            overall,
                            description=f"[white]Cola total ({done}/{total} • faltan {remaining} • {max_workers} hilos)",
                        )

                    while abort_reason is None and next_idx < total and len(pending_futures) < window_size:
                        pending_futures.add(executor.submit(_download_one, next_idx, tracks[next_idx]))
                        next_idx += 1
            except KeyboardInterrupt:
                abort_reason = "Interrumpido por el usuario (Ctrl+C)."
                for f in pending_futures:
                    f.cancel()

    if job_log is not None:
        try:
            job_log.save()
        except OSError:
            pass

    results = [r for r in ordered_results if r is not None]
    aborted_count = total - len(results)

    if abort_reason is not None and aborted_count > 0:
        console.print(
            Panel(
                f"[bold yellow]Cola detenida de forma segura tras {completed_count}/{total} pistas.[/bold yellow]\n"
                f"[dim]Motivo: {abort_reason}[/dim]\n"
                f"Pistas sin intentar: {aborted_count}. "
                + (
                    f"Log guardado en [cyan]{job_log.log_path}[/cyan] — puedes reanudar con [bold]nmpfs --retry-last[/bold]."
                    if job_log is not None
                    else "Corrige el problema y vuelve a ejecutar."
                ),
                title="[bold red]Protección de cola (Circuit Breaker)[/bold red]",
                border_style="red",
            )
        )

    ok_count = sum(1 for r in results if r.success)
    fail_count = len(results) - ok_count
    summary = Table(title="[bold]Resumen de descarga[/bold]", box=box.ROUNDED, expand=True)
    summary.add_column("Estado", width=10)
    summary.add_column("Pista", style="white")
    summary.add_column("Archivo / Error", style="dim")

    for r in results:
        if r.success:
            summary.add_row("[green]OK[/green]", r.track.display_name, str(r.file_path or ""))
        elif r.extra_files:
            summary.add_row(
                "[yellow]PARCIAL[/yellow]",
                r.track.display_name,
                f"Guardado: {r.extra_files[0]} | Error: {r.error or 'Error desconocido'}",
            )
        else:
            summary.add_row("[red]ERROR[/red]", r.track.display_name, r.error or "Error desconocido")

    console.print(summary)
    console.print(
        f"\n[bold green]Completadas:[/bold green] {ok_count}  "
        f"[bold red]Fallidas:[/bold red] {fail_count}  "
        + (f"[bold yellow]Omitidas (pausa):[/bold yellow] {aborted_count}  " if aborted_count else "")
        + f"[bold]Carpeta:[/bold] {config.output_dir}"
    )
    if job_log is not None and (fail_count > 0 or aborted_count > 0):
        console.print(
            f"[dim]Puedes reintentar solo pendientes/fallidas con: [bold]python -m nmpfs --retry-last[/bold][/dim]"
        )
    return results


def _parse_selection(raw: str, max_idx: int) -> list[int]:
    """Convierte '1,3-5' o 'all' en índices base-0 válidos."""
    text = raw.strip().lower()
    if text in ("all", "todo", "todas", "todos", "*"):
        return list(range(max_idx))
    chosen: list[int] = []
    seen: set[int] = set()
    for part in text.split(","):
        part = part.strip()
        if not part:
            continue
        if "-" in part:
            bounds = part.split("-", 1)
            if bounds[0].strip().isdigit() and bounds[1].strip().isdigit():
                a, b = int(bounds[0]), int(bounds[1])
                for num in range(min(a, b), max(a, b) + 1):
                    idx = num - 1
                    if 0 <= idx < max_idx and idx not in seen:
                        seen.add(idx)
                        chosen.append(idx)
        elif part.isdigit():
            idx = int(part) - 1
            if 0 <= idx < max_idx and idx not in seen:
                seen.add(idx)
                chosen.append(idx)
    return chosen


def _print_ranked_table(title: str, items: list[tuple[str, int]], col_label: str) -> None:
    """Muestra todos los artistas o géneros en 1 o 2 columnas sin truncar nombres."""
    cols = 2 if len(items) > 20 else 1
    tbl = Table(title=f"[bold cyan]{title} ({len(items)})[/bold cyan]", box=box.ROUNDED, expand=True)
    for _ in range(cols):
        tbl.add_column("#", style="bold yellow", width=4, justify="right")
        tbl.add_column(col_label, style="bold white", overflow="fold")
        tbl.add_column("Pistas", justify="right", style="green", width=6)

    half = (len(items) + cols - 1) // cols
    for row_i in range(half):
        row_cells: list[str] = []
        for col_i in range(cols):
            idx = row_i + col_i * half
            if idx < len(items):
                name, count = items[idx]
                row_cells.extend([str(idx + 1), name, str(count)])
            else:
                row_cells.extend(["", "", ""])
        tbl.add_row(*row_cells)
    console.print(tbl)


def _filter_playlist_interactive(
    tracks: list[TrackInfo],
    resolver: MetadataResolver,
) -> Optional[list[TrackInfo]]:
    """Permite filtrar pistas de una playlist por artista o género y devolver solo la selección."""
    ftype = Prompt.ask(
        "[bold yellow]Filtrar lista por[/bold yellow] ([1] Artista / [2] Género / [0] Volver)",
        choices=["0", "1", "2"],
        default="1",
    )
    if ftype == "0":
        return None

    if ftype == "1":
        counts: Counter[str] = Counter()
        for t in tracks:
            for a in t.artist.split(","):
                name = a.strip()
                if name:
                    counts[name] += 1
        all_artists = counts.most_common()
        if all_artists:
            _print_ranked_table("Artistas en esta lista", all_artists, "Artista")

        raw = Prompt.ask(
            "\n[bold cyan]Escribe artista(s) o número(s) (ej. 'daft punk' o '1,3' | '0' para volver)[/bold cyan]"
        ).strip()
        if not raw or raw.lower() in ("0", "volver", "menu", "m"):
            return None

        if all_artists and all(p.strip().isdigit() or "-" in p for p in raw.split(",") if p.strip()):
            idxs = _parse_selection(raw, len(all_artists))
            query = ",".join(all_artists[i][0] for i in idxs)
        else:
            query = raw
        filtered = filter_tracks_by_artist(tracks, query)
        if not filtered:
            console.print(f"[yellow]No se encontraron pistas para el artista '{query}'.[/yellow]")
            return None
        return filtered

    with console.status("[bold yellow]Consultando géneros musicales...[/bold yellow]", spinner="dots") as st:
        resolver.enrich_genres(tracks, on_status=lambda m: st.update(f"[bold yellow]{m}[/bold yellow]"))

    g_counts: Counter[str] = Counter()
    for t in tracks:
        for g in t.genres:
            g_counts[g] += 1
    all_genres = g_counts.most_common()
    if all_genres:
        _print_ranked_table("Géneros detectados", all_genres, "Género")
    else:
        console.print("[yellow]No se pudieron obtener géneros para las pistas de esta lista.[/yellow]")
        return None

    raw = Prompt.ask(
        "\n[bold cyan]Escribe género(s) o número(s) (ej. 'rock,pop' o '1,2' | '0' para volver)[/bold cyan]"
    ).strip()
    if not raw or raw.lower() in ("0", "volver", "menu", "m"):
        return None

    if all(p.strip().isdigit() or "-" in p for p in raw.split(",") if p.strip()):
        idxs = _parse_selection(raw, len(all_genres))
        query = ",".join(all_genres[i][0] for i in idxs)
    else:
        query = raw
    filtered = filter_tracks_by_genre(tracks, query)
    if not filtered:
        console.print(f"[yellow]No se encontraron pistas para el género '{query}'.[/yellow]")
        return None
    return filtered


def _describe_media_config(config: AppConfig) -> str:
    if config.media_mode == "audio":
        return f"Audio ({config.audio_format.upper()} • {config.audio_quality})"
    if config.media_mode == "video":
        return f"Video ({config.video_format.upper()} • {config.video_quality})"
    return f"Audio+Video ({config.audio_format.upper()} + {config.video_format.upper()} • {config.video_quality})"


def _prompt_pre_download_config(config: AppConfig) -> Optional[AppConfig]:
    """Permite confirmar o personalizar modo, formato, calidad y opciones antes de descargar."""
    console.print(f"[bold]Configuración actual:[/bold] [cyan]{_describe_media_config(config)}[/cyan]")
    choice = Prompt.ask(
        "[bold yellow]¿Iniciar descarga?[/bold yellow] ([1] Sí, usar actual / [2] Personalizar opciones de descarga / [0] Volver)",
        choices=["0", "1", "2"],
        default="1",
    )
    if choice == "0":
        return None
    if choice == "1":
        return config

    mode = Prompt.ask(
        "Modo de descarga (audio / video / both | 0 = cancelar)",
        choices=["0", *SUPPORTED_MEDIA_MODES],
        default=config.media_mode,
    )
    if mode == "0":
        return None

    audio_fmt = config.audio_format
    audio_qual = config.audio_quality
    video_fmt = config.video_format
    video_qual = config.video_quality
    out_dir = config.output_dir
    organize = config.organize_by_artist_album
    embed_meta = config.embed_metadata
    embed_cov = config.embed_cover
    jobs = config.concurrent_downloads
    cookies_browser = config.cookies_from_browser
    cookies_file = config.cookies_file

    if mode in ("audio", "both"):
        valid_audio_label = ", ".join(dict.fromkeys((*SUPPORTED_FORMATS, *YT_DLP_AUDIO_FORMATS)))
        while True:
            raw_afmt = Prompt.ask(
                f"Formato de audio ({', '.join(SUPPORTED_FORMATS)} o personalizado)",
                default=config.audio_format,
            ).strip().lower()
            if not raw_afmt:
                break
            if is_valid_audio_format(raw_afmt):
                audio_fmt = raw_afmt
                break
            console.print(
                f"[yellow]Aviso: '{raw_afmt}' no es un formato de audio válido para yt-dlp "
                f"(provocaría código 2). Soportados: {valid_audio_label}.[/yellow]"
            )
        while True:
            raw_aqual = Prompt.ask(
                "Calidad de audio (0 = máxima VBR, 0-10, 320K, 256K, 192K, 128K)",
                default=config.audio_quality,
            ).strip()
            if not raw_aqual:
                break
            if is_valid_audio_quality(raw_aqual):
                audio_qual = raw_aqual
                break
            console.print(
                f"[yellow]Calidad inválida: '{raw_aqual}'. Usa 0-10 (VBR) o bitrate como 128K, 192K, 320K.[/yellow]"
            )

    if mode in ("video", "both"):
        valid_video_label = ", ".join(YT_DLP_VIDEO_FORMATS)
        while True:
            raw_vfmt = Prompt.ask(
                f"Formato de video ({', '.join(SUPPORTED_VIDEO_FORMATS)} o personalizado)",
                default=config.video_format,
            ).strip().lower()
            if not raw_vfmt:
                break
            if is_valid_video_format(raw_vfmt):
                video_fmt = raw_vfmt
                break
            console.print(
                f"[yellow]Aviso: '{raw_vfmt}' no es un formato de video válido para yt-dlp "
                f"(provocaría código 2). Soportados: {valid_video_label}.[/yellow]"
            )
        raw_vqual = Prompt.ask(
            f"Resolución máxima de video ({', '.join(SUPPORTED_VIDEO_QUALITIES)} o altura en px)",
            default=config.video_quality,
        ).strip().lower()
        if raw_vqual:
            video_qual = raw_vqual

    if Confirm.ask("¿Personalizar opciones avanzadas (carpeta, Artista/Álbum, tags, hilos, cookies)?", default=False):
        raw_out = Prompt.ask("Carpeta de salida", default=out_dir).strip()
        if raw_out:
            out_dir = str(Path(raw_out).expanduser())
        organize = Confirm.ask("¿Organizar descargas en subcarpetas Artista/Álbum?", default=organize)
        embed_meta = Confirm.ask("¿Incrustar etiquetas ID3/metadatos?", default=embed_meta)
        embed_cov = Confirm.ask("¿Incrustar carátula del álbum?", default=embed_cov)
        report = recommend_concurrent_downloads(Path(out_dir))
        raw_jobs = Prompt.ask(
            f"Descargas simultáneas (hilos, 'auto' = {report.recommended_downloads})",
            default=str(jobs),
        ).strip()
        if raw_jobs.lower() in ("auto", "r", "recomendado"):
            jobs = report.recommended_downloads
        else:
            try:
                jobs = max(1, int(raw_jobs))
            except ValueError:
                pass
        cookies_browser = _prompt_cookies_from_browser(cookies_browser)
        cookies_file = _prompt_cookies_file(cookies_file)

    custom_cfg = replace(
        config,
        output_dir=out_dir,
        media_mode=mode,
        audio_format=audio_fmt,
        audio_quality=audio_qual,
        video_format=video_fmt,
        video_quality=video_qual,
        organize_by_artist_album=organize,
        embed_metadata=embed_meta,
        embed_cover=embed_cov,
        concurrent_downloads=jobs,
        cookies_from_browser=cookies_browser,
        cookies_file=cookies_file,
    )

    if Confirm.ask("¿Guardar esta configuración personalizada como predeterminada?", default=False):
        config.output_dir = custom_cfg.output_dir
        config.media_mode = custom_cfg.media_mode
        config.audio_format = custom_cfg.audio_format
        config.audio_quality = custom_cfg.audio_quality
        config.video_format = custom_cfg.video_format
        config.video_quality = custom_cfg.video_quality
        config.organize_by_artist_album = custom_cfg.organize_by_artist_album
        config.embed_metadata = custom_cfg.embed_metadata
        config.embed_cover = custom_cfg.embed_cover
        config.concurrent_downloads = custom_cfg.concurrent_downloads
        config.cookies_from_browser = custom_cfg.cookies_from_browser
        config.cookies_file = custom_cfg.cookies_file
        config.save()
        console.print("[green]Configuración personalizada guardada.[/green]")

    return custom_cfg


def _prompt_cookies_file(current: str) -> str:
    """Solicita y valida una ruta opcional a un archivo cookies.txt (formato Netscape)."""
    while True:
        raw = Prompt.ask(
            "Ruta de archivo cookies.txt para yt-dlp (opcional, tiene prioridad sobre navegador; vacío o 'ninguno' = desactivar)",
            default=current,
        ).strip().strip('"')
        if not raw or raw.lower() in ("ninguno", "none", "no", "off"):
            return ""
        p = Path(raw).expanduser()
        if p.is_file():
            return str(p)
        console.print(f"[yellow]No se encontró el archivo cookies.txt: '{p}'.[/yellow]")


def _prompt_cookies_from_browser(current: str) -> str:
    """Solicita y valida el navegador para yt-dlp --cookies-from-browser."""
    browsers_label = ", ".join(SUPPORTED_BROWSERS)
    while True:
        raw = Prompt.ask(
            f"Cookies del navegador para yt-dlp ({browsers_label}; vacío o 'ninguno' = desactivar)",
            default=current,
        ).strip()
        if not raw or raw.lower() in ("ninguno", "none", "no", "off"):
            return ""
        if is_valid_browser_spec(raw):
            return raw
        console.print(
            f"[yellow]Navegador no válido: '{raw}'. Usa uno de: {browsers_label} "
            "(opcional ':perfil', ej. firefox:default).[/yellow]"
        )


def _confirm_and_download(
    tracks: list[TrackInfo],
    config: AppConfig,
    auto_confirm: bool = False,
    source_label: str = "Descarga",
) -> None:
    if auto_confirm:
        run_download_queue(tracks, config, source_label=source_label, save_log=True)
        return
    chosen_cfg = _prompt_pre_download_config(config)
    if chosen_cfg is not None:
        run_download_queue(tracks, chosen_cfg, source_label=source_label, save_log=True)


def handle_single_or_playlist(
    config: AppConfig,
    target: Optional[str] = None,
    auto_confirm: bool = False,
    interactive: bool = False,
) -> None:
    if interactive:
        print_sub_header("NMPFS • Descargar audio")
    if not target:
        target = Prompt.ask(
            "\n[bold cyan]Enlace de Spotify, URL o búsqueda ('0' para volver al menú)[/bold cyan]"
        ).strip()
    if not target or target.lower() in ("0", "volver", "menu", "m"):
        return

    cid, csec = config.effective_spotify_credentials()
    resolver = MetadataResolver(
        client_id=cid,
        client_secret=csec,
        refresh_token=config.spotify_refresh_token,
    )

    with console.status("[bold yellow]Resolviendo metadatos...[/bold yellow]", spinner="dots") as status:
        try:
            res = resolver.resolve_detailed(
                target,
                on_status=lambda msg: status.update(f"[bold yellow]{msg}[/bold yellow]"),
            )
        except Exception as exc:
            console.print(f"[bold red]Error al resolver metadatos:[/bold red] {exc}")
            return
    if resolver.refresh_token_changed and resolver.refresh_token:
        config.spotify_refresh_token = resolver.refresh_token
        config.save()

    if res.warning:
        console.print(
            Panel(
                f"[yellow]{res.warning}[/yellow]",
                title="[bold yellow]Aviso de Spotify[/bold yellow]",
                border_style="yellow",
            )
        )

    tracks = res.tracks
    if not tracks:
        console.print("[yellow]No se encontraron pistas para esa entrada.[/yellow]")
        return

    show_tracks_preview(tracks)
    if len(tracks) > 1 and not auto_confirm:
        action = Prompt.ask(
            "[bold yellow]Acción[/bold yellow] ([1] Descargar todas / [2] Filtrar por artista o género / [0] Volver)",
            choices=["0", "1", "2"],
            default="1",
        )
        if action == "0":
            return
        if action == "2":
            filtered = _filter_playlist_interactive(tracks, resolver)
            if not filtered:
                return
            tracks = filtered
            show_tracks_preview(tracks)

    tracks = _filter_existing_before_download(tracks, config)
    if not tracks:
        console.print("[green]Todas las pistas ya existen en la carpeta de descargas. Nada que descargar.[/green]")
        return

    _confirm_and_download(tracks, config, auto_confirm=auto_confirm, source_label=target)


def handle_internal_search(
    config: AppConfig,
    query: Optional[str] = None,
    auto_confirm: bool = False,
    interactive: bool = True,
) -> None:
    if interactive:
        print_sub_header("NMPFS • Buscador interno multiplataforma")
    if not query:
        query = Prompt.ask(
            "\n[bold cyan]Buscar por canción, artista o género ('0' para volver al menú)[/bold cyan]"
        ).strip()
    if not query or query.lower() in ("0", "volver", "menu", "m"):
        return

    searcher = MediaSearcher(yt_dlp_bin=config.resolved_yt_dlp())
    with console.status("[bold yellow]Buscando en YouTube, SoundCloud e iTunes...[/bold yellow]", spinner="dots"):
        results = searcher.search_all(query, limit_per_platform=5)

    if not results:
        console.print("[yellow]No se encontraron resultados en las plataformas disponibles.[/yellow]")
        return

    table = Table(
        title=f"[bold green]Resultados para '{query}' ({len(results)})[/bold green]",
        box=box.ROUNDED,
        expand=True,
    )
    table.add_column("#", style="bold yellow", width=4, justify="right")
    table.add_column("Plataforma", style="cyan", width=12)
    table.add_column("Título", style="bold white")
    table.add_column("Artista / Canal", style="green")
    table.add_column("Álbum", style="dim")
    table.add_column("Duración", justify="right", style="yellow")

    for i, r in enumerate(results, start=1):
        table.add_row(
            str(i),
            r.platform,
            r.title,
            r.artist or "-",
            r.album or "-",
            format_duration(r.duration_ms),
        )
    console.print(table)

    if auto_confirm:
        selected = [results[0].to_track_info()]
    else:
        raw = Prompt.ask(
            "\n[bold cyan]Elige número(s) (ej. '1,3-5', 'all' | '0' para volver)[/bold cyan]",
            default="1",
        ).strip()
        if not raw or raw.lower() in ("0", "volver", "menu", "m"):
            return
        idxs = _parse_selection(raw, len(results))
        if not idxs:
            console.print("[yellow]Selección inválida.[/yellow]")
            return
        selected = [results[i].to_track_info() for i in idxs]

    selected = _filter_existing_before_download(selected, config)
    if not selected:
        console.print("[green]Todas las pistas seleccionadas ya existen en la carpeta de descargas.[/green]")
        return

    _confirm_and_download(selected, config, auto_confirm=auto_confirm, source_label=f"search:{query}")


def handle_discography(
    config: AppConfig,
    artist_query: Optional[str] = None,
    auto_confirm: bool = False,
    interactive: bool = True,
) -> None:
    if interactive:
        print_sub_header("NMPFS • Descarga de discografía completa")
    if not artist_query:
        artist_query = Prompt.ask(
            "\n[bold cyan]Nombre del artista ('0' para volver al menú)[/bold cyan]"
        ).strip()
    if not artist_query or artist_query.lower() in ("0", "volver", "menu", "m"):
        return

    indexer = DiscographyIndexer()
    with console.status(f"[bold yellow]Buscando artista '{artist_query}'...[/bold yellow]", spinner="dots"):
        artists = indexer.search_artists(artist_query)

    if not artists:
        console.print("[yellow]No se encontró ningún artista con ese nombre.[/yellow]")
        return

    if auto_confirm or len(artists) == 1:
        chosen_artist = artists[0]
    else:
        atbl = Table(title="[bold cyan]Artistas encontrados[/bold cyan]", box=box.ROUNDED, expand=True)
        atbl.add_column("#", style="bold yellow", width=4, justify="right")
        atbl.add_column("Nombre", style="bold white")
        atbl.add_column("País", width=6)
        atbl.add_column("Detalle", style="dim")
        for i, a in enumerate(artists, start=1):
            atbl.add_row(str(i), a.name, a.country or "-", a.disambiguation or a.source)
        console.print(atbl)

        pick = Prompt.ask(
            "\n[bold cyan]Selecciona el número del artista ('0' para volver)[/bold cyan]",
            default="1",
        ).strip()
        if not pick or pick.lower() in ("0", "volver", "menu", "m"):
            return
        idxs = _parse_selection(pick, len(artists))
        if not idxs:
            console.print("[yellow]Selección inválida.[/yellow]")
            return
        chosen_artist = artists[idxs[0]]

    with console.status(f"[bold yellow]Indexando discografía de {chosen_artist.name}...[/bold yellow]", spinner="dots"):
        releases = indexer.fetch_discography(chosen_artist)

    if not releases:
        console.print(f"[yellow]No se encontraron lanzamientos para {chosen_artist.name}.[/yellow]")
        return

    rtbl = Table(
        title=f"[bold green]Discografía de {chosen_artist.name} ({len(releases)})[/bold green]",
        box=box.ROUNDED,
        expand=True,
    )
    rtbl.add_column("#", style="bold yellow", width=4, justify="right")
    rtbl.add_column("Tipo", style="cyan", width=10)
    rtbl.add_column("Año", style="yellow", width=6)
    rtbl.add_column("Álbum / Lanzamiento", style="bold white")
    for i, rel in enumerate(releases, start=1):
        rtbl.add_row(str(i), rel.release_type, rel.year or "-", rel.title)
    console.print(rtbl)

    if auto_confirm:
        chosen_releases = releases
    else:
        raw = Prompt.ask(
            "\n[bold cyan]Elige álbum(es) (ej. '1,3-5', 'all' | '0' para volver)[/bold cyan]",
            default="all",
        ).strip()
        if not raw or raw.lower() in ("0", "volver", "menu", "m"):
            return
        idxs = _parse_selection(raw, len(releases))
        if not idxs:
            console.print("[yellow]Selección inválida.[/yellow]")
            return
        chosen_releases = [releases[i] for i in idxs]

    all_tracks: list[TrackInfo] = []
    with console.status("[bold yellow]Obteniendo pistas de los álbumes seleccionados...[/bold yellow]", spinner="dots") as st:
        for idx, rel in enumerate(chosen_releases, start=1):
            st.update(f"[bold yellow]Cargando ({idx}/{len(chosen_releases)}): {rel.title}...[/bold yellow]")
            all_tracks.extend(indexer.fetch_album_tracks(chosen_artist.name, rel))

    if not all_tracks:
        console.print("[yellow]No se encontraron pistas en los lanzamientos seleccionados.[/yellow]")
        return

    show_tracks_preview(all_tracks)
    all_tracks = _filter_existing_before_download(all_tracks, config)
    if not all_tracks:
        console.print("[green]Todas las pistas de esta selección ya existen en tu carpeta.[/green]")
        return

    _confirm_and_download(all_tracks, config, auto_confirm=auto_confirm, source_label=f"discography:{chosen_artist.name}")


def handle_batch_file(
    config: AppConfig,
    batch_path: Optional[str] = None,
    auto_confirm: bool = False,
    interactive: bool = False,
) -> None:
    if interactive:
        print_sub_header("NMPFS • Descarga por lotes (.txt)")
    if not batch_path:
        batch_path = Prompt.ask(
            "\n[bold cyan]Ruta del archivo .txt ('0' para volver al menú)[/bold cyan]"
        ).strip()
    if not batch_path or batch_path.lower() in ("0", "volver", "menu", "m"):
        return
    p = Path(batch_path)
    if not p.is_file():
        console.print(f"[bold red]Archivo no encontrado:[/bold red] {p}")
        return

    lines = [ln.strip() for ln in p.read_text(encoding="utf-8").splitlines() if ln.strip() and not ln.strip().startswith("#")]
    if not lines:
        console.print("[yellow]El archivo está vacío.[/yellow]")
        return

    cid, csec = config.effective_spotify_credentials()
    resolver = MetadataResolver(
        client_id=cid,
        client_secret=csec,
        refresh_token=config.spotify_refresh_token,
    )
    all_tracks: list[TrackInfo] = []

    with console.status(f"[bold yellow]Resolviendo {len(lines)} entradas...[/bold yellow]", spinner="dots") as status:
        for ln in lines:
            try:
                res = resolver.resolve_detailed(
                    ln,
                    on_status=lambda msg: status.update(f"[bold yellow]{msg}[/bold yellow]"),
                )
                if res.warning:
                    console.print(f"[yellow]Aviso ({ln}): {res.warning}[/yellow]")
                all_tracks.extend(res.tracks)
            except Exception as exc:
                console.print(f"[red]Omitido '{ln}': {exc}[/red]")
    if resolver.refresh_token_changed and resolver.refresh_token:
        config.spotify_refresh_token = resolver.refresh_token
        config.save()

    if not all_tracks:
        console.print("[yellow]No se resolvieron pistas válidas.[/yellow]")
        return

    all_tracks = _filter_existing_before_download(all_tracks, config)
    if not all_tracks:
        console.print("[green]Todas las pistas ya existen en la carpeta de descargas. Nada que descargar.[/green]")
        return

    show_tracks_preview(all_tracks)
    _confirm_and_download(all_tracks, config, auto_confirm=auto_confirm, source_label=f"batch:{p.name}")


def handle_format_settings(config: AppConfig) -> None:
    print_sub_header("NMPFS • Modo, formato y calidad")
    mode = Prompt.ask(
        "Modo de descarga (audio / video / both | 0 = volver al menú)",
        choices=["0", *SUPPORTED_MEDIA_MODES],
        default=config.media_mode,
    )
    if mode == "0":
        return

    fmt = config.audio_format
    quality = config.audio_quality
    if mode in ("audio", "both"):
        fmt = Prompt.ask(
            "Formato de audio (0 = volver al menú)",
            choices=["0", *SUPPORTED_FORMATS],
            default=config.audio_format,
        )
        if fmt == "0":
            return
        while True:
            quality = Prompt.ask(
                "Calidad de audio (0 = máxima VBR, 0-10, 192K, 320K | 'volver' para cancelar)",
                default=config.audio_quality,
            ).strip()
            if quality.lower() in ("volver", "menu", "m"):
                return
            if not quality or is_valid_audio_quality(quality):
                break
            console.print(
                f"[yellow]Calidad inválida: '{quality}'. Usa 0-10 (VBR) o bitrate como 128K, 192K, 320K.[/yellow]"
            )

    v_fmt = config.video_format
    v_qual = config.video_quality
    if mode in ("video", "both"):
        valid_video_label = ", ".join(YT_DLP_VIDEO_FORMATS)
        while True:
            v_fmt = Prompt.ask(
                f"Formato de video ({', '.join(SUPPORTED_VIDEO_FORMATS)} o '0' para volver)",
                default=config.video_format,
            ).strip().lower()
            if v_fmt == "0":
                return
            if is_valid_video_format(v_fmt):
                break
            console.print(
                f"[yellow]Aviso: '{v_fmt}' no es un formato de video válido para yt-dlp. "
                f"Soportados: {valid_video_label}.[/yellow]"
            )
        v_qual = Prompt.ask(
            f"Resolución máxima de video ({', '.join(SUPPORTED_VIDEO_QUALITIES)} o altura en px | '0' para volver)",
            default=config.video_quality,
        ).strip().lower()
        if v_qual == "0":
            return

    config.media_mode = mode
    config.audio_format = fmt
    config.audio_quality = quality or "0"
    config.video_format = v_fmt
    config.video_quality = v_qual
    config.save()
    console.print("[green]Modo, formato y calidad guardados.[/green]")


def handle_output_settings(config: AppConfig) -> None:
    print_sub_header("NMPFS • Carpeta de salida y metadatos")
    out_dir = Prompt.ask(
        "Carpeta de descargas ('0' para volver al menú)",
        default=config.output_dir,
    ).strip()
    if out_dir.lower() in ("0", "volver", "menu", "m"):
        return
    if out_dir:
        config.output_dir = str(Path(out_dir).expanduser())
    config.embed_metadata = Confirm.ask("¿Incrustar etiquetas ID3/metadatos?", default=config.embed_metadata)
    config.embed_cover = Confirm.ask("¿Incrustar carátula del álbum?", default=config.embed_cover)
    report = recommend_concurrent_downloads(Path(config.output_dir))
    ram_info = (
        f"{report.available_ram_gb:.1f}/{report.total_ram_gb:.1f} GB"
        if report.available_ram_gb is not None and report.total_ram_gb is not None
        else "N/D"
    )
    disk_info = f"{report.free_disk_gb:.1f} GB" if report.free_disk_gb is not None else "N/D"
    console.print(
        Panel(
            f"[bold]CPU:[/bold] {report.cpu_count} núcleos  |  "
            f"[bold]RAM libre/total:[/bold] {ram_info}  |  "
            f"[bold]Disco libre:[/bold] {disk_info}\n"
            f"[bold green]Recomendado para este equipo:[/bold green] {report.recommended_downloads} descargas simultáneas\n"
            f"[dim]{report.reason}[/dim]",
            title="[bold cyan]Análisis del sistema[/bold cyan]",
            border_style="cyan",
        )
    )
    jobs_raw = Prompt.ask(
        f"Descargas simultáneas (hilos, 'auto' = {report.recommended_downloads})",
        default=str(config.concurrent_downloads),
    ).strip()
    if jobs_raw.lower() in ("auto", "r", "recomendado"):
        config.concurrent_downloads = report.recommended_downloads
    else:
        try:
            config.concurrent_downloads = max(1, int(jobs_raw))
        except ValueError:
            pass
    config.cookies_from_browser = _prompt_cookies_from_browser(config.cookies_from_browser)
    config.cookies_file = _prompt_cookies_file(config.cookies_file)
    config.save()
    console.print("[green]Preferencias guardadas.[/green]")


def _run_organize_existing(config: AppConfig) -> None:
    base_dir = Path(config.output_dir)
    if not base_dir.is_dir():
        console.print(f"[yellow]La carpeta de salida no existe aún:[/yellow] {base_dir}")
        return

    with console.status("[bold yellow]Analizando y organizando archivos de audio...[/bold yellow]", spinner="dots"):
        summary = organize_downloaded_files(base_dir)

    total = summary.moved + summary.overwritten + summary.already_organized + summary.skipped + summary.errors
    if total == 0:
        console.print(f"[yellow]No se encontraron archivos de audio en:[/yellow] {base_dir}")
        return

    interesting = [item for item in summary.items if item.status != "already_organized"]
    if interesting:
        table = Table(title="[bold]Resultado de organización[/bold]", box=box.ROUNDED, expand=True)
        table.add_column("Estado", width=13)
        table.add_column("Archivo", style="white")
        table.add_column("Destino / Detalle", style="dim")

        status_labels = {
            "moved": "[green]MOVIDO[/green]",
            "overwritten": "[yellow]SOBRESCRITO[/yellow]",
            "skipped": "[yellow]OMITIDO[/yellow]",
            "error": "[red]ERROR[/red]",
        }
        for item in interesting[:30]:
            rel_src = item.source.relative_to(base_dir) if item.source.is_relative_to(base_dir) else item.source
            if item.status in ("moved", "overwritten") and item.destination is not None:
                dest_text = str(item.destination.relative_to(base_dir))
            else:
                dest_text = item.detail or str(item.destination or "")
            table.add_row(status_labels.get(item.status, item.status), str(rel_src), dest_text)
        if len(interesting) > 30:
            table.add_row("...", f"+ {len(interesting) - 30} archivos más", "")
        console.print(table)

    console.print(
        f"\n[bold green]Movidos:[/bold green] {summary.moved}  "
        f"[bold yellow]Sobrescritos:[/bold yellow] {summary.overwritten}  "
        f"[bold cyan]Ya organizados:[/bold cyan] {summary.already_organized}  "
        f"[bold yellow]Omitidos:[/bold yellow] {summary.skipped}  "
        f"[bold red]Errores:[/bold red] {summary.errors}"
    )


def handle_organize_library(config: AppConfig) -> None:
    print_sub_header("NMPFS • Organizar biblioteca (Artista / Álbum)")
    mode_label = (
        "[bold green]Activada (Artista/Álbum)[/bold green]"
        if config.organize_by_artist_album
        else "[yellow]Desactivada (carpeta plana)[/yellow]"
    )
    console.print(
        Panel(
            f"[bold]Carpeta de salida:[/bold] {config.output_dir}\n"
            f"[bold]Descargas futuras:[/bold] {mode_label}",
            border_style="cyan",
        )
    )

    options = Table(box=box.ROUNDED, show_header=False, expand=True)
    options.add_column("Opción", style="bold yellow", width=6, justify="center")
    options.add_column("Acción", style="bold white")
    options.add_row("1", "Activar o desactivar organización automática en descargas futuras")
    options.add_row("2", "Organizar ahora los archivos ya descargados (Artista/Álbum)")
    options.add_row("3", "Activar para descargas futuras y organizar archivos existentes ahora")
    options.add_row("0", "Volver al menú principal")
    console.print(options)

    sub = Prompt.ask(
        "\n[bold yellow]Elige una acción[/bold yellow]",
        choices=["0", "1", "2", "3"],
        default="3",
    )
    if sub == "0":
        return

    if sub == "1":
        config.organize_by_artist_album = Confirm.ask(
            "¿Organizar automáticamente las descargas futuras en Artista/Álbum?",
            default=not config.organize_by_artist_album,
        )
        config.save()
        estado = "activada" if config.organize_by_artist_album else "desactivada"
        console.print(f"[green]Organización automática {estado} y guardada.[/green]")
    elif sub == "2":
        _run_organize_existing(config)
    elif sub == "3":
        config.organize_by_artist_album = True
        config.save()
        console.print("[green]Organización automática activada para descargas futuras.[/green]")
        _run_organize_existing(config)


def _run_spotify_pkce_login(client_id: str) -> Optional[str]:
    """Abre el navegador para OAuth2 PKCE y captura el callback en 127.0.0.1:8888."""
    redirect_uri = "http://127.0.0.1:8888/callback"
    auth_url, verifier = MetadataResolver.build_pkce_auth(client_id, redirect_uri)
    result: dict[str, Optional[str]] = {"code": None, "error": None}

    class _CallbackHandler(BaseHTTPRequestHandler):
        def do_GET(self) -> None:  # noqa: N802
            parsed = urlparse(self.path)
            if parsed.path != "/callback":
                self.send_response(404)
                self.end_headers()
                return
            qs = parse_qs(parsed.query)
            result["code"] = (qs.get("code") or [None])[0]
            result["error"] = (qs.get("error") or [None])[0]
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.end_headers()
            body = (
                "<html><body style='font-family:sans-serif;text-align:center;padding:40px;'>"
                "<h2>✔ Autorización recibida en NMPFS</h2>"
                "<p>Ya puedes cerrar esta pestaña y volver a la consola.</p>"
                "</body></html>"
            )
            self.wfile.write(body.encode("utf-8"))

        def log_message(self, format: str, *args: object) -> None:
            return

    # En Windows, permitir reutilización del puerto y manejar errores de binding
    class _ReusableHTTPServer(HTTPServer):
        allow_reuse_address = True
        def server_bind(self):
            self.socket.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            super().server_bind()

    server = None
    try:
        server = _ReusableHTTPServer(("127.0.0.1", 8888), _CallbackHandler)
    except OSError as e:
        console.print(f"[bold red]No se pudo iniciar el servidor OAuth en puerto 8888:[/bold red] {e}")
        console.print("[dim]Intenta cerrar otras aplicaciones que usen el puerto 8888 o ejecuta como administrador.[/dim]")
        return None
    
    server.timeout = 120
    console.print("[cyan]Abriendo navegador para iniciar sesión en Spotify...[/cyan]")
    console.print(f"[dim]Si no se abre automáticamente, visita:\n{auth_url}[/dim]")
    webbrowser.open(auth_url)

    with console.status("[bold yellow]Esperando autorización en http://127.0.0.1:8888/callback ...[/bold yellow]"):
        try:
            server.handle_request()
        except Exception as e:
            console.print(f"[bold red]Error en servidor OAuth:[/bold red] {e}")
            return None
    try:
        server.server_close()
    except Exception:
        pass

    if result["error"]:
        console.print(f"[bold red]Autorización cancelada o denegada:[/bold red] {result['error']}")
        return None
    if not result["code"]:
        console.print("[bold red]No se recibió código de autorización.[/bold red]")
        return None

    return MetadataResolver.exchange_pkce_code(client_id, result["code"], verifier, redirect_uri)


def handle_spotify_credentials(config: AppConfig) -> None:
    print_sub_header("NMPFS • Credenciales de Spotify API")
    console.print(
        Panel(
            "Para playlists de más de 100 canciones (ej. 9,000 pistas), Spotify exige:\n"
            "1. Tu [bold]Client ID[/bold] y [bold]Client Secret[/bold] de Spotify Developer.\n"
            "2. [bold]Iniciar sesión con tu cuenta (OAuth)[/bold] para leer playlists.\n\n"
            "[dim]Importante: En Spotify Developer Dashboard -> tu App -> Settings -> Redirect URIs,\n"
            "agrega exactamente: [bold cyan]http://127.0.0.1:8888/callback[/bold cyan][/dim]",
            border_style="cyan",
        )
    )
    cid = Prompt.ask(
        "Spotify Client ID (vacío para limpiar | '0' para volver al menú)",
        default=config.spotify_client_id,
    ).strip()
    if cid.lower() in ("0", "volver", "menu", "m"):
        return
    csec = Prompt.ask(
        "Spotify Client Secret (vacío para limpiar | '0' para volver al menú)",
        default=config.spotify_client_secret,
    ).strip()
    if csec.lower() in ("0", "volver", "menu", "m"):
        return

    if cid and csec:
        with console.status("[bold yellow]Probando credenciales con Spotify...[/bold yellow]", spinner="dots"):
            ok, msg = MetadataResolver(client_id=cid, client_secret=csec).validate_credentials()
        if ok:
            console.print(f"[bold green]✔ {msg}[/bold green]")
        else:
            console.print(f"[bold red]✘ {msg}[/bold red]")
            if not Confirm.ask("¿Guardar estas credenciales de todas formas?", default=False):
                return

    config.spotify_client_id = cid
    config.spotify_client_secret = csec

    if cid and Confirm.ask("¿Iniciar sesión con tu cuenta de Spotify en el navegador (OAuth) ahora?", default=True):
        try:
            rt = _run_spotify_pkce_login(cid)
            if rt:
                config.spotify_refresh_token = rt
                console.print("[bold green]✔ Sesión de Spotify vinculada correctamente.[/bold green]")
        except Exception as exc:
            console.print(f"[bold red]Error en login OAuth:[/bold red] {exc}")
    elif not cid:
        config.spotify_refresh_token = ""

    config.save()
    console.print("[green]Credenciales guardadas.[/green]")


def _is_yt_dlp_outdated(version: Optional[str], max_days: int = 90) -> bool:
    if not version:
        return False
    parts = version.split(".")
    if len(parts) < 3:
        return False
    try:
        dt = datetime(int(parts[0]), int(parts[1]), int(parts[2]), tzinfo=timezone.utc)
        return (datetime.now(timezone.utc) - dt).days > max_days
    except ValueError:
        return False


def run_doctor(config: AppConfig) -> None:
    yt = config.resolved_yt_dlp()
    yt_ver = get_yt_dlp_version(yt)
    yt_stale = _is_yt_dlp_outdated(yt_ver)
    ff = config.resolved_ffmpeg()
    js_rt = config.resolved_js_runtime()
    doc = Table(title="[bold cyan]Diagnóstico del sistema[/bold cyan]", box=box.ROUNDED, expand=True)
    doc.add_column("Componente", style="bold white")
    doc.add_column("Estado", width=12)
    doc.add_column("Ruta / Detalle", style="dim")

    yt_hint = "No encontrado (ejecuta: pip install yt-dlp)" if os.name != "nt" else "No encontrado en PATH ni en ./bin"
    ff_hint = (
        "No encontrado (instala ffmpeg con apt/dnf/pacman/zypper)"
        if os.name != "nt"
        else "No encontrado en PATH ni en ./bin"
    )
    doc.add_row("Python", "[green]OK[/green]", sys.version.split()[0])
    if yt:
        ver_label = f"{yt} (v{yt_ver})" if yt_ver else yt
        if yt_stale:
            doc.add_row(
                "yt-dlp",
                "[yellow]VIEJO[/yellow]",
                f"{ver_label} — >90 días; actualiza con: pip install -U \"yt-dlp[default]\"",
            )
        else:
            doc.add_row("yt-dlp", "[green]OK[/green]", ver_label)
    else:
        doc.add_row("yt-dlp", "[red]FALTA[/red]", yt_hint)
    doc.add_row(
        "JS Runtime",
        "[green]OK[/green]" if js_rt else "[yellow]FALTA[/yellow]",
        f"{js_rt} (con ejs:github para YouTube)"
        if js_rt
        else "No encontrado (instala node o deno para evitar 'Requested format is not available')",
    )
    doc.add_row("ffmpeg", "[green]OK[/green]" if ff else "[red]FALTA[/red]", ff or ff_hint)
    doc.add_row("Carpeta salida", "[green]OK[/green]", config.output_dir)
    doc.add_row(
        "Organización",
        "[green]OK[/green]",
        "Artista/Álbum" if config.organize_by_artist_album else "Carpeta plana",
    )
    doc.add_row(
        "Cookies navegador",
        "[green]OK[/green]" if config.cookies_from_browser else "[dim]NO[/dim]",
        config.cookies_from_browser or "Desactivado (útil si YouTube pide confirmar que no eres un bot)",
    )
    cookies_file_ok = bool(config.cookies_file) and Path(config.cookies_file).expanduser().is_file()
    doc.add_row(
        "Archivo cookies.txt",
        "[green]OK[/green]" if cookies_file_ok else ("[red]FALTA[/red]" if config.cookies_file else "[dim]NO[/dim]"),
        config.cookies_file or "Desactivado (recomendado en Windows si Chrome bloquea su base de cookies)",
    )
    report = recommend_concurrent_downloads(Path(config.output_dir))
    ram_txt = (
        f"{report.available_ram_gb:.1f} GB libres / {report.total_ram_gb:.1f} GB"
        if report.available_ram_gb is not None and report.total_ram_gb is not None
        else "N/D"
    )
    doc.add_row(
        "Descargas simultáneas",
        "[green]OK[/green]",
        f"{config.concurrent_downloads} hilos (recomendado para este equipo: {report.recommended_downloads})",
    )
    doc.add_row(
        "Recursos equipo",
        "[cyan]INFO[/cyan]",
        f"{report.cpu_count} núcleos CPU • RAM {ram_txt}",
    )
    console.print(doc)


def handle_platforms_and_doctor(config: AppConfig) -> None:
    print_sub_header("NMPFS • Plataformas soportadas y diagnóstico", "Presiona Enter para volver al menú principal")
    ptbl = Table(title="[bold #f59e0b]Plataformas compatibles[/bold #f59e0b]", box=box.ROUNDED, expand=True)
    ptbl.add_column("Plataforma", style="bold white", width=22)
    ptbl.add_column("Contenido", style="cyan", width=14)
    ptbl.add_column("Requisito", style="yellow", width=24)
    ptbl.add_column("Cómo configurarlo fácilmente", style="dim")

    for p in SUPPORTED_PLATFORMS:
        ptbl.add_row(p.name, p.media_type, p.requirement, p.how_to_configure)
    console.print(ptbl)
    console.print()
    run_doctor(config)


def interactive_loop(config: AppConfig) -> int:
    while True:
        clear_screen()
        print_header(config)
        choice = print_menu()

        if choice == "0":
            clear_screen()
            console.print("[bold #f59e0b]¡Hasta luego![/bold #f59e0b]")
            return 0
        if choice == "1":
            handle_single_or_playlist(config, interactive=True)
        elif choice == "2":
            handle_internal_search(config, interactive=True)
        elif choice == "3":
            handle_discography(config, interactive=True)
        elif choice == "4":
            handle_batch_file(config, interactive=True)
        elif choice == "5":
            handle_format_settings(config)
        elif choice == "6":
            handle_output_settings(config)
        elif choice == "7":
            handle_organize_library(config)
        elif choice == "8":
            handle_spotify_credentials(config)
        elif choice == "9":
            handle_platforms_and_doctor(config)

        Prompt.ask("\n[bold yellow][Enter][/bold yellow] [dim]Limpiar pantalla y volver al menú principal[/dim]", default="")


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="nmpfs",
        description="Drhapso Download Center NMPFS (No More Paid For Streaming) - Descargador y conversor de audio libre sin interfaz gráfica.",
    )
    parser.add_argument("target", nargs="?", help="URL de Spotify, URL directa o texto de búsqueda")
    parser.add_argument("-s", "--search", help="Buscar en el buscador interno (canción, artista o género)")
    parser.add_argument("-a", "--artist", help="Indexar y descargar discografía completa de un artista")
    parser.add_argument("-b", "--batch", help="Archivo .txt con una URL o búsqueda por línea")
    parser.add_argument("-m", "--mode", choices=SUPPORTED_MEDIA_MODES, help="Modo: audio, video o both")
    parser.add_argument("-f", "--format", choices=SUPPORTED_FORMATS, help="Formato de audio de salida")
    parser.add_argument("-q", "--quality", help="Calidad de audio (ej. 0, 320K, 192K)")
    parser.add_argument("--video-format", choices=SUPPORTED_VIDEO_FORMATS, help="Formato de video de salida")
    parser.add_argument("--video-quality", choices=SUPPORTED_VIDEO_QUALITIES, help="Resolución máxima de video")
    parser.add_argument("-o", "--output", help="Carpeta de salida")
    parser.add_argument("-j", "--jobs", type=int, help="Número de descargas simultáneas (hilos)")
    parser.add_argument(
        "--cookies-from-browser",
        dest="cookies_from_browser",
        help="Navegador para extraer cookies en yt-dlp (ej. chrome, edge, firefox)",
    )
    parser.add_argument(
        "--cookies",
        dest="cookies_file",
        help="Ruta a un archivo cookies.txt (formato Netscape) para yt-dlp",
    )
    parser.add_argument(
        "--retry-last",
        action="store_true",
        help="Reintentar únicamente las pistas pendientes o fallidas del último trabajo",
    )
    parser.add_argument(
        "--timeout",
        type=int,
        help="Tiempo máximo en segundos por pista (por defecto 300)",
    )
    parser.add_argument(
        "--sleep",
        type=float,
        help="Pausa en segundos entre descargas para evitar rate limits",
    )
    parser.add_argument("--no-tags", action="store_true", help="No incrustar metadatos ni carátula")
    parser.add_argument("--doctor", action="store_true", help="Verificar dependencias (yt-dlp/ffmpeg)")
    parser.add_argument("-y", "--yes", action="store_true", help="Confirmar descarga automáticamente")
    parser.add_argument("-v", "--version", action="version", version=f"%(prog)s {__version__}")
    return parser


def main(argv: Optional[list[str]] = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    config = AppConfig.load()

    if args.mode:
        config.media_mode = args.mode
    if args.format:
        config.audio_format = args.format
    if args.quality:
        config.audio_quality = args.quality
    if args.video_format:
        config.video_format = args.video_format
    if args.video_quality:
        config.video_quality = args.video_quality
    if args.output:
        config.output_dir = str(Path(args.output).expanduser())
    if args.jobs:
        config.concurrent_downloads = max(1, args.jobs)
    if args.cookies_from_browser is not None:
        browser = args.cookies_from_browser.strip()
        if browser.lower() in ("ninguno", "none", "no", "off"):
            browser = ""
        if browser and not is_valid_browser_spec(browser):
            console.print(
                f"[bold red]Navegador inválido para --cookies-from-browser:[/bold red] {browser}\n"
                f"[dim]Soportados: {', '.join(SUPPORTED_BROWSERS)}[/dim]"
            )
            return 2
        config.cookies_from_browser = browser
    if args.cookies_file is not None:
        cfile = args.cookies_file.strip().strip('"')
        if cfile.lower() in ("ninguno", "none", "no", "off"):
            cfile = ""
        if cfile and not Path(cfile).expanduser().is_file():
            console.print(f"[bold red]Archivo cookies.txt no encontrado:[/bold red] {cfile}")
            return 2
        config.cookies_file = str(Path(cfile).expanduser()) if cfile else ""
    if args.timeout is not None:
        config.download_timeout_sec = max(30, args.timeout)
    if args.sleep is not None:
        config.sleep_between_downloads = max(0.0, args.sleep)
    if args.no_tags:
        config.embed_metadata = False
        config.embed_cover = False

    if args.doctor:
        run_doctor(config)
        return 0
    if args.retry_last:
        last_job = DownloadJobLog.load_latest()
        if not last_job:
            console.print("[yellow]No hay ningún trabajo previo guardado en ~/.nmpfs/logs/latest_job.json.[/yellow]")
            return 1
        last_job.validate_against_disk()
        pending = last_job.retryable_tracks()
        if not pending:
            console.print("[green]No quedan pistas pendientes ni fallidas en el último trabajo.[/green]")
            return 0
        console.print(
            f"[cyan]Reintentando {len(pending)} pista(s) pendiente(s)/fallida(s) de:[/cyan] {last_job.source_label}"
        )
        _confirm_and_download(
            pending,
            config,
            auto_confirm=args.yes,
            source_label=f"retry:{last_job.source_label}",
        )
        return 0
    if args.search:
        handle_internal_search(config, args.search, auto_confirm=args.yes, interactive=False)
        return 0
    if args.artist:
        handle_discography(config, args.artist, auto_confirm=args.yes, interactive=False)
        return 0
    if args.batch:
        handle_batch_file(config, args.batch, auto_confirm=args.yes)
        return 0
    if args.target:
        handle_single_or_playlist(config, args.target, auto_confirm=args.yes)
        return 0

    return interactive_loop(config)


if __name__ == "__main__":
    raise SystemExit(main())
