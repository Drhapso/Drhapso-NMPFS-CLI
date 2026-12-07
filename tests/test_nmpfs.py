"""Pruebas unitarias para Drhapso Download Center NMPFS."""

from __future__ import annotations

from pathlib import Path

from nmpfs.cli import _parse_selection, _print_ranked_table, build_parser, run_download_queue
from nmpfs.config import AppConfig, find_binary
from nmpfs.discography import AlbumRelease, ArtistCandidate, DiscographyIndexer
from nmpfs.downloader import (
    DownloadResult,
    _COVER_CACHE,
    _fetch_cover_cached,
    build_video_yt_dlp_command,
    build_yt_dlp_command,
    resolve_target_dir,
    sanitize_filename,
)
from nmpfs.history import (
    DownloadJobLog,
    PlaylistHistory,
    normalize_playlist_key,
    scan_existing_downloads,
)
from nmpfs.metadata import (
    MetadataResolver,
    TrackInfo,
    filter_tracks_by_artist,
    filter_tracks_by_genre,
    parse_spotify_target,
)
from nmpfs.search import SearchResult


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


def test_playlist_history_detects_only_new_tracks(tmp_path: Path) -> None:
    hist_path = tmp_path / "history.json"
    url = "https://open.spotify.com/playlist/0dJmYXZtlqge1h4E1OTKvZ?si=abc"
    key = normalize_playlist_key(url)
    assert key == "spotify:playlist:0dJmYXZtlqge1h4E1OTKvZ"

    t1 = TrackInfo(title="Song 1", artist="A1", track_id="id1")
    t2 = TrackInfo(title="Song 2", artist="A2", track_id="id2")
    t3 = TrackInfo(title="Song 3", artist="A3", track_id="id3")

    history = PlaylistHistory()
    seen, new = history.find_new_tracks(key, [t1, t2])
    assert seen is False
    assert len(new) == 2

    history.record_downloads(key, url, [t1, t2], title="Mi Lista")
    history.save(hist_path)

    reloaded = PlaylistHistory.load(hist_path)
    last = reloaded.get_last_playlist()
    assert last is not None
    assert last.title == "Mi Lista"

    seen2, new2 = reloaded.find_new_tracks(key, [t1, t2, t3])
    assert seen2 is True
    assert [t.title for t in new2] == ["Song 3"]


def test_optional_artist_album_folder_organization(tmp_path: Path) -> None:
    track = TrackInfo(title="Aerodynamic", artist="Daft Punk", album="Discovery")

    flat_cfg = AppConfig(output_dir=str(tmp_path), organize_by_artist_album=False)
    assert flat_cfg.organize_by_artist_album is False
    assert resolve_target_dir(track, flat_cfg) == tmp_path

    org_cfg = AppConfig(output_dir=str(tmp_path), organize_by_artist_album=True)
    assert resolve_target_dir(track, org_cfg) == tmp_path / "Daft Punk" / "Discovery"


def test_video_command_and_cookies(tmp_path: Path) -> None:
    cfg = AppConfig(
        output_dir=str(tmp_path),
        media_mode="video",
        video_format="mkv",
        video_quality="1080",
        cookies_browser="chrome",
    )
    track = TrackInfo(title="https://www.youtube.com/watch?v=abc", direct_url="https://www.youtube.com/watch?v=abc")
    cmd = build_video_yt_dlp_command(track, cfg, "yt-dlp", None)
    assert "--merge-output-format" in cmd
    assert "mkv" in cmd
    assert "bestvideo[height<=1080]+bestaudio/best[height<=1080]/best" in cmd
    assert "--cookies-from-browser" in cmd
    assert "chrome" in cmd


def test_search_result_and_selection_parser() -> None:
    sr = SearchResult(platform="YouTube", title="Veridis Quo", artist="Daft Punk", url="https://youtu.be/xyz")
    ti = sr.to_track_info()
    assert ti.direct_url == "https://youtu.be/xyz"
    assert _parse_selection("1,3-5", 6) == [0, 2, 3, 4]
    assert _parse_selection("all", 3) == [0, 1, 2]


