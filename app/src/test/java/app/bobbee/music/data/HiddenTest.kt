package app.bobbee.music.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HiddenTest {
    private fun t(path: String, artist: String, artists: List<String> = listOf(artist)) = Track(
        id = 1, title = path, artist = artist, album = "", albumId = 1, albumArtist = artist, durationMs = 100_000, trackNumber = 1,
        discNumber = 1, year = 0, genre = "", path = path, folder = "/m", fileName = path, mimeType = "audio/flac", sizeBytes = 1,
        bitrateKbps = 0, dateAdded = 0, dateModified = 0, artists = artists,
    )

    private val a = t("/m/a", "Kite")
    private val b = t("/m/b", "Kite, Wren", listOf("Kite", "Wren"))
    private val c = t("/m/c", "Owl")

    @Test fun `a hidden song, or any of a song's artists, hides it`() {
        val h = HiddenSet(songs = setOf("/m/c"), artists = setOf("wren"))
        assertFalse(h.hides(a))
        assertTrue(h.hides(b))
        assertTrue(h.hides(c))
        assertEquals(listOf(a), h.filter(listOf(a, b, c)))
    }

    @Test fun `filtering never leaves nothing to play`() {
        val h = HiddenSet(artists = setOf("kite", "owl"))
        assertEquals(listOf(a, b, c), h.filter(listOf(a, b, c)))
        assertEquals(listOf(a), HiddenSet().filter(listOf(a)))
    }

    @Test fun `hidden songs and artists survive a backup`() {
        val d = KeptData(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), null,
            hidden = listOf(HiddenEntity(HiddenEntity.SONG, "/m/a", 5), HiddenEntity(HiddenEntity.ARTIST, "kite", 6)))
        val back = BackupJson.read(JSONObject(BackupJson.write(d, 0).toString()))
        assertEquals(d.hidden, back.hidden)
    }
}
