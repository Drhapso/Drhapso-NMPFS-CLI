package com.drhapso.nmpfs

import com.drhapso.nmpfs.core.MetadataResolver
import com.drhapso.nmpfs.data.FormatDefaults
import com.drhapso.nmpfs.data.TrackInfo
import com.drhapso.nmpfs.data.isSystemicError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NmpfsCoreTest {

    @Test
    fun formatValidationAndAliases() {
        assertEquals("vorbis", FormatDefaults.resolveYtDlpAudioFormat("ogg"))
        assertTrue(FormatDefaults.isValidAudioFormat("ogg"))
        assertTrue(FormatDefaults.isValidAudioFormat("flac"))
        assertFalse(FormatDefaults.isValidAudioFormat("xyz"))
        assertTrue(FormatDefaults.isValidAudioQuality("0"))
        assertTrue(FormatDefaults.isValidAudioQuality("320K"))
        assertFalse(FormatDefaults.isValidAudioQuality("max"))
        assertTrue(FormatDefaults.isValidVideoFormat("mkv"))
        assertFalse(FormatDefaults.isValidVideoFormat("wmv"))
    }

    @Test
    fun spotifyParsingAndPkce() {
        assertEquals(
            "playlist" to "37i9dQZF1DXcBWIGoYBM5M",
            MetadataResolver.parseSpotifyTarget("https://open.spotify.com/intl-es/playlist/37i9dQZF1DXcBWIGoYBM5M?si=1"),
        )
        assertEquals(
            "album" to "1ATL5GLyefJaxhQzSPVrLX",
            MetadataResolver.parseSpotifyTarget("spotify:album:1ATL5GLyefJaxhQzSPVrLX"),
        )
        assertNull(MetadataResolver.parseSpotifyTarget("Daft Punk - Instant Crush"))

        val (url, verifier) = MetadataResolver.buildPkceAuth("my_cid")
        assertTrue(url.contains("accounts.spotify.com/authorize"))
        assertTrue(url.contains("nmpfs%3A%2F%2Fcallback"))
        assertTrue(verifier.length >= 43)
    }

    @Test
    fun systemicErrorAndTrackHelpers() {
        assertTrue(isSystemicError("ERROR: Sign in to confirm you're not a bot"))
        assertTrue(isSystemicError("ERROR: Requested format is not available"))
        assertFalse(isSystemicError("ERROR: Video unavailable in your country"))

        val t = TrackInfo(title = "Baby Be Mine", artist = "Michael Jackson")
        assertEquals("ytsearch1:Michael Jackson - Baby Be Mine audio", t.searchQuery)
        assertEquals("Michael Jackson - Baby Be Mine", t.displayName)
    }

    @Test
    fun playlistArtistAndGenreFiltering() {
        val state = com.drhapso.nmpfs.ui.HomeUiState(
            previewTracks = listOf(
                TrackInfo(title = "One More Time", artist = "Daft Punk", genres = listOf("electronic", "french house")),
                TrackInfo(title = "Hysteria", artist = "Muse", genres = listOf("alternative rock")),
                TrackInfo(title = "Starlight", artist = "Muse", genres = listOf("rock")),
            ),
            artistFilter = "muse",
        )
        assertEquals(listOf("Hysteria", "Starlight"), state.filteredPreviewTracks.map { it.title })

        val genreState = state.copy(artistFilter = "", genreFilter = "house")
        assertEquals(listOf("One More Time"), genreState.filteredPreviewTracks.map { it.title })
    }
}