def test_discography_indexer_tracks_mapping(monkeypatch) -> None:
    indexer = DiscographyIndexer()
    sample = {
        "releases": [
            {
                "media": [
                    {
                        "tracks": [
                            {"title": "One More Time", "length": 320000},
                            {"title": "Aerodynamic", "length": 212000},
                        ]
                    }
                ]
            }
        ]
    }
    monkeypatch.setattr(indexer, "_mb_get", lambda client, url, params: sample)
    rel = AlbumRelease(id="rg1", title="Discovery", release_type="Album", year="2001")
    tracks = indexer.fetch_album_tracks("Daft Punk", rel)
    assert [t.title for t in tracks] == ["One More Time", "Aerodynamic"]
    assert tracks[0].album == "Discovery"
    assert tracks[1].track_number == 2


def test_filter_playlist_by_artist_and_genre() -> None:
    tracks = [
        TrackInfo(title="One More Time", artist="Daft Punk", genres=["electronic", "french house"]),
        TrackInfo(title="Blinding Lights", artist="The Weeknd", genres=["pop", "synthwave"]),
        TrackInfo(title="Instant Crush", artist="Daft Punk, Julian Casablancas", genres=["electronic", "indie rock"]),
    ]

    by_artist = filter_tracks_by_artist(tracks, "daft punk")
    assert [t.title for t in by_artist] == ["One More Time", "Instant Crush"]

    by_genre = filter_tracks_by_genre(tracks, "rock, synthwave")
    assert [t.title for t in by_genre] == ["Blinding Lights", "Instant Crush"]

    parser = build_parser()
    args = parser.parse_args(["https://open.spotify.com/playlist/abc", "--filter-artist", "Daft Punk", "--filter-genre", "electronic"])
    assert args.filter_artist == "Daft Punk"
    assert args.filter_genre == "electronic"


def test_ranked_table_lists_more_than_50_items(capsys) -> None:
    items = [(f"Genre_{i}", 100 - i) for i in range(1, 66)]
    _print_ranked_table("Géneros detectados", items, "Género")
    out = capsys.readouterr().out
    assert "Genre_1" in out
    assert "Genre_55" in out
    assert "Genre_65" in out


def test_lossless_hires_flac_and_wav_commands(tmp_path: Path) -> None:
    track = TrackInfo(title="Giorgio by Moroder", artist="Daft Punk")

    flac_cfg = AppConfig(output_dir=str(tmp_path), audio_format="flac", lossless_profile="hires_24_96")
    flac_cmd = build_yt_dlp_command(track, flac_cfg, "yt-dlp", None)
    assert "bestaudio[acodec=flac]/bestaudio[acodec=alac]/bestaudio[acodec=wav]/bestaudio/best" in flac_cmd
    assert "ExtractAudio+ffmpeg:-sample_fmt s32 -bits_per_raw_sample 24 -ar 96000" in flac_cmd

    wav_cfg = AppConfig(output_dir=str(tmp_path), audio_format="wav", lossless_profile="hires_24_192")
    wav_cmd = build_yt_dlp_command(track, wav_cfg, "yt-dlp", None)
    assert "ExtractAudio+ffmpeg:-c:a pcm_s24le -ar 192000" in wav_cmd

    parser = build_parser()
    args = parser.parse_args(["https://example.com/song", "-f", "flac", "--lossless-profile", "hires_24_48"])
    assert args.lossless_profile == "hires_24_48"


