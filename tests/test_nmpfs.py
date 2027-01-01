"""Pruebas unitarias para Drhapso Download Center NMPFS."""

from __future__ import annotations

from pathlib import Path

from nmpfs.cli import (
    RemainingPercentColumn,
    _parse_selection,
    _prompt_pre_download_config,
    build_parser,
    compute_progress_percentages,
    handle_discography,
    handle_internal_search,
    handle_organize_library,
    run_download_queue,
)
from nmpfs.config import AppConfig, find_binary, recommend_concurrent_downloads
from nmpfs.discography import AlbumRelease, ArtistCandidate
from nmpfs.downloader import build_video_yt_dlp_command, build_yt_dlp_command, sanitize_filename
from nmpfs.metadata import (
    MetadataResolver,
    TrackInfo,
    filter_tracks_by_artist,
    filter_tracks_by_genre,
    parse_spotify_target,
)
from nmpfs.search import SearchResult
from nmpfs.organizer import (
    UNKNOWN_ALBUM_DIR,
    UNKNOWN_ARTIST_DIR,
    organize_downloaded_files,
    scan_existing_tracks,
)


def test_parse_spotify_urls_and_uris() -> None:
    assert parse_spotify_target("https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC") == (
        "track",
        "4uLU6hMCjMI75M1A2tKUQC",
    )
    assert parse_spotify_target("https://open.spotify.com/intl-es/playlist/37i9dQZF1DXcBWIGoYBM5M?si=123") == (
        "playlist",
        "37i9dQZF1DXcBWIGoYBM5M",
    )
    assert parse_spotify_target("spotify:album:1ATL5GLyefJaxhQzSPVrLX") == (
        "album",
        "1ATL5GLyefJaxhQzSPVrLX",
    )
    assert parse_spotify_target("Daft Punk - Instant Crush") is None


def test_parse_embed_entity_track_and_playlist() -> None:
    track_entity = {
        "type": "track",
        "name": "Instant Crush",
        "artists": [{"name": "Daft Punk"}, {"name": "Julian Casablancas"}],
        "duration": 337000,
        "coverArt": {"sources": [{"url": "https://example.com/cover.jpg"}]},
    }
    tracks = MetadataResolver._parse_embed_entity(track_entity)
    assert len(tracks) == 1
    assert tracks[0].title == "Instant Crush"
    assert tracks[0].artist == "Daft Punk, Julian Casablancas"
    assert tracks[0].cover_url == "https://example.com/cover.jpg"

    playlist_entity = {
        "type": "playlist",
        "name": "Synthwave Mix",
        "trackList": [
            {"title": "Track One", "subtitle": "Artist A", "duration": 180000},
            {"title": "Track Two", "subtitle": "Artist B", "duration": 200000},
        ],
    }
    pl_tracks = MetadataResolver._parse_embed_entity(playlist_entity)
    assert len(pl_tracks) == 2
    assert pl_tracks[0].album == "Synthwave Mix"
    assert pl_tracks[1].track_number == 2


def test_sanitize_and_build_command(tmp_path: Path) -> None:
    assert sanitize_filename('Artist: "Song"? <Live>') == "Artist_ _Song__ _Live_"
    cfg = AppConfig(output_dir=str(tmp_path), audio_format="flac", audio_quality="0")
    track = TrackInfo(title="One More Time", artist="Daft Punk")
    cmd = build_yt_dlp_command(track, cfg, "yt-dlp.exe", r"C:\ffmpeg\ffmpeg.exe")
    assert "--extract-audio" in cmd
    assert "flac" in cmd
    assert "--ffmpeg-location" in cmd
    assert cmd[-1] == "ytsearch1:Daft Punk - One More Time audio"


def test_config_roundtrip(tmp_path: Path) -> None:
    cfg_path = tmp_path / "config.json"
    cfg = AppConfig(output_dir=str(tmp_path / "out"), audio_format="opus", audio_quality="192K")
    cfg.save(cfg_path)
    loaded = AppConfig.load(cfg_path)
    assert loaded.audio_format == "opus"
    assert loaded.audio_quality == "192K"
    assert loaded.output_dir == str(tmp_path / "out")


def test_cli_parser_accepts_flags() -> None:
    parser = build_parser()
    args = parser.parse_args(["https://open.spotify.com/track/abc123", "-f", "mp3", "-y"])
    assert args.target == "https://open.spotify.com/track/abc123"
    assert args.format == "mp3"
    assert args.yes is True


