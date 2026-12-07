"""Interfaz CLI y menú interactivo en consola con Rich."""

from __future__ import annotations

import argparse
import os
import sys
import threading
import webbrowser
from collections import Counter
from concurrent.futures import ThreadPoolExecutor, as_completed
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path
from typing import Optional
from urllib.parse import parse_qs, urlparse

from rich import box
from rich.align import Align
from rich.console import Console
from rich.panel import Panel
from rich.progress import BarColumn, Progress, SpinnerColumn, TextColumn, TimeElapsedColumn
from rich.prompt import Confirm, Prompt
from rich.table import Table
from rich.text import Text

from . import __version__
from .config import (
    LOSSLESS_PROFILE_LABELS,
    SUPPORTED_BROWSERS,
    SUPPORTED_FORMATS,
    SUPPORTED_LOSSLESS_PROFILES,
    SUPPORTED_MEDIA_MODES,
    SUPPORTED_VIDEO_FORMATS,
    SUPPORTED_VIDEO_QUALITIES,
    AppConfig,
)
from .discography import DiscographyIndexer
from .downloader import AudioDownloader, DownloadResult
from .history import (
    DownloadJobLog,
    PlaylistHistory,
    normalize_playlist_key,
    scan_existing_downloads,
)
from .metadata import (
    MetadataResolver,
    TrackInfo,
    filter_tracks_by_artist,
    filter_tracks_by_genre,
)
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


