package app.bobbee.music.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeepingTest {
    private var id = 0L
    private fun t(path: String) = Track(
        id = ++id, title = path.substringAfterLast('/'), artist = "a", album = "b", albumId = id, albumArtist = "a", durationMs = 100_000,
        trackNumber = 0, discNumber = 1, year = 0, genre = "", path = path, folder = path.substringBeforeLast('/'),
        fileName = path.substringAfterLast('/'), mimeType = "", sizeBytes = 1, bitrateKbps = 0, dateAdded = 0, dateModified = 0,
    )
    private fun lib(vararg paths: String): Library {
        val tracks = paths.map(::t)
        return Library(tracks, folders = tracks.groupBy { it.folder })
    }

    @Test fun `backup round trip keeps everything`() {
        val d = KeptData(
            listens = listOf(ListenEntity(path = "/m/a.mp3", timestamp = 5)),
            meta = listOf(TrackMetaEntity("/m/a.mp3", liked = true, rating = 4, lyricsOffsetMs = 250)),
            playlists = listOf(PlaylistEntity(name = "Road", created = 9) to listOf("/m/a.mp3", "/m/b.mp3")),
            vibes = listOf(VibeEntity("/m/a.mp3", "happy", 3)),
            savedQueues = listOf(SavedQueueEntity(name = "Q", created = 1, paths = "/m/a.mp3\n/m/b.mp3", index = 1)),
            ownLyrics = listOf(LyricsCacheEntity("/m/a.mp3", "plain", "la la", "Your lyrics", 7, pinned = true)),
            settings = JSONObject().put("theme_mode", JSONObject().put("t", "s").put("v", "Dark")),
            smartPlaylists = listOf(SmartPlaylistEntity(name = "Fresh", created = 4, rules = SmartStarters.all.first().toJson())),
        )
        val back = BackupJson.read(JSONObject(BackupJson.write(d, 100).toString()))
        val smart = back.smartPlaylists.single()
        assertEquals("Fresh" to 4L, smart.name to smart.created)
        assertEquals(SmartStarters.all.first().rules, SmartPlaylist.fromJson(0, smart.name, smart.rules).rules)
        assertEquals(d.listens.map { it.path to it.timestamp }, back.listens.map { it.path to it.timestamp })
        assertEquals(d.meta, back.meta)
        assertEquals(d.playlists.map { it.first.name to it.second }, back.playlists.map { it.first.name to it.second })
        assertEquals(d.vibes, back.vibes)
        assertEquals("/m/a.mp3\n/m/b.mp3", back.savedQueues.single().paths)
        assertEquals("la la", back.ownLyrics.single().text)
        assertEquals("Dark", back.settings!!.getJSONObject("theme_mode").getString("v"))
        // Nothing of the old YouTube page is written.
        val json = BackupJson.write(d, 100)
        assertTrue(listOf("youtubeSongs", "youtubePlays", "youtubePlaylists").none(json::has))
    }

    @Test fun `a restore leaves out the old YouTube page's songs, lists and settings, and keeps the rest`() {
        val old = JSONObject(
            """
            {"app":"Bobbee","format":1,"exportedAt":1,
             "listens":[["/m/a.mp3",5],["yt:abc",6]],
             "meta":[{"path":"/m/a.mp3","liked":true},{"path":"yt:abc","liked":true}],
             "playlists":[{"name":"Road","created":9,"paths":["/m/a.mp3","yt:abc","/m/b.mp3"]}],
             "vibes":[["/m/a.mp3","calm",1],["yt:abc","calm",2]],
             "savedQueues":[{"name":"Q","created":1,"paths":["yt:x","/m/a.mp3","yt:abc","/m/b.mp3"],"index":2},
                            {"name":"Only online","created":2,"paths":["yt:x"],"index":0}],
             "lyrics":[{"path":"yt:abc","kind":"plain","text":"la","source":"Yours","fetchedAt":1}],
             "hidden":[["song","yt:abc",1],["song","/m/c.mp3",2],["artist","Someone",3]],
             "youtubeSongs":[{"path":"yt:abc","title":"Online","artist":"A","durationMs":1000,"savedAt":5}],
             "youtubePlays":[["yt:abc",6]],
             "youtubePlaylists":[{"name":"Mix tape","created":13,"paths":["yt:abc"]}],
             "settings":{"theme_mode":{"t":"s","v":"Dark"},"page_youtube":{"t":"b","v":true},"youtube_quality":{"t":"s","v":"Best"},
                         "youtube_count_plays":{"t":"b","v":true},"youtube_history":{"t":"b","v":true},
                         "youtube_notice_seen":{"t":"b","v":true},"history_sources":{"t":"s","v":"Both"}}}
            """,
        )
        val d = BackupJson.read(old)
        assertEquals(listOf("/m/a.mp3"), d.listens.map { it.path })
        assertEquals(listOf("/m/a.mp3"), d.meta.map { it.path })
        assertEquals("Road" to listOf("/m/a.mp3", "/m/b.mp3"), d.playlists.single().let { it.first.name to it.second })
        assertEquals(listOf("/m/a.mp3"), d.vibes.map { it.path })
        // Still at the song it was on, or the next one left: it was on the online song between a.mp3 and b.mp3.
        val q = d.savedQueues.single()
        assertEquals("Q" to "/m/a.mp3\n/m/b.mp3", q.name to q.paths)
        assertEquals(1, q.index)
        assertTrue(d.ownLyrics.isEmpty())
        assertEquals(listOf("/m/c.mp3", "Someone"), d.hidden.map { it.key })
        assertEquals(listOf("theme_mode"), d.settings!!.keys().asSequence().toList())
    }

    @Test fun `a saved queue keeps its place when the songs before it were online ones`() {
        fun q(paths: String, index: Int) = SavedQueueEntity(name = "Q", created = 1, paths = paths, index = index)
        assertEquals(1, BackupJson.withoutYouTube(q("yt:a\n/m/a.mp3\nyt:b\n/m/b.mp3", 3))!!.index)
        assertEquals(0, BackupJson.withoutYouTube(q("yt:a\n/m/a.mp3", 1))!!.index)
        // On the last song, an online one: the last song left.
        assertEquals(0, BackupJson.withoutYouTube(q("/m/a.mp3\nyt:b", 1))!!.index)
        assertNull(BackupJson.withoutYouTube(q("yt:a\nyt:b", 0)))
        val local = q("/m/a.mp3\n/m/b.mp3", 1)
        assertEquals(local, BackupJson.withoutYouTube(local))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `other files are refused`() { BackupJson.read(JSONObject("""{"app":"Other"}""")) }

    @Test fun `a file that isn't a backup says so with the new name`() {
        val e = runCatching { BackupJson.read(JSONObject("""{"listens":[]}""")) }.exceptionOrNull()
        assertEquals("Not a Bobbee backup", (e as IllegalArgumentException).message)
    }

    @Test fun `new backups carry the name Bobbee`() {
        val empty = KeptData(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), null)
        assertEquals("Bobbee", BackupJson.write(empty, 1).getString("app"))
    }

    @Test fun `a backup from the app this one grew out of still restores`() {
        val old = JSONObject("""{"app":"Lantern","format":1,"exportedAt":1,"listens":[["/m/a.mp3",5]],"playlists":[{"name":"Road","created":9,"paths":["/m/a.mp3"]}]}""") // rename:keep
        val d = BackupJson.read(old)
        assertEquals(listOf("/m/a.mp3" to 5L), d.listens.map { it.path to it.timestamp })
        assertEquals("Road" to listOf("/m/a.mp3"), d.playlists.single().let { it.first.name to it.second })
    }

    @Test fun `moved files are found by name, nearest folders first, ties left alone`() {
        val library = lib("/new/Music/Band/Album/01 Song.mp3", "/new/Music/Other/02 Song.mp3", "/new/Music/X/03 Dup.mp3", "/new/Music/Y/03 Dup.mp3")
        val moves = Relink.find(listOf("/old/Band/Album/01 Song.mp3", "/old/Z/03 Dup.mp3", "/old/gone.mp3", "/new/Music/Other/02 Song.mp3"), library)
        assertEquals(mapOf("/old/Band/Album/01 Song.mp3" to "/new/Music/Band/Album/01 Song.mp3"), moves)
        assertEquals("/new/a/b/x.mp3", Relink.pick("/old/a/b/x.mp3", listOf("/new/a/b/x.mp3", "/new/c/b/x.mp3")))
        assertNull(Relink.pick("/old/q/x.mp3", listOf("/new/a/x.mp3", "/new/b/x.mp3")))
    }

    @Test fun `M3U entries resolve by path or by name`() {
        val library = lib("/m/Music/Band/One.mp3", "/m/Music/Band/Two Words.mp3")
        val text = "\uFEFF#EXTM3U\n#EXTINF:100,Band - One\n/m/Music/Band/One.mp3\n\nfile:///sd/Band/Two%20Words.mp3\nC:\\Music\\Missing.mp3\n"
        val entries = M3u.entries(text)
        assertEquals(listOf("/m/Music/Band/One.mp3", "/sd/Band/Two Words.mp3", "C:/Music/Missing.mp3"), entries)
        assertEquals(listOf("One.mp3", "Two Words.mp3"), M3u.resolve(entries, library).map { it.fileName })
    }

    @Test fun `M3U output lists paths with their info lines`() {
        val out = M3u.write(lib("/m/x.mp3").tracks)
        assertTrue(out.startsWith("#EXTM3U\n#EXTINF:100,a - x.mp3\n/m/x.mp3"))
    }
}