def test_validate_credentials_empty_fails_clearly() -> None:
    ok, msg = MetadataResolver("", "").validate_credentials()
    assert ok is False
    assert "Client ID" in msg


def test_playlist_2026_items_schema_pagination(monkeypatch) -> None:
    resolver = MetadataResolver("cid", "csec")
    monkeypatch.setattr(resolver, "_get_spotify_token", lambda client: "tok")

    responses = {
        "https://api.spotify.com/v1/playlists/pl123": {
            "name": "Mega Playlist",
            "items": {
                "total": 2,
                "items": [{"item": {"name": "Song 1", "artists": [{"name": "A1"}], "album": {"name": "Al1"}}}],
                "next": "https://api.spotify.com/v1/playlists/pl123/items?offset=1",
            },
        },
        "https://api.spotify.com/v1/playlists/pl123/items?offset=1": {
            "total": 2,
            "items": [{"item": {"name": "Song 2", "artists": [{"name": "A2"}], "album": {"name": "Al2"}}}],
            "next": None,
        },
    }
    monkeypatch.setattr(resolver, "_api_get", lambda client, url, auth: responses[url])

    tracks = resolver._resolve_spotify_api("playlist", "pl123")
    assert [t.title for t in tracks] == ["Song 1", "Song 2"]
    assert tracks[1].artist == "A2"


def test_pkce_auth_url_contains_required_params() -> None:
    url, verifier = MetadataResolver.build_pkce_auth("my_cid", "http://127.0.0.1:8888/callback")
    assert "accounts.spotify.com/authorize" in url
    assert "client_id=my_cid" in url
    assert "code_challenge_method=S256" in url
    assert "playlist-read-private" in url
    assert len(verifier) >= 43


def test_find_binary_checks_venv_bin(tmp_path: Path, monkeypatch) -> None:
    fake_bin_dir = tmp_path / "venv_bin"
    fake_bin_dir.mkdir()
    fake_py = fake_bin_dir / "python.exe"
    fake_py.write_text("", encoding="utf-8")
    fake_tool = fake_bin_dir / ("customtool.exe" if __import__("os").name == "nt" else "customtool")
    fake_tool.write_text("", encoding="utf-8")

    monkeypatch.setattr("nmpfs.config.sys.executable", str(fake_py))
    monkeypatch.setattr("nmpfs.config.shutil.which", lambda _: None)
    assert find_binary("customtool") == str(fake_tool)


def test_config_organize_by_artist_album_roundtrip(tmp_path: Path) -> None:
    cfg_path = tmp_path / "config.json"
    cfg = AppConfig(output_dir=str(tmp_path / "out"), organize_by_artist_album=True)
    cfg.save(cfg_path)
    loaded = AppConfig.load(cfg_path)
    assert loaded.organize_by_artist_album is True


def test_build_yt_dlp_command_organized_paths(tmp_path: Path) -> None:
    cfg = AppConfig(output_dir=str(tmp_path), audio_format="mp3", organize_by_artist_album=True)

    track = TrackInfo(title="Instant Crush", artist="Daft Punk", album="Random Access Memories")
    cmd = build_yt_dlp_command(track, cfg, "yt-dlp.exe", None)
    out_template = cmd[cmd.index("-o") + 1]
    assert out_template == str(
        tmp_path / "Daft Punk" / "Random Access Memories" / "Daft Punk - Instant Crush.%(ext)s"
    )

    no_album_track = TrackInfo(title="Loose Track", artist="Artist: X")
    cmd2 = build_yt_dlp_command(no_album_track, cfg, "yt-dlp.exe", None)
    out_template2 = cmd2[cmd2.index("-o") + 1]
    assert out_template2 == str(
        tmp_path / "Artist_ X" / UNKNOWN_ALBUM_DIR / "Artist_ X - Loose Track.%(ext)s"
    )

    direct_track = TrackInfo(title="https://youtu.be/abc", direct_url="https://youtu.be/abc")
    cmd3 = build_yt_dlp_command(direct_track, cfg, "yt-dlp.exe", None)
    out_template3 = cmd3[cmd3.index("-o") + 1]
    assert out_template3 == str(
        tmp_path
        / f"%(artist,uploader|{UNKNOWN_ARTIST_DIR})s"
        / f"%(album|{UNKNOWN_ALBUM_DIR})s"
        / "%(title)s.%(ext)s"
    )


