package app.bobbee.music.data

import org.junit.Assert.assertEquals
import org.junit.Test

class VibeCountTest {
    private fun t(title: String) = Track(
        id = title.hashCode().toLong(), title = title, artist = "A", album = "R", albumId = 1, albumArtist = "A", durationMs = 1,
        trackNumber = 0, discNumber = 1, year = 0, genre = "", path = "/m/$title.m4a", folder = "/m",
        fileName = "$title.m4a", mimeType = "", sizeBytes = 1, bitrateKbps = 0, dateAdded = 0, dateModified = 0,
    )

    private fun tag(track: String, vibe: String, added: Long = 0) = VibeEntity("/m/$track.m4a", vibe, added)

    private val a = t("a")
    private val b = t("b")
    private val c = t("c")

    /** A song deleted from the phone leaves the library; its tag is kept but no longer counted, as the page doesn't list it. */
    @Test fun songsNoLongerInTheLibraryAreNotCounted() {
        val rows = listOf(tag("a", "gym"), tag("b", "gym"), tag("c", "gym"))
        assertEquals(listOf(VibeCount("gym", 3)), countVibes(vibeTracks(rows, Library(tracks = listOf(a, b, c)))))
        val after = vibeTracks(rows, Library(tracks = listOf(a)))
        assertEquals(listOf(a), after["gym"])
        assertEquals(listOf(VibeCount("gym", 1)), countVibes(after))
        // Back again: counted again.
        assertEquals(listOf(VibeCount("gym", 3)), countVibes(vibeTracks(rows, Library(tracks = listOf(a, b, c)))))
    }

    /** A vibe whose songs are all gone has nothing on its page, so it isn't shown. */
    @Test fun aVibeWithNoSongsLeftIsNotShown() {
        val rows = listOf(tag("a", "happy"), tag("gone", "sad"))
        assertEquals(listOf(VibeCount("happy", 1)), countVibes(vibeTracks(rows, Library(tracks = listOf(a)))))
    }

    /** Most used first, then by name; each vibe's songs in the order they were tagged. */
    @Test fun orderIsKept() {
        val rows = listOf(tag("c", "x", 1), tag("a", "x", 2), tag("b", "y", 3), tag("a", "z", 4), tag("b", "z", 5))
        val byVibe = vibeTracks(rows, Library(tracks = listOf(a, b, c)))
        assertEquals(listOf(c, a), byVibe["x"])
        assertEquals(listOf("x", "z", "y"), countVibes(byVibe).map { it.vibe })
    }

    /** Two copies of a song tagged alike show as one track on the page, so they count once. */
    @Test fun twoCopiesOfASongCountOnce() {
        val copy = "/m/other/a.m4a"
        val rows = listOf(tag("a", "gym"), VibeEntity(copy, "gym", 1))
        val byVibe = vibeTracks(rows, Library(tracks = listOf(a), aliases = mapOf(copy to a)))
        assertEquals(listOf(a), byVibe["gym"])
        assertEquals(listOf(VibeCount("gym", 1)), countVibes(byVibe))
    }
}
