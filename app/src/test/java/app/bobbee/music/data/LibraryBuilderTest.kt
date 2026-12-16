package app.bobbee.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NameSplitterTest {
    private val seps = NameSplitter.DEFAULT_ARTIST_SEPARATORS
    private val keep = NameSplitter.DEFAULT_ARTIST_EXCEPTIONS

    @Test fun `combined artists split`() {
        assertEquals(listOf("Bach", "Clara Schumann"), NameSplitter.split("Bach, Clara Schumann", seps, keep))
        assertEquals(listOf("AB", "2 Fiddlers", "Big Tom"), NameSplitter.split("AB feat. 2 Fiddlers & Big Tom", seps, keep))
        assertEquals(listOf("Clara Schumann", "Franz Liszt"), NameSplitter.split("Clara Schumann x Franz Liszt", seps, keep))
    }

    @Test fun `names containing a separator stay whole`() {
        assertEquals(listOf("Tyler, The Creator", "Clara Schumann"), NameSplitter.split("Tyler, The Creator & Clara Schumann", seps, keep))
        assertEquals(listOf("Simon & Garfunkel"), NameSplitter.split("simon & garfunkel", seps, keep).map { if (it.equals("simon & garfunkel", true)) "Simon & Garfunkel" else it })
    }

    @Test fun `words only split between whole words`() {
        assertEquals(listOf("Xx Meridian"), NameSplitter.split("Xx Meridian", seps, keep))
        assertEquals(listOf("Maxx"), NameSplitter.split("Maxx", seps, keep))
    }

    @Test fun `genres split`() {
        assertEquals(listOf("Rock", "Pop"), NameSplitter.split("Rock; Pop", NameSplitter.DEFAULT_GENRE_SEPARATORS, NameSplitter.DEFAULT_GENRE_EXCEPTIONS))
        assertEquals(listOf("R&B", "Soul"), NameSplitter.split("R&B/Soul", NameSplitter.DEFAULT_GENRE_SEPARATORS, NameSplitter.DEFAULT_GENRE_EXCEPTIONS))
    }
}

class LibraryBuilderTest {
    private var id = 0L
    private fun t(title: String, artist: String, album: String, albumId: Long, folder: String, albumArtist: String = artist, genre: String = "", ms: Long = 200_000) = Track(
        id = ++id, title = title, artist = artist, album = album, albumId = albumId, albumArtist = albumArtist, durationMs = ms,
        trackNumber = id.toInt(), discNumber = 1, year = 2020, genre = genre, path = "$folder/${id}_$title.mp3", folder = folder,
        fileName = "${id}_$title.mp3", mimeType = "audio/mpeg", sizeBytes = 1_000_000 + id * 7919, bitrateKbps = 320, dateAdded = id, dateModified = id,
    )

    @Test fun `the same album in two folders becomes one, compilations stay together`() {
        val raw = listOf(
            t("One", "Band", "Record", 1, "/m/Music/Band"), t("Two", "Band", "Record", 1, "/m/Music/Band"),
            t("Three", "Band", "Record", 2, "/m/Download"),
            t("Hit A", "Singer A", "Now Hits", 3, "/m/Music/Hits", albumArtist = "Various Artists"),
            t("Hit B", "Singer B", "Now Hits", 3, "/m/Music/Hits", albumArtist = "Various Artists"),
        )
        val lib = LibraryBuilder.build(raw, LibraryOptions()).library
        assertEquals(2, lib.albums.size)
        val record = lib.albums.first { it.title == "Record" }
        assertEquals(3, record.tracks.size)
        // Either folder's album id finds the merged album.
        assertEquals(record, lib.albumById[1])
        assertEquals(record, lib.albumById[2])
        assertEquals(2, lib.albums.first { it.title == "Now Hits" }.tracks.size)
    }

    private val clara = "Clara Schumann"
    private val nellie = "Nellie Melba"

    @Test fun `a song shows every artist its file has, whichever one Android's media index kept`() {
        fun shown(index: String, vararg artists: String) = LibraryBuilder.credits(index, artists.toList())
        assertEquals("Clara Schumann, Nellie Melba", shown(clara, clara, nellie))
        assertEquals("Clara Schumann, Nellie Melba", shown(nellie, clara, nellie))
        assertEquals("Clara Schumann, Nellie Melba", shown("Unknown artist", clara, nellie))
        // Already there, however it's written.
        assertEquals("clara schumann & Nellie Melba", shown("clara schumann & Nellie Melba", clara, nellie))
        assertEquals("Robert feat. Clara Schumann", shown("Robert feat. Clara Schumann", "Robert feat. Clara Schumann", clara))
        assertEquals("Robert feat. Clara Schumann", shown(clara, "Robert feat. Clara Schumann", clara))
        // Part of a longer name isn't the name.
        assertEquals("Anna, Ann", shown("Anna", "Anna", "Ann"))
        assertEquals(clara, shown(clara, clara))
        assertEquals("", shown(""))
    }

