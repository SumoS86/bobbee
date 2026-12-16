package app.bobbee.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class PlaylistCountTest {
    private fun t(title: String) = Track(
        id = title.hashCode().toLong(), title = title, artist = "A", album = "R", albumId = 1, albumArtist = "A", durationMs = 1,
        trackNumber = 0, discNumber = 1, year = 0, genre = "", path = "/m/$title.m4a", folder = "/m",
        fileName = "$title.m4a", mimeType = "", sizeBytes = 1, bitrateKbps = 0, dateAdded = 0, dateModified = 0,
    )

    private var nextId = 1L
    private fun item(playlist: Long, path: String) = PlaylistItemEntity(id = nextId++, playlistId = playlist, path = path, position = nextId.toInt())

    private val a = t("a")
    private val b = t("b")
    private val c = t("c")

    /** A song deleted from the phone leaves the library; its playlist row stays but isn't counted, as the page doesn't list it. */
    @Test fun songsNoLongerInTheLibraryAreNotCounted() {
        val gym = PlaylistWithCount(1, "gym", 0, count = 3)
        val items = listOf(item(1, a.path), item(1, b.path), item(1, c.path))
        val before = withLiveCounts(listOf(gym), items, Library(tracks = listOf(a, b, c)))
        assertEquals(3, before.single().count)
        val after = withLiveCounts(listOf(gym), items, Library(tracks = listOf(a)))
        assertEquals(1, after.single().count)
    }

    /** The file coming back (or being relinked to that path) counts it again, since the row was kept. */
    @Test fun aSongThatComesBackIsCountedAgain() {
        val p = PlaylistWithCount(1, "p", 0, count = 2)
        val items = listOf(item(1, a.path), item(1, b.path))
        assertEquals(1, withLiveCounts(listOf(p), items, Library(tracks = listOf(a))).single().count)
        assertEquals(2, withLiveCounts(listOf(p), items, Library(tracks = listOf(a, b))).single().count)
    }

    /** Added twice, a song is listed twice on the page, so it's counted twice. */
    @Test fun aSongAddedTwiceCountsTwice() {
        val p = PlaylistWithCount(1, "p", 0, count = 2)
        val items = listOf(item(1, a.path), item(1, a.path))
        assertEquals(2, withLiveCounts(listOf(p), items, Library(tracks = listOf(a))).single().count)
    }

    /** A row under a hidden duplicate copy's path shows as the kept copy, so it's counted. */
    @Test fun aDuplicateCopysPathIsCounted() {
        val copy = "/m/other/a.m4a"
        val p = PlaylistWithCount(1, "p", 0, count = 1)
        assertEquals(1, withLiveCounts(listOf(p), listOf(item(1, copy)), Library(tracks = listOf(a), aliases = mapOf(copy to a))).single().count)
    }

    /** Each playlist counts only its own rows; one with none left shows 0, and a right count is passed on as it was. */
    @Test fun eachPlaylistIsCountedOnItsOwn() {
        val one = PlaylistWithCount(1, "one", 0, count = 2)
        val two = PlaylistWithCount(2, "two", 0, count = 1)
        val empty = PlaylistWithCount(3, "empty", 0, count = 0)
        val items = listOf(item(1, a.path), item(1, b.path), item(2, "/m/gone.m4a"))
        val out = withLiveCounts(listOf(one, two, empty), items, Library(tracks = listOf(a, b)))
        assertEquals(listOf(2, 0, 0), out.map { it.count })
        assertSame(one, out[0])
    }
}