def test_organize_downloaded_files(tmp_path: Path, monkeypatch) -> None:
    tagged_file = tmp_path / "Daft Punk - One More Time.mp3"
    tagged_file.write_bytes(b"audio-1")

    fallback_file = tmp_path / "Justice - Genesis.flac"
    fallback_file.write_bytes(b"audio-2")

    already_dir = tmp_path / "Boards of Canada" / "Geogaddi"
    already_dir.mkdir(parents=True)
    already_file = already_dir / "Music Is Math.mp3"
    already_file.write_bytes(b"audio-3")

    collision_file = tmp_path / "Music Is Math.mp3"
    collision_file.write_bytes(b"duplicate")

    notes_file = tmp_path / "readme.txt"
    notes_file.write_text("keep me", encoding="utf-8")

    fake_tags = {
        tagged_file.resolve(): {"artist": ["Daft Punk"], "album": ["Discovery"]},
        already_file.resolve(): {"artist": ["Boards of Canada"], "album": ["Geogaddi"]},
        collision_file.resolve(): {"artist": ["Boards of Canada"], "album": ["Geogaddi"]},
    }
    monkeypatch.setattr("nmpfs.organizer.mutagen.File", lambda p, easy=True: fake_tags.get(Path(p).resolve()))

    summary = organize_downloaded_files(tmp_path)

    assert summary.moved == 2
    assert summary.overwritten == 1
    assert summary.already_organized == 1
    assert summary.skipped == 0
    assert summary.errors == 0
    assert (tmp_path / "Daft Punk" / "Discovery" / "Daft Punk - One More Time.mp3").is_file()
    assert (tmp_path / "Justice" / UNKNOWN_ALBUM_DIR / "Justice - Genesis.flac").is_file()
    assert already_file.read_bytes() == b"duplicate"
    assert not collision_file.exists()
    assert notes_file.is_file()


def test_scan_existing_tracks(tmp_path: Path, monkeypatch) -> None:
    sub_dir = tmp_path / "Daft Punk" / "Discovery"
    sub_dir.mkdir(parents=True)
    tagged_song = sub_dir / "track01.mp3"
    tagged_song.write_bytes(b"audio-1")

    flat_song = tmp_path / "Artist_ X - Song_.flac"
    flat_song.write_bytes(b"audio-2")

    other_artist_song = tmp_path / "Artist B - Hello.mp3"
    other_artist_song.write_bytes(b"audio-3")

    fake_tags = {
        tagged_song.resolve(): {"artist": ["Daft Punk"], "title": ["One More Time"]},
    }
    monkeypatch.setattr("nmpfs.organizer.mutagen.File", lambda p, easy=True: fake_tags.get(Path(p).resolve()))

    tracks = [
        TrackInfo(title="One More Time", artist="Daft Punk", album="Discovery"),
        TrackInfo(title="Song?", artist="Artist: X"),
        TrackInfo(title="Hello", artist="Artist A"),
        TrackInfo(title="New Song", artist="Daft Punk"),
    ]

    pending, existing = scan_existing_tracks(tracks, tmp_path)

    assert [t.title for t in pending] == ["Hello", "New Song"]
    assert [t.title for t, _ in existing] == ["One More Time", "Song?"]
    assert existing[0][1] == tagged_song
    assert existing[1][1] == flat_song


def test_cli_handle_organize_library_option_3(tmp_path: Path, monkeypatch) -> None:
    song = tmp_path / "Muse - Hysteria.mp3"
    song.write_bytes(b"audio")
    cfg = AppConfig(output_dir=str(tmp_path), organize_by_artist_album=False)

    saved = {"called": False}
    monkeypatch.setattr(cfg, "save", lambda: saved.__setitem__("called", True))
    monkeypatch.setattr("nmpfs.cli.clear_screen", lambda: None)
    monkeypatch.setattr("nmpfs.cli.Prompt.ask", lambda *args, **kwargs: "3")
    monkeypatch.setattr("nmpfs.organizer.mutagen.File", lambda p, easy=True: {"artist": ["Muse"], "album": ["Absolution"]})

    handle_organize_library(cfg)

    assert cfg.organize_by_artist_album is True
    assert saved["called"] is True
    assert (tmp_path / "Muse" / "Absolution" / "Muse - Hysteria.mp3").is_file()


