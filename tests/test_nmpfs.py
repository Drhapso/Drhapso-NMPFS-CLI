"""Pruebas unitarias para Drhapso Download Center NMPFS."""

from __future__ import annotations

from pathlib import Path

from nmpfs.cli import build_parser
from nmpfs.config import AppConfig, find_binary
from nmpfs.downloader import build_yt_dlp_command, sanitize_filename
from nmpfs.metadata import MetadataResolver, TrackInfo, parse_spotify_target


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
