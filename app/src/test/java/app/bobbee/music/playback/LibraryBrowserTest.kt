package app.bobbee.music.playback

import app.bobbee.music.data.Album
import app.bobbee.music.data.Artist
import app.bobbee.music.data.Library
import app.bobbee.music.data.Mix
import app.bobbee.music.data.PlaylistWithCount
import app.bobbee.music.data.SmartPlaylist
import app.bobbee.music.data.Track
import app.bobbee.music.data.VibeCount
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryBrowserTest {
    private var nextId = 0L
    private fun track(title: String, artist: String, album: String, albumId: Long, n: Int, path: String = "/Music/$artist/$album/$n $title.flac") = Track(
        id = ++nextId, title = title, artist = artist, album = album, albumId = albumId, albumArtist = artist, durationMs = 200_000,
        trackNumber = n, discNumber = 1, year = 2020, genre = "Pop", path = path, folder = path.substringBeforeLast('/'),
        fileName = path.substringAfterLast('/'), mimeType = "audio/flac", sizeBytes = 1, bitrateKbps = 900,
        dateAdded = 0, dateModified = 0,
    )

    private val a1 = track("Morning", "Kite", "Skies", 1, 1)
    private val a2 = track("Noon", "Kite", "Skies", 1, 2)
    private val a3 = track("Night/Day", "Kite", "Skies", 1, 3) // a slash in the title and the path
    private val b1 = track("Harbour", "Wren & Co", "Coast", 2, 1)
    private val b2 = track("Tide", "Wren & Co", "Coast", 2, 2)
    private val all = listOf(a1, a2, a3, b1, b2)
    private val lib = Library(
        tracks = all,
        albums = listOf(Album(1, "Skies", "Kite", 2020, listOf(a1, a2, a3)), Album(2, "Coast", "Wren & Co", 2020, listOf(b1, b2))),
        artists = listOf(
            Artist("Kite", listOf(a1, a2, a3), emptyList()),
            Artist("Wren & Co", listOf(b1, b2), emptyList()),
        ),
    )

    private val source = object : BrowseSource {
        override suspend fun library() = lib
        override suspend fun recent() = listOf(b2, a1)
        override suspend fun liked() = listOf(a2)
        override suspend fun mixes() = listOf(Mix("repeat", "On repeat", "Your last 30 days", listOf(a3, b1)))
        override suspend fun playlists() = listOf(PlaylistWithCount(7, "Road trip", 0, 2))
        override suspend fun playlistTracks(id: Long) = if (id == 7L) listOf(b1, a1) else emptyList()
        override suspend fun smartPlaylists() = listOf(SmartPlaylist(id = 3, name = "Long ones"))
        override suspend fun smartTracks(id: Long) = if (id == 3L) listOf(a1, b2) else emptyList()
        override suspend fun vibes() = listOf(VibeCount("late night", 1))
        override suspend fun vibeTracks(name: String) = if (name == "late night") listOf(a3) else emptyList()
        override fun plays(track: Track) = 0
    }
    private val browser = LibraryBrowser(source)

    @Test fun `the root has four folders, as Android Auto shows at most four tabs`() = runBlocking {
        val root = browser.children(LibraryBrowser.ROOT)!!
        assertEquals(listOf("home", "playlists", "albums", "artists"), root.map { it.id })
        assertTrue(root.all { it.browsable && !it.playable })
    }

    @Test fun `home has shuffle all, liked, recently played and the mixes`() = runBlocking {
        val home = browser.children(LibraryBrowser.HOME)!!
        assertEquals(listOf("Shuffle all", "Shuffle albums", "Favourites", "Recently played", "On repeat"), home.map { it.title })
        assertTrue(home.first().playable)
        assertEquals("5 songs", home.first().subtitle)
    }

    @Test fun `playlists list your playlists, smart playlists and vibes`() = runBlocking {
        val lists = browser.children(LibraryBrowser.PLAYLISTS)!!
        assertEquals(listOf("Road trip", "Long ones", "#late night"), lists.map { it.title })
        assertEquals(b1, lists[0].art)
    }

    @Test fun `a song plays with the rest of the list it was picked from`() = runBlocking {
        val album = browser.children(LibraryBrowser.ALBUMS)!!.first { it.title == "Skies" }
        val songs = browser.children(album.id)!!
        assertEquals(listOf("Morning", "Noon", "Night/Day"), songs.map { it.title })
        val play = browser.play(songs[2].id)!!
        assertEquals(listOf(a1, a2, a3), play.tracks)
        assertEquals(2, play.index)
    }

    @Test fun `names with slashes and ampersands survive the round trip`() = runBlocking {
        val artist = browser.children(LibraryBrowser.ARTISTS)!!.first { it.title == "Wren & Co" }
        assertTrue('/' !in artist.id.substringAfter('/'))
        val songs = browser.children(artist.id)!!
        assertEquals(listOf(b1, b2), songs.map { it.track })
        val night = browser.children(LibraryBrowser.ALBUMS)!!.first().let { browser.children(it.id)!! }.last()
        assertEquals(a3, browser.item(night.id)!!.track)
        assertEquals(LibraryBrowser.id("vibe", "late night"), browser.children(LibraryBrowser.PLAYLISTS)!!.last().id)
        assertEquals(listOf(a3), browser.children(LibraryBrowser.id("vibe", "late night"))!!.map { it.track })
    }

    @Test fun `a song from a list that changed since still plays`() = runBlocking {
        val gone = LibraryBrowser.id("playlist", "99") // no such playlist any more
        val id = "song/${java.net.URLEncoder.encode(gone, "UTF-8")}/${java.net.URLEncoder.encode(b2.path, "UTF-8")}"
        assertEquals(BrowsePlay(listOf(b2)), browser.play(id))
    }

    @Test fun `shuffle albums keeps each album in order`() = runBlocking {
        val play = browser.play(LibraryBrowser.SHUFFLE_ALBUMS)!!.tracks
        assertEquals(5, play.size)
        assertTrue(play == listOf(a1, a2, a3, b1, b2) || play == listOf(b1, b2, a1, a2, a3))
    }

    @Test fun `shuffle all plays every song`() = runBlocking {
        val play = browser.play(LibraryBrowser.SHUFFLE)!!
        assertEquals(all.toSet(), play.tracks.toSet())
        assertEquals(0, play.index)
    }

    @Test fun `shuffle all leaves hidden songs out`() = runBlocking {
        val hiding = LibraryBrowser(object : BrowseSource by source {
            override fun hides(track: Track) = track.artist == "Kite"
        })
        assertEquals(setOf(b1, b2), hiding.play(LibraryBrowser.SHUFFLE)!!.tracks.toSet())
    }

    @Test fun `search results play as a list`() = runBlocking {
        val results = browser.search("tide")
        assertEquals(listOf(b2), results.map { it.track })
        assertEquals(BrowsePlay(listOf(b2), 0), browser.play(results.first().id))
    }

    @Test fun `voice plays a named playlist, artist or album, else matching songs`() = runBlocking {
        assertEquals(listOf(b1, a1), browser.voice("road trip")!!.tracks)
        assertEquals(setOf(b1, b2), browser.voice("Wren & Co")!!.tracks.toSet())
        assertEquals(listOf(a1, a2, a3), browser.voice("skies")!!.tracks)
        assertEquals(listOf(a2), browser.voice("noon")!!.tracks)
        assertEquals(all.toSet(), browser.voice("")!!.tracks.toSet())
        assertNull(browser.voice("zzzz qqqq"))
    }

    @Test fun `unknown ids give nothing`() = runBlocking {
        assertNull(browser.children("nope/1"))
        assertNull(browser.item("album/12345"))
        assertNull(browser.play("song/garbage"))
        assertNotNull(browser.item(LibraryBrowser.ROOT))
    }

    @Test fun `an empty library is waited for once, not again for every playlist and vibe`() = runBlocking {
        val library = MutableStateFlow(Library())
        val wait = LibraryWait(library, waitMs = 100)
        assertTrue(wait.get().isEmpty)
        // It stays empty (no permission, every song deleted): each later ask takes what's there at once.
        withTimeout(50) { repeat(20) { assertTrue(wait.get().isEmpty) } }
        library.value = lib
        assertSame(lib, wait.get())
    }

    @Test fun `a library that loads while a car waits is what it gets`() = runBlocking {
        val library = MutableStateFlow(Library())
        val wait = LibraryWait(library, waitMs = 5_000)
        launch { delay(30); library.value = lib }
        assertSame(lib, withTimeout(2_000) { wait.get() })
    }

    @Test fun `a library seen with songs is never waited for, even once it's emptied`() = runBlocking {
        val library = MutableStateFlow(lib)
        val wait = LibraryWait(library, waitMs = 5_000)
        assertSame(lib, wait.get())
        library.value = Library()
        assertTrue(withTimeout(50) { wait.get() }.isEmpty)
    }
}