def test_remaining_percent_column_and_queue_progress(tmp_path: Path, monkeypatch) -> None:
    assert compute_progress_percentages(25, 100) == (25.0, 75.0)
    assert compute_progress_percentages(0, 0) == (0.0, 100.0)
    assert compute_progress_percentages(120, 100) == (100.0, 0.0)

    class _FakeTask:
        completed = 3
        total = 10

    rendered = RemainingPercentColumn().render(_FakeTask()).plain  # type: ignore[arg-type]
    assert "30.0% completado" in rendered
    assert "70.0% faltante" in rendered

    from nmpfs.downloader import DownloadResult

    cfg = AppConfig(output_dir=str(tmp_path))
    tracks = [TrackInfo(title=f"Track {i}", artist="Artist") for i in range(5)]
    monkeypatch.setattr(
        "nmpfs.cli.AudioDownloader.download_track",
        lambda self, tr, on_progress=None: DownloadResult(track=tr, success=True, file_path=tmp_path / f"{tr.title}.mp3"),
    )
    results = run_download_queue(tracks, cfg)
    assert len(results) == 5
    assert all(r.success for r in results)


def test_concurrent_download_queue_and_flags(tmp_path: Path, monkeypatch) -> None:
    import threading
    import time
    from nmpfs.downloader import DownloadResult

    parser = build_parser()
    args = parser.parse_args(["https://open.spotify.com/track/abc123", "-j", "6"])
    assert args.jobs == 6

    cfg_path = tmp_path / "cfg.json"
    cfg_path.write_text('{"concurrent_downloads": 0}', encoding="utf-8")
    loaded = AppConfig.load(cfg_path)
    assert loaded.concurrent_downloads == 1

    cfg = AppConfig(output_dir=str(tmp_path), concurrent_downloads=4)
    cmd = build_yt_dlp_command(TrackInfo(title="Song", artist="Artist"), cfg, "yt-dlp", None)
    assert cmd[cmd.index("--concurrent-fragments") + 1] == "4"

    lock = threading.Lock()
    state = {"active": 0, "peak": 0}

    def _slow_download(self, tr, on_progress=None):
        with lock:
            state["active"] += 1
            state["peak"] = max(state["peak"], state["active"])
        time.sleep(0.05)
        with lock:
            state["active"] -= 1
        return DownloadResult(track=tr, success=True, file_path=tmp_path / f"{tr.title}.mp3")

    monkeypatch.setattr("nmpfs.cli.AudioDownloader.download_track", _slow_download)
    tracks = [TrackInfo(title=f"Track {i}", artist="Artist") for i in range(6)]
    results = run_download_queue(tracks, cfg)

    assert state["peak"] > 1
    assert [r.track.title for r in results] == [f"Track {i}" for i in range(6)]


def test_recommend_concurrent_downloads_limits(tmp_path: Path, monkeypatch) -> None:
    monkeypatch.setattr("nmpfs.config.os.cpu_count", lambda: 16)
    monkeypatch.setattr("nmpfs.config._get_memory_gb", lambda: (32.0, 20.0))
    monkeypatch.setattr("nmpfs.config._get_free_disk_gb", lambda _: 100.0)
    rep_high = recommend_concurrent_downloads(tmp_path)
    assert rep_high.recommended_downloads == 8

    monkeypatch.setattr("nmpfs.config.os.cpu_count", lambda: 8)
    monkeypatch.setattr("nmpfs.config._get_memory_gb", lambda: (4.0, 1.9))
    monkeypatch.setattr("nmpfs.config._get_free_disk_gb", lambda _: 20.0)
    rep_low_ram = recommend_concurrent_downloads(tmp_path)
    assert rep_low_ram.recommended_downloads == 1

    monkeypatch.setattr("nmpfs.config.os.cpu_count", lambda: 8)
    monkeypatch.setattr("nmpfs.config._get_memory_gb", lambda: (16.0, 10.0))
    monkeypatch.setattr("nmpfs.config._get_free_disk_gb", lambda _: 0.3)
    rep_low_disk = recommend_concurrent_downloads(tmp_path)
    assert rep_low_disk.recommended_downloads == 1


def test_artist_genre_filters_and_selection_parser() -> None:
    tracks = [
        TrackInfo(title="One More Time", artist="Daft Punk", genres=["electronic", "french house"]),
        TrackInfo(title="Hysteria", artist="Muse", genres=["alternative rock"]),
        TrackInfo(title="Starlight", artist="Muse", genres=["rock"]),
    ]
    assert [t.title for t in filter_tracks_by_artist(tracks, "muse")] == ["Hysteria", "Starlight"]
    assert [t.title for t in filter_tracks_by_genre(tracks, "house")] == ["One More Time"]
    assert _parse_selection("1,3-4", 5) == [0, 2, 3]
    assert _parse_selection("all", 3) == [0, 1, 2]


