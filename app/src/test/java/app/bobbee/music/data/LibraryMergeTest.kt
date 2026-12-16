package app.bobbee.music.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** What the library keeps of a song when Android's list of media has it anew. */
class LibraryMergeTest {
    private fun song(added: Long, size: Long = 100, modified: Long = 50, title: String = "Greensleeves") = LibraryTrackEntity(
        path = "/music/a.mp3", mediaId = 1, title = title, artist = "Trad.", album = "One", albumId = 1, albumArtist = "Trad.", durationMs = 1000,
        trackNumber = 1, discNumber = 1, year = 1580, genre = "Folk", fileName = "a.mp3", mimeType = "audio/mpeg", sizeBytes = size, bitrateKbps = 128,
        dateAdded = added, dateModified = modified, generation = 3,
    )

    /** Saving a song's tags makes Android take it for one added today (from Android 11 on). */
    @Test fun `a song saved today keeps the date it was added`() {
        val saved = LibraryRepository.merged(song(added = 2000, size = 120, modified = 60, title = "Edited"), song(added = 1000))
        assertEquals(1000, saved.dateAdded)
        assertEquals("Edited", saved.title)
        assertEquals("and once more", 1000, LibraryRepository.merged(song(added = 3000), saved).dateAdded)
        // Where Android knows better, and where it doesn't know.
        assertEquals(500, LibraryRepository.merged(song(added = 500), song(added = 1000)).dateAdded)
        assertEquals(1000, LibraryRepository.merged(song(added = 0), song(added = 1000)).dateAdded)
        assertEquals(1000, LibraryRepository.merged(song(added = 1000), song(added = 0)).dateAdded)
    }

    /** It was gone at a scan in between, so there's no old one. */
    @Test fun `a song that was removed and came back is new`() {
        assertEquals(2000, LibraryRepository.merged(song(added = 2000), null).dateAdded)
    }

    @Test fun `tags already read are kept only for the same file`() {
        val read = song(added = 1000).copy(tagsReadAt = 9, artistsTag = "A\nB")
        assertEquals("A\nB", LibraryRepository.merged(song(added = 2000), read).artistsTag)
        assertEquals(0, LibraryRepository.merged(song(added = 2000, modified = 51), read).tagsReadAt)
        assertEquals(1000, LibraryRepository.merged(song(added = 2000, modified = 51), read).dateAdded)
    }
}
