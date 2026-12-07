"""Interfaz CLI y menú interactivo en consola con Rich."""

from __future__ import annotations

import argparse
import os
import sys
import threading
import webbrowser
from concurrent.futures import ThreadPoolExecutor, as_completed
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
from .config import SUPPORTED_FORMATS, AppConfig, recommend_concurrent_downloads
from .downloader import AudioDownloader, DownloadResult
from .metadata import MetadataResolver, TrackInfo
from .organizer import organize_downloaded_files, scan_existing_tracks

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

    status = Table.grid(expand=True)
    status.add_column(ratio=1)
    status.add_column(ratio=1)
    status.add_column(ratio=1)
    status.add_row(
        f"[bold]Formato:[/bold] [yellow]{config.audio_format.upper()}[/yellow] (calidad {config.audio_quality})",
        f"[bold]yt-dlp:[/bold] {'[green]OK[/green]' if yt_ok else '[red]NO[/red]'}  "
        f"[bold]ffmpeg:[/bold] {'[green]OK[/green]' if ff_ok else '[red]NO[/red]'}",
        f"[bold]Spotify:[/bold] {sp_mode}",
    )
    status.add_row(
        f"[bold]Salida:[/bold] [dim]{config.output_dir}[/dim]",
        f"[bold]Tags ID3:[/bold] {'Sí' if config.embed_metadata else 'No'}  "
        f"[bold]Carátula:[/bold] {'Sí' if config.embed_cover else 'No'}  "
        f"[bold]Hilos:[/bold] [cyan]{config.concurrent_downloads}[/cyan]",
        f"[bold]Organización:[/bold] {'[green]Artista/Álbum[/green]' if config.organize_by_artist_album else '[dim]Carpeta plana[/dim]'}",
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

    table.add_row("1", "Descargar audio", "Enlace de Spotify, URL directa o búsqueda por texto")
    table.add_row("2", "Descarga por lotes", "Leer múltiples enlaces/canciones desde un archivo .txt")
    table.add_row("3", "Formato y calidad", "Elegir MP3, FLAC, M4A, OPUS, WAV, AAC u OGG")
    table.add_row("4", "Carpeta y metadatos", "Cambiar ruta de salida, tags ID3 y carátula")
    table.add_row("5", "Credenciales Spotify", "Configurar Client ID/Secret opcionales")
    table.add_row("6", "Diagnóstico", "Verificar rutas de yt-dlp, ffmpeg y configuración")
    table.add_row("7", "Organizar biblioteca", "Organizar descargas actuales y futuras por Artista/Álbum")
    table.add_row("0", "Salir", "Cerrar Drhapso Download Center NMPFS")

    console.print(table)
    return Prompt.ask(
        "\n[bold yellow]Selecciona una opción[/bold yellow]",
        choices=["0", "1", "2", "3", "4", "5", "6", "7"],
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


def _filter_existing_before_download(tracks: list[TrackInfo], config: AppConfig) -> list[TrackInfo]:
    base_dir = Path(config.output_dir)
    with console.status("[bold yellow]Escaneando descargas existentes...[/bold yellow]", spinner="dots"):
        pending, existing = scan_existing_tracks(tracks, base_dir)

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


def run_download_queue(tracks: list[TrackInfo], config: AppConfig) -> list[DownloadResult]:
    downloader = AudioDownloader(config)
    total = len(tracks)
    ordered_results: list[Optional[DownloadResult]] = [None] * total
    max_workers = max(1, min(int(config.concurrent_downloads or 1), max(1, total)))
    counter_lock = threading.Lock()
    completed_count = 0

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
            finally:
                progress.remove_task(track_task)
            return idx, res

        with ThreadPoolExecutor(max_workers=max_workers) as executor:
            futures = [
                executor.submit(_download_one, idx, track)
                for idx, track in enumerate(tracks)
            ]
            for fut in as_completed(futures):
                idx, res = fut.result()
                ordered_results[idx] = res
                with counter_lock:
                    completed_count += 1
                    done = completed_count
                remaining = total - done
                progress.advance(overall, 1)
                progress.update(
                    overall,
                    description=f"[white]Cola total ({done}/{total} • faltan {remaining} • {max_workers} hilos)",
                )

    results = [r for r in ordered_results if r is not None]

    ok_count = sum(1 for r in results if r.success)
    fail_count = len(results) - ok_count
    summary = Table(title="[bold]Resumen de descarga[/bold]", box=box.ROUNDED, expand=True)
    summary.add_column("Estado", width=10)
    summary.add_column("Pista", style="white")
    summary.add_column("Archivo / Error", style="dim")

    for r in results:
        if r.success:
            summary.add_row("[green]OK[/green]", r.track.display_name, str(r.file_path or ""))
        else:
            summary.add_row("[red]ERROR[/red]", r.track.display_name, r.error or "Error desconocido")

    console.print(summary)
    console.print(
        f"\n[bold green]Completadas:[/bold green] {ok_count}  "
        f"[bold red]Fallidas:[/bold red] {fail_count}  "
        f"[bold]Carpeta:[/bold] {config.output_dir}"
    )
    return results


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

    tracks = _filter_existing_before_download(tracks, config)
    if not tracks:
        console.print("[green]Todas las pistas ya existen en la carpeta de descargas. Nada que descargar.[/green]")
        return

    show_tracks_preview(tracks)
    if auto_confirm or Confirm.ask("¿Iniciar descarga? (n = volver al menú)", default=True):
        run_download_queue(tracks, config)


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

    if not all_tracks:
        console.print("[yellow]No se resolvieron pistas válidas.[/yellow]")
        return

    all_tracks = _filter_existing_before_download(all_tracks, config)
    if not all_tracks:
        console.print("[green]Todas las pistas ya existen en la carpeta de descargas. Nada que descargar.[/green]")
        return

    show_tracks_preview(all_tracks)
    if auto_confirm or Confirm.ask(f"¿Descargar {len(all_tracks)} pistas? (n = volver al menú)", default=True):
        run_download_queue(all_tracks, config)


def handle_format_settings(config: AppConfig) -> None:
    print_sub_header("NMPFS • Formato y calidad de audio")
    fmt = Prompt.ask(
        "Formato de salida (0 = volver al menú)",
        choices=["0", *SUPPORTED_FORMATS],
        default=config.audio_format,
    )
    if fmt == "0":
        return
    quality = Prompt.ask(
        "Calidad de audio (0 = máxima VBR, 192K, 320K, etc. | 'volver' para cancelar)",
        default=config.audio_quality,
    ).strip()
    if quality.lower() in ("volver", "menu", "m"):
        return
    config.audio_format = fmt
    config.audio_quality = quality or "0"
    config.save()
    console.print("[green]Formato y calidad guardados.[/green]")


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
    doc.add_row(
        "Organización",
        "[green]OK[/green]",
        "Artista/Álbum" if config.organize_by_artist_album else "Carpeta plana",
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
            handle_batch_file(config, interactive=True)
        elif choice == "3":
            handle_format_settings(config)
        elif choice == "4":
            handle_output_settings(config)
        elif choice == "5":
            handle_spotify_credentials(config)
        elif choice == "6":
            print_sub_header("NMPFS • Diagnóstico del sistema", "Presiona Enter para volver al menú principal")
            run_doctor(config)
        elif choice == "7":
            handle_organize_library(config)

        Prompt.ask("\n[bold yellow][Enter][/bold yellow] [dim]Limpiar pantalla y volver al menú principal[/dim]", default="")


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="nmpfs",
        description="Drhapso Download Center NMPFS (No More Paid For Streaming) - Descargador y conversor de audio libre sin interfaz gráfica.",
    )
    parser.add_argument("target", nargs="?", help="URL de Spotify, URL directa o texto de búsqueda")
    parser.add_argument("-b", "--batch", help="Archivo .txt con una URL o búsqueda por línea")
    parser.add_argument("-f", "--format", choices=SUPPORTED_FORMATS, help="Formato de audio de salida")
    parser.add_argument("-q", "--quality", help="Calidad de audio (ej. 0, 320K, 192K)")
    parser.add_argument("-o", "--output", help="Carpeta de salida")
    parser.add_argument("-j", "--jobs", type=int, help="Número de descargas simultáneas (hilos)")
    parser.add_argument("--no-tags", action="store_true", help="No incrustar metadatos ni carátula")
    parser.add_argument("--doctor", action="store_true", help="Verificar dependencias (yt-dlp/ffmpeg)")
    parser.add_argument("-y", "--yes", action="store_true", help="Confirmar descarga automáticamente")
    parser.add_argument("-v", "--version", action="version", version=f"%(prog)s {__version__}")
    return parser


def main(argv: Optional[list[str]] = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    config = AppConfig.load()

    if args.format:
        config.audio_format = args.format
    if args.quality:
        config.audio_quality = args.quality
    if args.output:
        config.output_dir = str(Path(args.output).expanduser())
    if args.jobs:
        config.concurrent_downloads = max(1, args.jobs)
    if args.no_tags:
        config.embed_metadata = False
        config.embed_cover = False

    if args.doctor:
        run_doctor(config)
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