def test_internal_search_and_discography_handlers(tmp_path: Path, monkeypatch) -> None:
    from nmpfs.downloader import DownloadResult

    parser = build_parser()
    args = parser.parse_args(["-s", "synthwave", "-a", "Daft Punk"])
    assert args.search == "synthwave"
    assert args.artist == "Daft Punk"

    cfg = AppConfig(output_dir=str(tmp_path))
    monkeypatch.setattr(
        "nmpfs.cli.MediaSearcher.search_all",
        lambda self, q, limit_per_platform=5: [
            SearchResult(platform="YouTube", title="Resonance", artist="HOME", url="https://youtu.be/1")
        ],
    )
    downloaded: list[str] = []
    monkeypatch.setattr(
        "nmpfs.cli.AudioDownloader.download_track",
        lambda self, tr, on_progress=None: downloaded.append(tr.title)
        or DownloadResult(track=tr, success=True, file_path=tmp_path / f"{tr.title}.mp3"),
    )
    handle_internal_search(cfg, query="synthwave", auto_confirm=True, interactive=False)
    assert downloaded == ["Resonance"]

    monkeypatch.setattr(
        "nmpfs.cli.DiscographyIndexer.search_artists",
        lambda self, name: [ArtistCandidate(id="a1", name="HOME", source="itunes")],
    )
    monkeypatch.setattr(
        "nmpfs.cli.DiscographyIndexer.fetch_discography",
        lambda self, art: [AlbumRelease(id="rel1", title="Odyssey", release_type="Album", year="2014", source="itunes")],
    )
    monkeypatch.setattr(
        "nmpfs.cli.DiscographyIndexer.fetch_album_tracks",
        lambda self, art_name, rel: [TrackInfo(title="Pyxis", artist="HOME", album="Odyssey")],
    )
    downloaded.clear()
    handle_discography(cfg, artist_query="HOME", auto_confirm=True, interactive=False)
    assert downloaded == ["Pyxis"]


def test_video_mode_command_and_pre_download_picker(tmp_path: Path, monkeypatch) -> None:
    parser = build_parser()
    args = parser.parse_args(["url", "-m", "both", "--video-format", "mkv", "--video-quality", "1080"])
    assert args.mode == "both"
    assert args.video_format == "mkv"
    assert args.video_quality == "1080"

    cfg = AppConfig(
        output_dir=str(tmp_path),
        media_mode="video",
        video_format="mkv",
        video_quality="1080",
        organize_by_artist_album=True,
    )
    track = TrackInfo(title="Resonance", artist="HOME", album="Odyssey")
    cmd = build_video_yt_dlp_command(track, cfg, "yt-dlp", None)
    assert "--merge-output-format" in cmd
    assert cmd[cmd.index("--merge-output-format") + 1] == "mkv"
    assert "bestvideo[height<=1080]+bestaudio/best[height<=1080]/best" in cmd
    assert cmd[cmd.index("-o") + 1] == str(tmp_path / "HOME" / "Odyssey" / "HOME - Resonance.%(ext)s")

    answers = iter(["2", "video", "webm", "540", str(tmp_path / "custom"), "6", "", ""])
    confirms = iter([True, True, False, False, False])
    monkeypatch.setattr("nmpfs.cli.Prompt.ask", lambda *a, **kw: next(answers))
    monkeypatch.setattr("nmpfs.cli.Confirm.ask", lambda *a, **kw: next(confirms))
    base_cfg = AppConfig(output_dir=str(tmp_path), media_mode="audio", audio_format="mp3")
    chosen = _prompt_pre_download_config(base_cfg)
    assert chosen is not None
    assert chosen.media_mode == "video"
    assert chosen.video_format == "webm"
    assert chosen.video_quality == "540"
    assert chosen.output_dir == str(tmp_path / "custom")
    assert chosen.organize_by_artist_album is True
    assert chosen.embed_metadata is False
    assert chosen.concurrent_downloads == 6
    assert base_cfg.media_mode == "audio"