    @Test fun `searching for a song's second artist or genre finds the song`() {
        val duet = t("Flower Duet", clara, "Duets", 1, "/m/a", genre = "Opera").copy(artists = listOf(clara, nellie), genres = listOf("Opera", "Lieder"))
        val lib = LibraryBuilder.build(listOf(duet, t("Solo", clara, "Solo", 2, "/m/b", genre = "Waltz")), LibraryOptions()).library
        assertEquals("Clara Schumann, Nellie Melba", lib.byPath[duet.path]!!.artist)
        assertEquals(listOf(clara, nellie), lib.byPath[duet.path]!!.artists)
        // In folders too.
        assertEquals("Clara Schumann, Nellie Melba", lib.folders.getValue("/m/a").single().artist)
        assertEquals(listOf("Flower Duet"), lib.search.tracks("melba").map { it.title })
        assertEquals(listOf("Flower Duet"), lib.search.tracks("lieder").map { it.title })
        assertEquals(listOf("Solo"), lib.search.tracks("waltz").map { it.title })
        // Tapping the line opens the first of them; each has a page of their own.
        assertEquals(clara, lib.findArtist("Clara Schumann, Nellie Melba")!!.name)
        assertEquals(1, lib.findArtist(nellie)!!.tracks.size)
        // Mixes by genre go by this, so it stays as it was.
        assertEquals("Opera", lib.byPath[duet.path]!!.genre)
    }

    /** Listens, favourites and playlists go by the file's path, and a copy's by the path of the one shown for it. */
    @Test fun `showing every artist doesn't change which songs count as copies of each other`() {
        fun duet(index: String, album: Long, both: Boolean) = t("Flower Duet", index, "Duets", album, "/m/$album").let { if (both) it.copy(artists = listOf(clara, nellie)) else it }
        val pairs = listOf(clara to clara, clara to nellie, "Clara Schumann & Nellie Melba" to clara, "Clara Schumann & Nellie Melba" to nellie)
        for ((one, other) in pairs) {
            val before = listOf(duet(one, 1, false), duet(other, 2, false))
            val now = before.map { it.copy(artists = listOf(clara, nellie)) }
            val (was, isNow) = listOf(before, now).map { LibraryBuilder.build(it, LibraryOptions()).library }
            assertEquals("$one / $other", was.tracks.map { it.path }, isNow.tracks.map { it.path })
            assertEquals("$one / $other", was.aliases.mapValues { it.value.path }, isNow.aliases.mapValues { it.value.path })
        }
    }

    @Test fun `combined artists appear under each artist, and the combined name still finds them`() {
        val raw = listOf(t("Badinerie", "Bach, Clara Schumann", "Badinerie", 1, "/m/a"), t("Solo", "Bach", "Solo", 2, "/m/b"))
        val lib = LibraryBuilder.build(raw, LibraryOptions()).library
        assertEquals(setOf("Bach", "Clara Schumann"), lib.artists.map { it.name }.toSet())
        assertEquals(2, lib.artistByName.getValue("Bach").tracks.size)
        assertEquals(1, lib.artistByName.getValue("Clara Schumann").tracks.size)
        assertEquals("Bach", lib.findArtist("Bach, Clara Schumann")?.name)
    }

    @Test fun `genres are split and grouped ignoring case`() {
        val raw = listOf(t("a", "x", "A", 1, "/m", genre = "Rock; Pop"), t("b", "y", "B", 2, "/m", genre = "rock"))
        val lib = LibraryBuilder.build(raw, LibraryOptions()).library
        assertEquals(2, lib.genres.size)
        assertEquals(2, lib.genres.first { it.name.equals("rock", true) }.tracks.size)
    }

    @Test fun `short files and excluded folders are left out but counted`() {
        val raw = listOf(t("song", "x", "A", 1, "/m/Music"), t("memo", "x", "B", 2, "/m/Recordings"), t("ding", "x", "C", 3, "/m/Music", ms = 3_000))
        val built = LibraryBuilder.build(raw, LibraryOptions(excludedFolders = listOf("/m/Recordings")))
        assertEquals(listOf("song"), built.library.tracks.map { it.title })
        assertEquals(1, built.skippedShort)
        assertEquals(setOf("/m/Music", "/m/Recordings"), built.scannedFolders.keys)
    }
}

class SearchTest {
    private var id = 0L
    private fun t(title: String, artist: String, album: String = "", genre: String = "") = Track(
        id = ++id, title = title, artist = artist, album = album, albumId = id, albumArtist = artist, durationMs = 1, trackNumber = 0,
        discNumber = 1, year = 0, genre = genre, path = "/m/$id.mp3", folder = "/m", fileName = "$id.mp3", mimeType = "", sizeBytes = 0,
        bitrateKbps = 0, dateAdded = 0, dateModified = 0,
    )

    @Test fun `accents and punctuation are ignored`() {
        assertEquals("faure pavane", SearchText.normalize("Fauré — Pavane!"))
    }

    @Test fun `title matches beat artist matches, exact beats prefix beats contains`() {
        val idx = SearchIndex(listOf(t("Love Song", "Someone"), t("Other", "Love"), t("Lovely", "x"), t("Glove", "y"), t("Love", "z")))
        val r = idx.tracks("love").map { it.title }
        assertEquals("Love", r.first())
        assertTrue(r.indexOf("Love Song") < r.indexOf("Glove"))
        assertTrue(r.indexOf("Lovely") < r.indexOf("Glove"))
    }

    @Test fun `one typo still finds it, and every word must match`() {
        val idx = SearchIndex(listOf(t("Hungarian Rhapsody", "Liszt"), t("Faust Symphony", "Liszt")))
        assertEquals(listOf("Hungarian Rhapsody"), idx.tracks("rapsody").map { it.title })
        assertEquals(listOf("Faust Symphony"), idx.tracks("liszt faust").map { it.title })
        assertNotNull(idx.tracks("liszt").firstOrNull())
        assertTrue(idx.tracks("liszt zebra").isEmpty())
    }

    @Test fun `ties go to the most played`() {
        val a = t("Same", "x")
        val b = t("Same", "y")
        assertEquals(listOf(b, a), SearchIndex(listOf(a, b)).tracks("same", plays = { if (it == b) 9 else 1 }))
    }
}