def test_prescan_existing_downloads_and_job_log(tmp_path: Path) -> None:
    cfg = AppConfig(output_dir=str(tmp_path), audio_format="mp3", organize_by_artist_album=True)
    t1 = TrackInfo(title="One More Time", artist="Daft Punk", album="Discovery", track_id="t1")
    t2 = TrackInfo(title="Aerodynamic", artist="Daft Punk", album="Discovery", track_id="t2")
    t3 = TrackInfo(title="Digital Love", artist="Daft Punk", album="Discovery", track_id="t3")

    # Simular t1 ya descargada en disco
    existing_dir = tmp_path / "Daft Punk" / "Discovery"
    existing_dir.mkdir(parents=True)
    existing_file = existing_dir / "Daft Punk - One More Time.mp3"
    existing_file.write_bytes(b"fake-mp3-data")

    pending, dups = scan_existing_downloads([t1, t2, t3], cfg)
    assert [t.title for t in pending] == ["Aerodynamic", "Digital Love"]
    assert len(dups) == 1
    assert dups[0][0].title == "One More Time"

    # Crear log de trabajo masivo y simular 1 éxito + 1 fallo
    latest_path = tmp_path / "latest_job.json"
    job = DownloadJobLog.create(
        source_label="Discovery",
        tracks=[t1, t2, t3],
        config=cfg,
        skipped_duplicates=dups,
        logs_dir=tmp_path / "logs",
    )
    t2_file = existing_dir / "Daft Punk - Aerodynamic.mp3"
    t2_file.write_bytes(b"fake-mp3-2")
    job.mark_result(t2, True, t2_file, None)
    job.mark_result(t3, False, None, "Network timeout")
    job.save(latest_path=latest_path)

    reloaded = DownloadJobLog.load_latest(latest_path=latest_path)
    assert reloaded is not None
    counts = reloaded.validate_against_disk()
    assert counts["skipped_duplicate"] == 1
    assert counts["completed"] == 1
    assert counts["failed"] == 1
    assert [t.title for t in reloaded.retryable_tracks()] == ["Digital Love"]

    args = build_parser().parse_args(["--resume", "-y"])
    assert args.resume is True


def test_speed_optimizations_preserve_quality_and_order(tmp_path: Path, monkeypatch) -> None:
    cfg = AppConfig(output_dir=str(tmp_path), audio_format="flac", lossless_profile="hires_24_96", concurrent_downloads=4)
    t1 = TrackInfo(title="Track A", artist="Artist", cover_url="https://example.com/same.jpg")
    t2 = TrackInfo(title="Track B", artist="Artist", cover_url="https://example.com/same.jpg")

    cmd = build_yt_dlp_command(t1, cfg, "yt-dlp", None)
    assert "--concurrent-fragments" in cmd
    assert cmd[cmd.index("--concurrent-fragments") + 1] == "4"
    assert "ExtractAudio+ffmpeg:-sample_fmt s32 -bits_per_raw_sample 24 -ar 96000" in cmd

    # Verificar caché de carátula (solo 1 petición HTTP para la misma URL)
    _COVER_CACHE.clear()
    calls = {"n": 0}

    class _FakeResp:
        status_code = 200
        content = b"jpegbytes"
        headers = {"content-type": "image/jpeg"}

    class _FakeClient:
        def get(self, url: str) -> _FakeResp:
            calls["n"] += 1
            return _FakeResp()

    monkeypatch.setattr("nmpfs.downloader._get_http_client", lambda: _FakeClient())
    b1, _ = _fetch_cover_cached("https://example.com/same.jpg")
    b2, _ = _fetch_cover_cached("https://example.com/same.jpg")
    assert b1 == b"jpegbytes" and b2 == b"jpegbytes"
    assert calls["n"] == 1

    # Verificar cola paralela manteniendo el orden y flag -j
    monkeypatch.setattr(
        "nmpfs.cli.AudioDownloader.download_track",
        lambda self, track, on_progress=None: DownloadResult(track=track, success=True, file_path=tmp_path / f"{track.title}.flac"),
    )
    results = run_download_queue([t1, t2], cfg)
    assert [r.track.title for r in results] == ["Track A", "Track B"]

    j_args = build_parser().parse_args(["https://example.com/pl", "-j", "5"])
    assert j_args.jobs == 5