def test_ffmpeg_location_spaces_ogg_alias_and_error_capture(tmp_path: Path, monkeypatch) -> None:
    import io
    from nmpfs.downloader import AudioDownloader

    cfg = AppConfig(output_dir=str(tmp_path), audio_format="ogg", audio_quality="0")
    track = TrackInfo(title="Song", artist="Artist")
    ffmpeg_with_spaces = r"C:\Program Files (x86)\SpotifyBee\bin\ffmpeg.exe"
    cmd = build_yt_dlp_command(track, cfg, "yt-dlp.exe", ffmpeg_with_spaces)
    ff_arg = cmd[cmd.index("--ffmpeg-location") + 1]
    assert not ff_arg.startswith('"')
    assert not ff_arg.endswith('"')
    assert ff_arg == str(Path(ffmpeg_with_spaces).parent)
    assert cmd[cmd.index("--audio-format") + 1] == "vorbis"

    class _FakeProc:
        def __init__(self, *args, **kwargs):
            self.stdout = io.StringIO(
                'Usage: yt-dlp.exe [OPTIONS] URL\n\nyt-dlp.exe: error: invalid audio format "ogg" given\n'
            )

        def wait(self) -> int:
            return 2

    monkeypatch.setattr("nmpfs.downloader.subprocess.Popen", _FakeProc)
    dl = AudioDownloader(cfg)
    ok, path, err = dl._run_cmd(["yt-dlp.exe"], "Convirtiendo...")
    assert ok is False
    assert path is None
    assert err == 'yt-dlp.exe: error: invalid audio format "ogg" given'


def test_format_validation_and_cookies_from_browser(tmp_path: Path, monkeypatch) -> None:
    from nmpfs.config import (
        is_valid_audio_format,
        is_valid_browser_spec,
        is_valid_video_format,
        resolve_yt_dlp_audio_format,
    )

    assert resolve_yt_dlp_audio_format("ogg") == "vorbis"
    assert is_valid_audio_format("ogg") is True
    assert is_valid_audio_format("alac") is True
    assert is_valid_audio_format("xyz") is False
    assert is_valid_video_format("mkv") is True
    assert is_valid_video_format("wmv") is False
    assert is_valid_browser_spec("") is True
    assert is_valid_browser_spec("chrome") is True
    assert is_valid_browser_spec("firefox:default") is True
    assert is_valid_browser_spec("chrome+dpapi:Profile 1") is True
    assert is_valid_browser_spec("unknownbrowser") is False

    cfg_path = tmp_path / "cfg.json"
    cfg = AppConfig(output_dir=str(tmp_path), cookies_from_browser="firefox:default")
    cfg.save(cfg_path)
    loaded = AppConfig.load(cfg_path)
    assert loaded.cookies_from_browser == "firefox:default"

    cfg_bad = tmp_path / "cfg_bad.json"
    cfg_bad.write_text('{"cookies_from_browser": "notabrowser"}', encoding="utf-8")
    assert AppConfig.load(cfg_bad).cookies_from_browser == ""

    track = TrackInfo(title="Song", artist="Artist")
    cmd_audio = build_yt_dlp_command(track, loaded, "yt-dlp.exe", None)
    assert cmd_audio[cmd_audio.index("--cookies-from-browser") + 1] == "firefox:default"
    cmd_video = build_video_yt_dlp_command(track, loaded, "yt-dlp.exe", None)
    assert cmd_video[cmd_video.index("--cookies-from-browser") + 1] == "firefox:default"

    parser = build_parser()
    args = parser.parse_args(["url", "--cookies-from-browser", "edge"])
    assert args.cookies_from_browser == "edge"

    answers = iter(["2", "both", "xyz", "ogg", "0", "wmv", "mkv", "720", str(tmp_path), "4", "chrome", ""])
    confirms = iter([True, True, True, True, False])
    monkeypatch.setattr("nmpfs.cli.Prompt.ask", lambda *a, **kw: next(answers))
    monkeypatch.setattr("nmpfs.cli.Confirm.ask", lambda *a, **kw: next(confirms))
    base_cfg = AppConfig(output_dir=str(tmp_path), media_mode="audio", audio_format="mp3")
    chosen = _prompt_pre_download_config(base_cfg)
    assert chosen is not None
    assert chosen.audio_format == "ogg"
    assert chosen.video_format == "mkv"
    assert chosen.cookies_from_browser == "chrome"


