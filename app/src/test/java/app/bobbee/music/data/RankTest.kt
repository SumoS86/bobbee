package app.bobbee.music.data

import org.junit.Assert.assertEquals
import org.junit.Test

class RankTest {
    private fun t(title: String) = Track(
        id = title.hashCode().toLong(), title = title, artist = "A", album = "R", albumId = 1, albumArtist = "A", durationMs = 1,
        trackNumber = 0, discNumber = 1, year = 0, genre = "", path = "/m/$title.m4a", folder = "/m",
        fileName = "$title.m4a", mimeType = "", sizeBytes = 1, bitrateKbps = 0, dateAdded = 0, dateModified = 0,
    )

    /** Two copies of a song resolve to the same track: it's listed once, with both copies' listens. */
    @Test fun duplicateCopiesAreListedOnceWithTheirListensAdded() {
        val song = t("song")
        val other = t("other")
        val ranked = rank(listOf(other to 5, song to 3, song to 4))
        assertEquals(listOf(song.path, other.path), ranked.map { it.track.path })
        assertEquals(listOf(7, 5), ranked.map { it.count })
    }
}
