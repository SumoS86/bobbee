package app.bobbee.music.playback

import app.bobbee.music.data.Track
import org.junit.Assert.assertEquals
import org.junit.Test

class DeletionTest {
    private fun song(title: String) = Track(
        id = 1, title = title, artist = "Kite", album = "Skies", albumId = 1, albumArtist = "Kite", durationMs = 200_000,
        trackNumber = 1, discNumber = 1, year = 2020, genre = "Pop", path = "/Music/$title.flac", folder = "/Music",
        fileName = "$title.flac", mimeType = "audio/flac", sizeBytes = 1, bitrateKbps = 900, dateAdded = 0, dateModified = 0,
    )

    @Test fun `the question names one song and counts several`() {
        assertEquals("Delete “Noon”?", Deletion.title(listOf(song("Noon"))))
        assertEquals("Delete 12 songs?", Deletion.title(List(12) { song("Song $it") }))
    }

    @Test fun `the question says it's for good, and when another copy will show instead`() {
        assertEquals("The file is deleted from your phone for good.", Deletion.body(1, 0))
        assertEquals("The files are deleted from your phone for good.", Deletion.body(3, 0))
        assertEquals("The file is deleted from your phone for good. Another copy of it is on your phone, and will show in its place.", Deletion.body(1, 1))
        assertEquals("The files are deleted from your phone for good. 2 of them have other copies on your phone, which will show in their place.", Deletion.body(3, 2))
        assertEquals("The files are deleted from your phone for good. One of them has another copy on your phone, which will show in its place.", Deletion.body(3, 1))
    }

    @Test fun `afterwards it says what went, and what's left`() {
        assertEquals("Deleted “Noon”", Deletion.doneText(listOf(song("Noon")), 0))
        assertEquals("Deleted “Noon”. Another copy is still on your phone", Deletion.doneText(listOf(song("Noon")), 1))
        assertEquals("Deleted 2 songs. One has another copy still on your phone", Deletion.doneText(listOf(song("A"), song("B")), 1))
    }
}