def test_cookies_file_priority_and_locked_db_hint(tmp_path: Path, monkeypatch) -> None:
    import io
    from nmpfs.downloader import AudioDownloader

    cookie_path = tmp_path / "cookies.txt"
    cookie_path.write_text("# Netscape HTTP Cookie File\n", encoding="utf-8")

    cfg = AppConfig(
        output_dir=str(tmp_path),
        cookies_from_browser="chrome",
        cookies_file=str(cookie_path),
    )
    track = TrackInfo(title="Song", artist="Artist")
    cmd = build_yt_dlp_command(track, cfg, "yt-dlp.exe", None)
    assert cmd[cmd.index("--cookies") + 1] == str(cookie_path)
    assert "--cookies-from-browser" not in cmd

    parser = build_parser()
    args = parser.parse_args(["url", "--cookies", str(cookie_path)])
    assert args.cookies_file == str(cookie_path)

    class _LockedProc:
        def __init__(self, *args, **kwargs):
            self.stdout = io.StringIO(
                "ERROR: Could not copy Chrome cookie database. See https://github.com/yt-dlp/yt-dlp/issues/7271 for more info\n"
            )

        def wait(self) -> int:
            return 1

    monkeypatch.setattr("nmpfs.downloader.subprocess.Popen", _LockedProc)
    ok, _, err = AudioDownloader(cfg)._run_cmd(["yt-dlp.exe"], "Convirtiendo...")
    assert ok is False
    assert err is not None
    assert "cookies.txt" in err

    class _DpapiProc:
        def __init__(self, *args, **kwargs):
            self.stdout = io.StringIO(
                "ERROR: Failed to decrypt with DPAPI. See https://github.com/yt-dlp/yt-dlp/issues/10927 for more info\n"
            )

        def wait(self) -> int:
            return 1

    monkeypatch.setattr("nmpfs.downloader.subprocess.Popen", _DpapiProc)
    ok, _, err = AudioDownloader(cfg)._run_cmd(["yt-dlp.exe"], "Convirtiendo...")
    assert ok is False
    assert err is not None
    assert "App-Bound Encryption" in err
    assert "cookies.txt" in err


def test_js_runtime_default_client_and_video_codecs(tmp_path: Path, monkeypatch) -> None:
    cfg = AppConfig(output_dir=str(tmp_path), js_runtime="node", media_mode="video", video_format="mp4")
    track = TrackInfo(title="Song", artist="Artist")

    cmd_audio = build_yt_dlp_command(track, cfg, "yt-dlp.exe", None)
    assert "--extractor-args" not in cmd_audio
    assert "--user-agent" not in cmd_audio
    assert "--no-warnings" not in cmd_audio
    assert cmd_audio[cmd_audio.index("--js-runtimes") + 1] == "node"
    assert cmd_audio[cmd_audio.index("--remote-components") + 1] == "ejs:github"

    cmd_video = build_video_yt_dlp_command(track, cfg, "yt-dlp.exe", None)
    fmt = cmd_video[cmd_video.index("--format") + 1]
    assert "vcodec^=avc1" in fmt
    assert "acodec^=mp4a" in fmt


