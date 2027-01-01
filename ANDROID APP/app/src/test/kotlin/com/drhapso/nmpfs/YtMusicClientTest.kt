package com.drhapso.nmpfs

import com.drhapso.nmpfs.core.YtMusicClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YtMusicClientTest {

    @Test
    fun parseYtMusicAlbumBrowseId_parsesBrowseAndPlaylistUrls() {
        assertEquals(
            "MPREb_K8qWMWVqXGi",
            YtMusicClient.parseYtMusicAlbumBrowseId("https://music.youtube.com/browse/MPREb_K8qWMWVqXGi"),
        )
        assertEquals(
            "VLOLAK5uy_kNhM2yaBTOVwrcZJepB1C9P3-n5_Sfy5c",
            YtMusicClient.parseYtMusicAlbumBrowseId(
                "https://music.youtube.com/playlist?list=OLAK5uy_kNhM2yaBTOVwrcZJepB1C9P3-n5_Sfy5c&si=abc"
            ),
        )
        assertNull(YtMusicClient.parseYtMusicAlbumBrowseId("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
    }

    @Test
    fun parseDurationMs_parsesMmSsAndHhMmSs() {
        assertEquals(276_000L, YtMusicClient.parseDurationMs("4:36"))
        assertEquals(3_661_000L, YtMusicClient.parseDurationMs("1:01:01"))
        assertNull(YtMusicClient.parseDurationMs("sin duración"))
    }

    @Test
    fun parseAlbumSubtitle_extractsTypeArtistAndYear() {
        val (type, artist, year) = YtMusicClient.parseAlbumSubtitle("Álbum • Daft Punk • 2013")
        assertEquals("Álbum", type)
        assertEquals("Daft Punk", artist)
        assertEquals("2013", year)

        val (epType, epArtist, epYear) = YtMusicClient.parseAlbumSubtitle("EP • Artist Name • 2024")
        assertEquals("EP", epType)
        assertEquals("Artist Name", epArtist)
        assertEquals("2024", epYear)

        val (singleType, singleArtist, singleYear) = YtMusicClient.parseAlbumSubtitle("Single • Michael Jackson • 1982")
        assertEquals("Single", singleType)
        assertEquals("Michael Jackson", singleArtist)
        assertEquals("1982", singleYear)
    }
}
