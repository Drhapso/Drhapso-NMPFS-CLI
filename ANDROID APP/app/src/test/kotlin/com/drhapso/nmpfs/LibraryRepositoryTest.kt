package com.drhapso.nmpfs

import com.drhapso.nmpfs.core.LibraryRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryRepositoryTest {

    @Test
    fun formatDuration_handlesMinutesHoursAndInvalid() {
        assertEquals("--:--", LibraryRepository.formatDuration(0L))
        assertEquals("0:05", LibraryRepository.formatDuration(5_000L))
        assertEquals("4:36", LibraryRepository.formatDuration(276_000L))
        assertEquals("1:01:01", LibraryRepository.formatDuration(3_661_000L))
    }

    @Test
    fun matchesText_matchesTitleArtistAlbumAndFolder() {
        assertTrue(
            LibraryRepository.matchesText(
                title = "Instant Crush",
                artist = "Daft Punk",
                album = "Random Access Memories",
                displayName = "Daft Punk - Instant Crush.mp3",
                relativePath = "Music/NMPFS/Daft Punk/Random Access Memories/",
                query = "instant",
            )
        )
        assertTrue(
            LibraryRepository.matchesText(
                title = "Instant Crush",
                artist = "Daft Punk",
                album = "Random Access Memories",
                displayName = "Daft Punk - Instant Crush.mp3",
                relativePath = "Music/NMPFS/Daft Punk/Random Access Memories/",
                query = "music/nmpfs",
            )
        )
        assertFalse(
            LibraryRepository.matchesText(
                title = "Instant Crush",
                artist = "Daft Punk",
                album = "Random Access Memories",
                displayName = "Daft Punk - Instant Crush.mp3",
                relativePath = "Music/NMPFS/Daft Punk/Random Access Memories/",
                query = "michael jackson",
            )
        )
    }
}