def test_warning_attached_timeout_cover_cache_and_cookies_copy(tmp_path: Path, monkeypatch) -> None:
    import io
    import time
    from nmpfs.downloader import AudioDownloader, _fetch_cover_bytes

    cfg = AppConfig(output_dir=str(tmp_path), download_timeout_sec=1)

    class _FmtErrProc:
        def __init__(self, *args, **kwargs):
            self.stdout = io.StringIO(
                "WARNING: [youtube] abc: Signature solving failed: Some formats may be missing.\n"
                "ERROR: [youtube] abc: Requested format is not available.\n"
            )

        def poll(self):
            return 1

        def wait(self, timeout=None) -> int:
            return 1

    monkeypatch.setattr("nmpfs.downloader.subprocess.Popen", _FmtErrProc)
    ok, _, err = AudioDownloader(cfg)._run_cmd(["yt-dlp.exe"], "Convirtiendo...")
    assert ok is False
    assert err is not None
    assert "Signature solving failed" in err
    assert "node/deno" in err

    class _HangProc:
        def __init__(self, *args, **kwargs):
            self._killed = False
            self.stdout = self

        def __iter__(self):
            while not self._killed:
                time.sleep(0.05)
            return iter(())

        def poll(self):
            return 1 if self._killed else None

        def terminate(self):
            self._killed = True

        def kill(self):
            self._killed = True

        def wait(self, timeout=None) -> int:
            self._killed = True
            return -1

    monkeypatch.setattr("nmpfs.downloader.subprocess.Popen", _HangProc)
    ok, _, err = AudioDownloader(cfg)._run_cmd(["yt-dlp.exe"], "Convirtiendo...", timeout_sec=0.2)
    assert ok is False
    assert err is not None
    assert "Tiempo de espera agotado" in err

    calls = {"count": 0}

    class _Resp:
        status_code = 200
        content = b"imgbytes"
        headers = {"content-type": "image/jpeg"}

    class _FakeClient:
        def __init__(self, *args, **kwargs):
            pass

        def __enter__(self):
            return self

        def __exit__(self, *args):
            return False

        def get(self, url):
            calls["count"] += 1
            return _Resp()

    monkeypatch.setattr("nmpfs.downloader.httpx.Client", _FakeClient)
    cache: dict = {}
    assert _fetch_cover_bytes("https://example.com/c.jpg", cover_cache=cache) == (b"imgbytes", "image/jpeg")
    assert _fetch_cover_bytes("https://example.com/c.jpg", cover_cache=cache) == (b"imgbytes", "image/jpeg")
    assert calls["count"] == 1

    src_ck = tmp_path / "cookies.txt"
    src_ck.write_text("# Netscape\n", encoding="utf-8")
    dl = AudioDownloader(AppConfig(output_dir=str(tmp_path), cookies_file=str(src_ck)))
    tmp_dir = tmp_path / "isolated"
    tmp_dir.mkdir()
    copied = dl._prepare_cookies_copy(str(tmp_dir))
    assert copied is not None and Path(copied) != src_ck and Path(copied).is_file()


def test_circuit_breaker_and_history_roundtrip(tmp_path: Path, monkeypatch) -> None:
    from nmpfs.cli import _is_yt_dlp_outdated
    from nmpfs.config import is_valid_audio_quality
    from nmpfs.downloader import DownloadResult
    from nmpfs.history import DownloadJobLog

    assert is_valid_audio_quality("0") is True
    assert is_valid_audio_quality("320K") is True
    assert is_valid_audio_quality("max") is False
    assert _is_yt_dlp_outdated("2026.03.17") is True
    assert _is_yt_dlp_outdated("2026.12.12") is False

    attempted: list[str] = []

    def _fail_systemic(self, tr, on_progress=None):
        attempted.append(tr.title)
        return DownloadResult(track=tr, success=False, error="ERROR: Sign in to confirm you're not a bot")

    monkeypatch.setattr("nmpfs.cli.AudioDownloader.download_track", _fail_systemic)
    cfg = AppConfig(output_dir=str(tmp_path), concurrent_downloads=1, circuit_breaker_threshold=3)
    tracks = [TrackInfo(title=f"T{i}", artist="A", track_id=f"id{i}") for i in range(10)]
    results = run_download_queue(tracks, cfg, save_log=False)
    assert len(attempted) == 3
    assert len(results) == 3

    job = DownloadJobLog.create("test", tracks[:2], cfg, logs_dir=tmp_path)
    out_file = tmp_path / "ok.mp3"
    out_file.write_bytes(b"ok")
    job.mark_result(tracks[0], True, out_file, None)
    job.mark_result(tracks[1], False, None, "err")
    latest = tmp_path / "latest_job.json"
    job.save(latest_path=latest)
    loaded = DownloadJobLog.load_latest(latest_path=latest)
    assert loaded is not None
    loaded.validate_against_disk()
    assert [t.title for t in loaded.retryable_tracks()] == ["T1"]


def test_scan_existing_tracks_size_and_target_exts(tmp_path: Path) -> None:
    empty_mp3 = tmp_path / "Artist - Empty.mp3"
    empty_mp3.write_bytes(b"")
    real_mp3 = tmp_path / "Artist - Real.mp3"
    real_mp3.write_bytes(b"audio-data")

    tracks = [
        TrackInfo(title="Empty", artist="Artist"),
        TrackInfo(title="Real", artist="Artist"),
    ]
    pending_audio, existing_audio = scan_existing_tracks(tracks, tmp_path, target_exts={".mp3"})
    assert [t.title for t in pending_audio] == ["Empty"]
    assert [t.title for t, _ in existing_audio] == ["Real"]

    pending_video, existing_video = scan_existing_tracks(tracks, tmp_path, target_exts={".mp4"})
    assert [t.title for t in pending_video] == ["Empty", "Real"]
    assert existing_video == []