def print_sub_header(
    title: str,
    subtitle: str = "Escribe '0' en cualquier entrada para volver al menú principal",
) -> None:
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
        "Centro de descargas libre (Audio y Video) • Sin DRM • Sin licencias • 100% CLI",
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

    audio_label = config.audio_format.upper()
    if config.audio_format in ("flac", "wav") and config.lossless_profile != "auto":
        audio_label = f"{audio_label} • {LOSSLESS_PROFILE_LABELS.get(config.lossless_profile, config.lossless_profile)}"

    if config.media_mode == "audio":
        mode_str = f"[yellow]Audio ({audio_label})[/yellow]"
    elif config.media_mode == "video":
        mode_str = f"[magenta]Video ({config.video_format.upper()} • {config.video_quality})[/magenta]"
    else:
        mode_str = (
            f"[green]Audio+Video ({audio_label}+{config.video_format.upper()})[/green]"
        )

    org_str = "[green]Artista/Álbum[/green]" if config.organize_by_artist_album else "Carpeta única"
    ck_str = f"[green]{config.cookies_browser}[/green]" if config.cookies_browser else "No"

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
    status.add_row(
        f"[bold]Salida:[/bold] [dim]{config.output_dir}[/dim]",
        f"[bold]Organizar:[/bold] {org_str}  [bold]Cookies:[/bold] {ck_str}",
        f"[bold]Paralelas:[/bold] [yellow]{config.concurrent_downloads}[/yellow]  "
        f"[bold]Tags:[/bold] {'Sí' if config.embed_metadata else 'No'}  "
        f"[bold]Carátula:[/bold] {'Sí' if config.embed_cover else 'No'}",
    )
    latest_job = DownloadJobLog.load_latest()
    if latest_job:
        c = latest_job.counts()
        rem = c.get("pending", 0) + c.get("failed", 0)
        if rem > 0:
            status.add_row(
                f"[bold yellow]Log pendiente:[/bold yellow] [yellow]{rem} por reintentar / reanudar (Opción 10)[/yellow]",
                f"[dim]Completadas: {c.get('completed', 0)} | Fallidas: {c.get('failed', 0)}[/dim]",
                "",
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
    table.add_row("2", "Buscador interno", "Buscar canción o artista en la red y elegir qué bajar")
    table.add_row("3", "Discografía completa", "Indexar todos los álbumes de un artista por su nombre")
    table.add_row("4", "Descarga por lotes", "Leer múltiples enlaces o canciones desde un archivo .txt")
    table.add_row("5", "Actualizar última lista", "Detectar y descargar solo pistas nuevas de la última playlist")
    table.add_row("6", "Modo, formato y calidad", "Elegir Audio, Video o Ambos (MP3, FLAC, MP4, MKV, etc.)")
    table.add_row("7", "Carpeta, orden y cookies", "Ruta, organizar por Artista/Álbum, tags y navegador")
    table.add_row("8", "Credenciales Spotify", "Configurar Client ID/Secret y login OAuth (+100 pistas)")
    table.add_row("9", "Plataformas y diagnóstico", "Guía sencilla de plataformas soportadas y test del sistema")
    table.add_row("10", "Reanudar / Reintentar log", "Validar última descarga masiva y bajar solo lo pendiente")
    table.add_row("0", "Salir", "Cerrar Drhapso Download Center NMPFS")

    console.print(table)
    return Prompt.ask(
        "\n[bold yellow]Selecciona una opción[/bold yellow]",
        choices=["0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "10"],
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


def run_download_queue(
    tracks: list[TrackInfo],
    config: AppConfig,
    source_label: str = "descarga",
    job_log: Optional[DownloadJobLog] = None,
    all_tracks_for_log: Optional[list[TrackInfo]] = None,
    skipped_duplicates: Optional[list[tuple[TrackInfo, Path]]] = None,
) -> list[DownloadResult]:
    downloader = AudioDownloader(config)
    results: list[DownloadResult] = []

    if job_log is None and len(all_tracks_for_log or tracks) > 1:
        job_log = DownloadJobLog.create(
            source_label=source_label,
            tracks=all_tracks_for_log or tracks,
            config=config,
            skipped_duplicates=skipped_duplicates,
        )
        job_log.save()

    workers = max(1, min(config.concurrent_downloads, len(tracks) or 1))
    ordered_results: list[Optional[DownloadResult]] = [None] * len(tracks)
    lock = threading.Lock()
    unsaved = 0

    try:
        with Progress(
            SpinnerColumn(style="#f59e0b"),
            TextColumn("[bold blue]{task.description}"),
            BarColumn(bar_width=32, complete_style="green", finished_style="bold green"),
            TextColumn("[progress.percentage]{task.percentage:>5.1f}%"),
            TimeElapsedColumn(),
            console=console,
        ) as progress:
            overall = progress.add_task(
                f"[white]Cola total ({len(tracks)} • {workers} hilos)",
                total=len(tracks),
            )

            def _worker(idx: int, track: TrackInfo) -> tuple[int, DownloadResult]:
                label = f"[{idx + 1}/{len(tracks)}] {track.display_name[:38]}"
                with lock:
                    track_task = progress.add_task(label, total=100.0)

                def _cb(pct: float, status: str) -> None:
                    with lock:
                        progress.update(track_task, completed=pct, description=f"{label} • {status}")

                res = downloader.download_track(track, on_progress=_cb)
                with lock:
                    progress.update(track_task, completed=100.0, visible=False)
                    progress.advance(overall, 1)
                return idx, res

            with ThreadPoolExecutor(max_workers=workers) as pool:
                futures = [pool.submit(_worker, i, t) for i, t in enumerate(tracks)]
                for fut in as_completed(futures):
                    idx, res = fut.result()
                    ordered_results[idx] = res
                    if job_log is not None:
                        with lock:
                            job_log.mark_result(res.track, res.success, res.file_path, res.error)
                            unsaved += 1
                            if unsaved >= 10:
                                job_log.save()
                                unsaved = 0
    finally:
        if job_log is not None:
            job_log.save()

    results = [r for r in ordered_results if r is not None]

    ok_count = sum(1 for r in results if r.success)
    fail_count = len(results) - ok_count
    summary = Table(title="[bold]Resumen de descarga[/bold]", box=box.ROUNDED, expand=True)
    summary.add_column("Estado", width=10)
    summary.add_column("Pista", style="white")
    summary.add_column("Archivo(s) / Error", style="dim")

    for r in results:
        if r.success:
            files_txt = ", ".join(str(p) for p in r.extra_files) if r.extra_files else str(r.file_path or "")
            summary.add_row("[green]OK[/green]", r.track.display_name, files_txt)
        else:
            summary.add_row("[red]ERROR[/red]", r.track.display_name, r.error or "Error desconocido")

    console.print(summary)
    console.print(
        f"\n[bold green]Completadas:[/bold green] {ok_count}  "
        f"[bold red]Fallidas:[/bold red] {fail_count}  "
        f"[bold]Carpeta base:[/bold] {config.output_dir}"
    )
    if job_log is not None:
        console.print(f"[dim]Log de validación guardado en: {job_log.log_path}[/dim]")
    return results


def _run_bulk_with_prescan(
    tracks: list[TrackInfo],
    config: AppConfig,
    source_label: str,
    auto_confirm: bool = False,
    force: bool = False,
) -> list[DownloadResult]:
    """Escanea el disco antes de descargas masivas para evitar duplicados y genera log."""
    to_download = tracks
    skipped_dups: list[tuple[TrackInfo, Path]] = []

    if len(tracks) > 1 and not force:
        with console.status("[bold yellow]Escaneando carpeta de salida para evitar duplicados...[/bold yellow]", spinner="dots"):
            pending, duplicates = scan_existing_downloads(tracks, config)

        if duplicates:
            console.print(
                Panel(
                    f"[bold cyan]Escaneo previo completado[/bold cyan]\n"
                    f"Ya existen [bold green]{len(duplicates)}[/bold green] pistas descargadas en disco.\n"
                    f"Quedan [bold yellow]{len(pending)}[/bold yellow] pistas por descargar.",
                    border_style="cyan",
                )
            )
            if not pending:
                if auto_confirm or not Confirm.ask("Todas las pistas ya existen en disco. ¿Descargar de nuevo?", default=False):
                    return []
            elif auto_confirm:
                to_download = pending
                skipped_dups = duplicates
            else:
                choice = Prompt.ask(
                    f"[bold yellow]Elige[/bold yellow] ([1] Solo {len(pending)} faltantes / [2] Todas ({len(tracks)}) / [0] Volver)",
                    choices=["0", "1", "2"],
                    default="1",
                )
                if choice == "0":
                    return []
                if choice == "1":
                    to_download = pending
                    skipped_dups = duplicates

    return run_download_queue(
        to_download,
        config,
        source_label=source_label,
        all_tracks_for_log=tracks,
        skipped_duplicates=skipped_dups,
    )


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

    rows = (len(items) + cols - 1) // cols
    for r in range(rows):
        row_cells: list[str] = []
        for c in range(cols):
            idx = r + c * rows
            if idx < len(items):
                name, cnt = items[idx]
                row_cells.extend([str(idx + 1), name, str(cnt)])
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
    else:
        with console.status("[bold yellow]Analizando géneros de los artistas...[/bold yellow]", spinner="dots") as st:
            resolver.enrich_genres(
                tracks,
                on_status=lambda msg: st.update(f"[bold yellow]{msg}[/bold yellow]"),
            )
        gcounts: Counter[str] = Counter()
        for t in tracks:
            for g in t.genres:
                gcounts[g] += 1
        all_genres = gcounts.most_common()
        if not all_genres:
            console.print("[yellow]No se pudieron detectar géneros para los artistas de esta lista.[/yellow]")
            return None

        _print_ranked_table("Géneros detectados en esta lista", all_genres, "Género")

        raw = Prompt.ask(
            "\n[bold cyan]Escribe género(s) o número(s) (ej. 'rock' o '1,2' | '0' para volver)[/bold cyan]"
        ).strip()
        if not raw or raw.lower() in ("0", "volver", "menu", "m"):
            return None

        if all_genres and all(p.strip().isdigit() or "-" in p for p in raw.split(",") if p.strip()):
            idxs = _parse_selection(raw, len(all_genres))
            query = ",".join(all_genres[i][0] for i in idxs)
        else:
            query = raw
        filtered = filter_tracks_by_genre(tracks, query)

    if not filtered:
        console.print("[yellow]Ninguna pista de la lista coincidió con ese filtro.[/yellow]")
        return None

    show_tracks_preview(filtered)
    if not Confirm.ask(f"¿Descargar únicamente estas {len(filtered)} pistas seleccionadas?", default=True):
        return None
    return filtered


def handle_single_or_playlist(
    config: AppConfig,
    target: Optional[str] = None,
    auto_confirm: bool = False,
    interactive: bool = False,
    force: bool = False,
    filter_artist: Optional[str] = None,
    filter_genre: Optional[str] = None,
) -> None:
    if interactive:
        print_sub_header("NMPFS • Descargar enlace o texto")
    if not target:
        target = Prompt.ask(
            "\n[bold cyan]Enlace (Spotify/YouTube/etc.) o búsqueda ('0' para volver al menú)[/bold cyan]"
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

    if filter_artist:
        tracks = filter_tracks_by_artist(tracks, filter_artist)
    if filter_genre:
        with console.status("[bold yellow]Consultando géneros de la lista...[/bold yellow]", spinner="dots") as st:
            resolver.enrich_genres(tracks, on_status=lambda msg: st.update(f"[bold yellow]{msg}[/bold yellow]"))
        tracks = filter_tracks_by_genre(tracks, filter_genre)
    if (filter_artist or filter_genre) and not tracks:
        console.print("[yellow]Ninguna pista coincidió con el filtro indicado.[/yellow]")
        return

    pl_key = normalize_playlist_key(target)
    history = PlaylistHistory.load()
    tracks_to_download = tracks

    def _choose_or_filter(candidate_tracks: list[TrackInfo]) -> Optional[list[TrackInfo]]:
        show_tracks_preview(candidate_tracks)
        if auto_confirm:
            return candidate_tracks
        if len(candidate_tracks) > 1 and not (filter_artist or filter_genre):
            action = Prompt.ask(
                f"[bold yellow]¿Qué deseas hacer?[/bold yellow] "
                f"([1] Descargar todas ({len(candidate_tracks)}) / [2] Filtrar por artista o género / [0] Volver)",
                choices=["0", "1", "2"],
                default="1",
            )
            if action == "0":
                return None
            if action == "2":
                return _filter_playlist_interactive(candidate_tracks, resolver)
            return candidate_tracks
        if Confirm.ask("¿Iniciar descarga? (n = volver al menú)", default=True):
            return candidate_tracks
        return None

    if pl_key and not force and not (filter_artist or filter_genre):
        seen_before, new_tracks = history.find_new_tracks(pl_key, tracks)
        if seen_before:
            already_count = len(tracks) - len(new_tracks)
            if not new_tracks:
                console.print(
                    Panel(
                        f"[bold green]¡Playlist al día![/bold green]\n"
                        f"Las {len(tracks)} pistas de esta lista ya fueron descargadas anteriormente.",
                        border_style="green",
                    )
                )
                if auto_confirm or not Confirm.ask("¿Deseas ver/filtrar toda la lista de todas formas?", default=False):
                    return
                picked = _choose_or_filter(tracks)
                if picked is None:
                    return
                tracks_to_download = picked
            elif len(new_tracks) < len(tracks):
                console.print(
                    Panel(
                        f"[bold #f59e0b]¡Se detectaron {len(new_tracks)} pistas nuevas![/bold #f59e0b]\n"
                        f"[dim]Ya tenías {already_count} pistas descargadas de esta misma lista.[/dim]",
                        border_style="#f59e0b",
                    )
                )
                show_tracks_preview(new_tracks)
                if auto_confirm:
                    tracks_to_download = new_tracks
                else:
                    mode = Prompt.ask(
                        f"[bold yellow]Elige qué descargar[/bold yellow] "
                        f"([1] Solo {len(new_tracks)} nuevas / [2] Todas ({len(tracks)}) / [3] Filtrar por artista/género / [0] Volver)",
                        choices=["0", "1", "2", "3"],
                        default="1",
                    )
                    if mode == "0":
                        return
                    if mode == "1":
                        tracks_to_download = new_tracks
                    elif mode == "2":
                        tracks_to_download = tracks
                    else:
                        picked = _filter_playlist_interactive(tracks, resolver)
                        if picked is None:
                            return
                        tracks_to_download = picked
            else:
                picked = _choose_or_filter(tracks)
                if picked is None:
                    return
                tracks_to_download = picked
        else:
            picked = _choose_or_filter(tracks)
            if picked is None:
                return
            tracks_to_download = picked
    else:
        picked = _choose_or_filter(tracks)
        if picked is None:
            return
        tracks_to_download = picked

    results = _run_bulk_with_prescan(
        tracks_to_download,
        config,
        source_label=target,
        auto_confirm=auto_confirm,
        force=force,
    )
    if pl_key:
        succeeded = [r.track for r in results if r.success]
        if succeeded:
            history.record_downloads(
                pl_key,
                target,
                succeeded,
                title=tracks[0].album if tracks else "",
            )
            history.save()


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
            "\n[bold cyan]Escribe nombre de canción o artista ('0' para volver al menú)[/bold cyan]"
        ).strip()
    if not query or query.lower() in ("0", "volver", "menu", "m"):
        return

    searcher = MediaSearcher(yt_dlp_bin=config.resolved_yt_dlp())
    with console.status("[bold yellow]Buscando en YouTube, SoundCloud e iTunes...[/bold yellow]", spinner="dots"):
        results = searcher.search_all(query, limit_per_platform=5)

    if not results:
        console.print("[yellow]No se encontraron resultados en las plataformas disponibles.[/yellow]")
        return

    table = Table(title=f"[bold green]Resultados para '{query}' ({len(results)})[/bold green]", box=box.ROUNDED, expand=True)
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
        raw_sel = Prompt.ask(
            "\n[bold yellow]Números a descargar (ej. 1 o 1,3 | 'all' para todos | '0' para volver)[/bold yellow]",
            default="1",
        ).strip()
        if raw_sel.lower() in ("0", "volver", "menu", "m"):
            return
        idxs = _parse_selection(raw_sel, len(results))
        if not idxs:
            console.print("[yellow]Selección no válida.[/yellow]")
            return
        selected = [results[i].to_track_info() for i in idxs]

    run_download_queue(selected, config)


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
            "\n[bold yellow]Elige el número del artista ('0' para volver)[/bold yellow]",
            default="1",
        ).strip()
        if pick.lower() in ("0", "volver", "menu", "m"):
            return
        if not pick.isdigit() or not (1 <= int(pick) <= len(artists)):
            console.print("[yellow]Selección no válida.[/yellow]")
            return
        chosen_artist = artists[int(pick) - 1]

    with console.status(
        f"[bold yellow]Indexando discografía completa de {chosen_artist.name}...[/bold yellow]",
        spinner="dots",
    ) as status:
        releases = indexer.fetch_discography(
            chosen_artist,
            on_status=lambda msg: status.update(f"[bold yellow]{msg}[/bold yellow]"),
        )

    if not releases:
        console.print("[yellow]No se encontraron lanzamientos para este artista.[/yellow]")
        return

    rtbl = Table(
        title=f"[bold green]Discografía indexada de {chosen_artist.name} ({len(releases)} lanzamientos)[/bold green]",
        box=box.SIMPLE_HEAVY,
        expand=True,
    )
    rtbl.add_column("#", style="bold yellow", width=4, justify="right")
    rtbl.add_column("Año", style="cyan", width=6)
    rtbl.add_column("Tipo", style="magenta", width=20)
    rtbl.add_column("Título", style="bold white")

    for i, rel in enumerate(releases, start=1):
        rtbl.add_row(str(i), rel.year or "----", rel.release_type, rel.title)
    console.print(rtbl)

    if auto_confirm:
        selected_releases = [r for r in releases if r.release_type == "Album"] or releases
    else:
        console.print(
            "\n[bold]Opciones:[/bold] [yellow][1][/yellow] Solo álbumes de estudio  "
            "[yellow][2][/yellow] Toda la discografía  "
            "[yellow][3][/yellow] Elegir números (ej. 1,3-5)  "
            "[yellow][0][/yellow] Volver"
        )
        mode = Prompt.ask("Selección", choices=["0", "1", "2", "3"], default="1")
        if mode == "0":
            return
        if mode == "1":
            selected_releases = [r for r in releases if r.release_type == "Album"] or releases
        elif mode == "2":
            selected_releases = releases
        else:
            raw_sel = Prompt.ask("Números de lanzamientos (ej. 1,2,4-6)").strip()
            idxs = _parse_selection(raw_sel, len(releases))
            if not idxs:
                console.print("[yellow]Selección no válida.[/yellow]")
                return
            selected_releases = [releases[i] for i in idxs]

    all_tracks: list[TrackInfo] = []
    with console.status("[bold yellow]Obteniendo lista detallada de canciones...[/bold yellow]", spinner="dots") as status:
        for idx, rel in enumerate(selected_releases, start=1):
            status.update(
                f"[bold yellow]Leyendo pistas ({idx}/{len(selected_releases)}): {rel.title}...[/bold yellow]"
            )
            try:
                all_tracks.extend(indexer.fetch_album_tracks(chosen_artist.name, rel))
            except Exception:
                continue

    if not all_tracks:
        console.print("[yellow]No se pudieron obtener pistas de los lanzamientos seleccionados.[/yellow]")
        return

    show_tracks_preview(all_tracks)
    if auto_confirm or Confirm.ask(f"¿Descargar {len(all_tracks)} canciones?", default=True):
        _run_bulk_with_prescan(
            all_tracks,
            config,
            source_label=f"Discografía: {chosen_artist.name}",
            auto_confirm=auto_confirm,
        )


def handle_update_last_playlist(config: AppConfig) -> None:
    print_sub_header("NMPFS • Actualizar última playlist")
    history = PlaylistHistory.load()
    last = history.get_last_playlist()
    if not last or not last.url:
        console.print(
            Panel(
                "[yellow]Aún no hay ninguna playlist registrada en el historial.[/yellow]\n"
                "Descarga primero una playlist con la Opción 1.",
                border_style="yellow",
            )
        )
        return
    console.print(
        f"[cyan]Última playlist:[/cyan] [bold]{last.title or last.url}[/bold] "
        f"[dim]({len(last.track_keys)} pistas registradas)[/dim]\n"
    )
    handle_single_or_playlist(config, target=last.url, auto_confirm=False, interactive=False)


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

    lines = [
        ln.strip()
        for ln in p.read_text(encoding="utf-8").splitlines()
        if ln.strip() and not ln.strip().startswith("#")
    ]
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

    if not all_tracks:
        console.print("[yellow]No se resolvieron pistas válidas.[/yellow]")
        return

    show_tracks_preview(all_tracks)
    if auto_confirm or Confirm.ask(f"¿Descargar {len(all_tracks)} pistas? (n = volver al menú)", default=True):
        _run_bulk_with_prescan(
            all_tracks,
            config,
            source_label=f"Lote: {p.name}",
            auto_confirm=auto_confirm,
        )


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
    lossless_profile = config.lossless_profile
    if mode in ("audio", "both"):
        fmt = Prompt.ask(
            "Formato de audio (0 = volver al menú)",
            choices=["0", *SUPPORTED_FORMATS],
            default=config.audio_format,
        )
        if fmt == "0":
            return
        if fmt in ("flac", "wav"):
            ltbl = Table(title="[bold cyan]Perfiles Sin Pérdida (HiFi / Hi-Res)[/bold cyan]", box=box.ROUNDED, expand=True)
            ltbl.add_column("Perfil", style="bold yellow", width=16)
            ltbl.add_column("Calidad", style="bold white")
            for key in SUPPORTED_LOSSLESS_PROFILES:
                ltbl.add_row(key, LOSSLESS_PROFILE_LABELS[key])
            console.print(ltbl)
            console.print(
                "[dim]Nota: La calidad Hi-Res real (24-bit / 48-192 kHz) depende de la fuente "
                "(ej. Bandcamp o archivos originales). En fuentes comprimidas como YouTube, "
                "el perfil convierte el contenedor pero no restaura frecuencias perdidas.[/dim]"
            )
            lossless_profile = Prompt.ask(
                "Perfil HiFi / Hi-Res (0 = volver al menú)",
                choices=["0", *SUPPORTED_LOSSLESS_PROFILES],
                default=config.lossless_profile,
            )
            if lossless_profile == "0":
                return
            quality = "0"
        else:
            quality = Prompt.ask(
                "Calidad de audio (0 = máxima VBR, 192K, 320K, etc. | 'volver' para cancelar)",
                default=config.audio_quality,
            ).strip()
            if quality.lower() in ("volver", "menu", "m"):
                return

    v_fmt = config.video_format
    v_qual = config.video_quality
    if mode in ("video", "both"):
        v_fmt = Prompt.ask(
            "Formato de video (0 = volver al menú)",
            choices=["0", *SUPPORTED_VIDEO_FORMATS],
            default=config.video_format,
        )
        if v_fmt == "0":
            return
        v_qual = Prompt.ask(
            "Resolución máxima de video (0 = volver al menú)",
            choices=["0", *SUPPORTED_VIDEO_QUALITIES],
            default=config.video_quality,
        )
        if v_qual == "0":
            return

    config.media_mode = mode
    config.audio_format = fmt
    config.audio_quality = quality or "0"
    config.lossless_profile = lossless_profile
    config.video_format = v_fmt
    config.video_quality = v_qual
    config.save()
    console.print("[green]Modo, formato y calidad guardados.[/green]")


def handle_output_settings(config: AppConfig) -> None:
    print_sub_header("NMPFS • Carpeta, organización y cookies")
    out_dir = Prompt.ask(
        "Carpeta de descargas ('0' para volver al menú)",
        default=config.output_dir,
    ).strip()
    if out_dir.lower() in ("0", "volver", "menu", "m"):
        return
    if out_dir:
        config.output_dir = str(Path(out_dir).expanduser())

    config.organize_by_artist_album = Confirm.ask(
        "¿Organizar archivos en subcarpetas Artista/Álbum/?",
        default=config.organize_by_artist_album,
    )
    config.embed_metadata = Confirm.ask("¿Incrustar etiquetas ID3/metadatos?", default=config.embed_metadata)
    config.embed_cover = Confirm.ask("¿Incrustar carátula del álbum?", default=config.embed_cover)
    jobs_str = Prompt.ask(
        "Descargas simultáneas (1 a 8; recomendado 3-4 para mayor velocidad sin perder calidad)",
        default=str(config.concurrent_downloads),
    ).strip()
    if jobs_str.isdigit():
        config.concurrent_downloads = max(1, min(int(jobs_str), 8))

    console.print(
        "\n[dim]Cookies del navegador (opcional): útil solo si descargas videos privados, "
        "con restricción de edad o cuentas de pago (ej. Instagram/YouTube/Bilibili).[/dim]"
    )
    browser = Prompt.ask(
        "Navegador para leer cookies ('ninguno' para desactivar)",
        choices=["ninguno", *[b for b in SUPPORTED_BROWSERS if b]],
        default=config.cookies_browser or "ninguno",
    )
    config.cookies_browser = "" if browser == "ninguno" else browser
    config.save()
    console.print("[green]Preferencias guardadas.[/green]")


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

    server = HTTPServer(("127.0.0.1", 8888), _CallbackHandler)
    server.timeout = 120
    console.print("[cyan]Abriendo navegador para iniciar sesión en Spotify...[/cyan]")
    console.print(f"[dim]Si no se abre automáticamente, visita:\n{auth_url}[/dim]")
    webbrowser.open(auth_url)

    with console.status("[bold yellow]Esperando autorización en http://127.0.0.1:8888/callback ...[/bold yellow]"):
        server.handle_request()
    server.server_close()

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


def run_doctor(config: AppConfig) -> None:
    yt = config.resolved_yt_dlp()
    ff = config.resolved_ffmpeg()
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
    doc.add_row("yt-dlp", "[green]OK[/green]" if yt else "[red]FALTA[/red]", yt or yt_hint)
    doc.add_row("ffmpeg", "[green]OK[/green]" if ff else "[red]FALTA[/red]", ff or ff_hint)
    doc.add_row("Carpeta salida", "[green]OK[/green]", config.output_dir)
    console.print(doc)


def handle_platforms_and_doctor(config: AppConfig) -> None:
    print_sub_header("NMPFS • Plataformas soportadas y diagnóstico", "Presiona Enter para volver al menú principal")
    ptbl = Table(title="[bold #f59e0b]Plataformas de Audio y Video compatibles[/bold #f59e0b]", box=box.ROUNDED, expand=True)
    ptbl.add_column("Plataforma", style="bold white", width=22)
    ptbl.add_column("Contenido", style="cyan", width=14)
    ptbl.add_column("Requisito", style="yellow", width=24)
    ptbl.add_column("Cómo configurarlo fácilmente", style="dim")

    for p in SUPPORTED_PLATFORMS:
        ptbl.add_row(p.name, p.media_type, p.requirement, p.how_to_configure)
    console.print(ptbl)
    console.print()
    run_doctor(config)


def handle_resume_job_log(config: AppConfig, auto_confirm: bool = False, interactive: bool = True) -> None:
    if interactive:
        print_sub_header("NMPFS • Validación y reanudación desde log")
    job = DownloadJobLog.load_latest()
    if not job:
        console.print(
            Panel(
                "[yellow]No hay ningún log de descarga masiva guardado todavía.[/yellow]",
                border_style="yellow",
            )
        )
        return

    counts = job.validate_against_disk()
    job.save()
    retryable = job.retryable_tracks()

    ltbl = Table(title=f"[bold cyan]Log: {job.source_label}[/bold cyan]", box=box.ROUNDED, expand=True)
    ltbl.add_column("Estado", style="bold white")
    ltbl.add_column("Cantidad", justify="right", style="bold yellow")
    ltbl.add_row("[green]Completadas (verificadas en disco)[/green]", str(counts.get("completed", 0)))
    ltbl.add_row("[cyan]Omitidas (ya existían en disco)[/cyan]", str(counts.get("skipped_duplicate", 0)))
    ltbl.add_row("[red]Fallidas (para reintentar)[/red]", str(counts.get("failed", 0)))
    ltbl.add_row("[yellow]Pendientes (sin descargar)[/yellow]", str(counts.get("pending", 0)))
    console.print(ltbl)
    console.print(f"[dim]Archivo de log: {job.log_path}[/dim]\n")

    if not retryable:
        console.print("[bold green]✔ Todas las pistas de este log ya están completadas.[/bold green]")
        return

    show_tracks_preview(retryable)
    if auto_confirm or Confirm.ask(f"¿Reanudar/reintentar únicamente estas {len(retryable)} pistas?", default=True):
        run_download_queue(retryable, config, source_label=job.source_label, job_log=job)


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
            handle_update_last_playlist(config)
        elif choice == "6":
            handle_format_settings(config)
        elif choice == "7":
            handle_output_settings(config)
        elif choice == "8":
            handle_spotify_credentials(config)
        elif choice == "9":
            handle_platforms_and_doctor(config)
        elif choice == "10":
            handle_resume_job_log(config, interactive=True)

        Prompt.ask("\n[bold yellow][Enter][/bold yellow] [dim]Limpiar pantalla y volver al menú principal[/dim]", default="")


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="nmpfs",
        description="Drhapso Download Center NMPFS (No More Paid For Streaming) - Descargador de audio y video libre.",
    )
    parser.add_argument("target", nargs="?", help="URL de Spotify/YouTube/SoundCloud/etc. o búsqueda de texto")
    parser.add_argument("-s", "--search", help="Buscar canción o artista en múltiples plataformas")
    parser.add_argument("-d", "--discography", help="Indexar y descargar discografía completa de un artista")
    parser.add_argument("-b", "--batch", help="Archivo .txt con una URL o búsqueda por línea")
    parser.add_argument("-m", "--mode", choices=SUPPORTED_MEDIA_MODES, help="Modo: audio, video o both")
    parser.add_argument("-f", "--format", choices=SUPPORTED_FORMATS, help="Formato de audio de salida")
    parser.add_argument("-q", "--quality", help="Calidad de audio (ej. 0, 320K, 192K)")
    parser.add_argument(
        "--lossless-profile",
        choices=SUPPORTED_LOSSLESS_PROFILES,
        help="Perfil sin pérdida para FLAC/WAV: auto, hifi_16_44, hires_24_48, hires_24_96, hires_24_192",
    )
    parser.add_argument("--video-format", choices=SUPPORTED_VIDEO_FORMATS, help="Formato de video de salida")
    parser.add_argument("--video-quality", choices=SUPPORTED_VIDEO_QUALITIES, help="Resolución máxima de video")
    parser.add_argument("-o", "--output", help="Carpeta de salida")
    parser.add_argument("-j", "--jobs", type=int, help="Descargas simultáneas (1-8, por defecto 3)")
    parser.add_argument("--organize", action="store_true", help="Organizar descargas en Artista/Álbum")
    parser.add_argument("--filter-artist", help="Filtrar pistas de una lista por artista")
    parser.add_argument("--filter-genre", help="Filtrar pistas de una lista por género")
    parser.add_argument("--no-tags", action="store_true", help="No incrustar metadatos ni carátula")
    parser.add_argument("--force", action="store_true", help="Descargar toda la playlist ignorando el historial previo")
    parser.add_argument("--resume", action="store_true", help="Validar último log y reanudar pistas pendientes/fallidas")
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
    if args.lossless_profile:
        config.lossless_profile = args.lossless_profile
    if args.video_format:
        config.video_format = args.video_format
    if args.video_quality:
        config.video_quality = args.video_quality
    if args.output:
        config.output_dir = str(Path(args.output).expanduser())
    if args.jobs is not None:
        config.concurrent_downloads = max(1, min(args.jobs, 8))
    if args.organize:
        config.organize_by_artist_album = True
    if args.no_tags:
        config.embed_metadata = False
        config.embed_cover = False

    if args.doctor:
        run_doctor(config)
        return 0
    if args.resume:
        handle_resume_job_log(config, auto_confirm=args.yes, interactive=False)
        return 0
    if args.search:
        handle_internal_search(config, args.search, auto_confirm=args.yes, interactive=False)
        return 0
    if args.discography:
        handle_discography(config, args.discography, auto_confirm=args.yes, interactive=False)
        return 0
    if args.batch:
        handle_batch_file(config, args.batch, auto_confirm=args.yes)
        return 0
    if args.target:
        handle_single_or_playlist(
            config,
            args.target,
            auto_confirm=args.yes,
            force=args.force,
            filter_artist=args.filter_artist,
            filter_genre=args.filter_genre,
        )
        return 0

    return interactive_loop(config)


if __name__ == "__main__":
    raise SystemExit(main())
