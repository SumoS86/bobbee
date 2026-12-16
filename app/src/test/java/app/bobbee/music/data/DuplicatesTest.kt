package app.bobbee.music.data

import org.junit.Assert.assertEquals
import org.junit.Test

class DuplicatesTest {
    private var id = 0L
    private fun track(title: String, artist: String, durationMs: Long, size: Long, path: String = "/m/${++id}.mp3", bitrate: Int = 128) = Track(
        id = id, title = title, artist = artist, album = "A", albumId = id, albumArtist = artist, durationMs = durationMs,
        trackNumber = 0, discNumber = 1, year = 0, genre = "", path = path, folder = path.substringBeforeLast('/'),
        fileName = path.substringAfterLast('/'), mimeType = "audio/mpeg", sizeBytes = size, bitrateKbps = bitrate,
        dateAdded = 0, dateModified = 0,
    )

    @Test fun `featured artists in the title still match`() {
        val (kept, aliases) = Duplicates.merge(
            listOf(track("OH SUSANNA", "AB", 237_000, 2_000_000), track("OH SUSANNA (feat. 2 Fiddlers, Big Tom & Nora Quill)", "AB", 237_400, 3_000_000)),
        )
        assertEquals(1, kept.size)
        assertEquals(1, aliases.size)
    }

    @Test fun `extra artists still match on the first one`() {
        val (kept, _) = Duplicates.merge(
            listOf(track("Badinerie (Remix)", "Bach, Clara Schumann", 206_000, 2_000_000), track("Badinerie (Remix)", "Bach", 206_300, 3_000_000)),
        )
        assertEquals(1, kept.size)
    }

    @Test fun `a remix and the original stay apart`() {
        val (kept, _) = Duplicates.merge(listOf(track("Badinerie (Remix)", "Bach", 206_000, 2_000_000), track("Badinerie", "Bach", 206_000, 2_100_000)))
        assertEquals(2, kept.size)
    }

    @Test fun `different songs with the same size and length stay apart`() {
        val (kept, _) = Duplicates.merge(listOf(track("Monochrome 1", "Ada Vance", 45_000, 1_087_053), track("Monochrome 2", "Ada Vance", 45_000, 1_087_053)))
        assertEquals(2, kept.size)
    }

    @Test fun `the better copy is kept`() {
        val low = track("Song", "Artist", 200_000, 2_000_000, bitrate = 96)
        val high = track("Song", "Artist", 200_500, 4_000_000, bitrate = 320)
        val (kept, aliases) = Duplicates.merge(listOf(low, high))
        assertEquals(high.path, kept.single().path)
        assertEquals(high.path, aliases[low.path]?.path)
    }
}
