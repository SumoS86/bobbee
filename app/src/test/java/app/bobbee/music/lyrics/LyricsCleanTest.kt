package app.bobbee.music.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tidying titles and artist names before lyrics are looked up, and telling which search result is the song. */
class LyricsCleanTest {
    @Test fun `remasters, edits, versions and other extras come off the title`() {
        mapOf(
            "Hungarian Rhapsody - Remastered 2011" to "Hungarian Rhapsody",
            "Greensleeves (Remastered)" to "Greensleeves",
            "Home On The Range - 2019 Mix" to "Home On The Range",
            "St. James Infirmary (Radio Edit)" to "St. James Infirmary",
            "Drunken Sailor [Explicit]" to "Drunken Sailor",
            "When Johnny Comes Marching Home [HD]" to "When Johnny Comes Marching Home",
            "Maple Leaf Rag (Official Music Video)" to "Maple Leaf Rag",
            "In the Hall of the Mountain King - From \"Peer Gynt Suite 1\" Soundtrack" to "In the Hall of the Mountain King",
            "Morning Mood (From \"Gynt\"/Soundtrack Version)" to "Morning Mood",
            "(Comin' Thro') The Rye - Mono Version" to "(Comin' Thro') The Rye",
            "Shenandoah (with Nora Quill)" to "Shenandoah",
            "Für Elise (feat. Clara Schumann)" to "Für Elise",
            "Red River Valley feat. Nora May Quill" to "Red River Valley",
            "Scarborough Fair - Live" to "Scarborough Fair",
            "Shenandoah [Live at Harbour Hall]" to "Shenandoah",
        ).forEach { (raw, clean) -> assertEquals(raw, clean, LyricsClean.title(raw)) }
    }

    @Test fun `parts of the real name stay`() {
        listOf("Song (Remix)", "Wayfaring Stranger (Acoustic)", "Pt. 1 - Intro", "Live and Let Live", "Clean", "1999").forEach {
            assertEquals(it, LyricsClean.title(it))
        }
        // A title that's only an extra is left as it was.
        assertEquals("(Live)", LyricsClean.title("(Live)"))
    }

    @Test fun `live recordings are told apart`() {
        assertTrue(LyricsClean.isLive("Scarborough Fair - Live"))
        assertTrue(LyricsClean.isLive("Shenandoah [Live at Harbour Hall]"))
        assertTrue(LyricsClean.isLive("Song (Live)"))
        assertFalse(LyricsClean.isLive("Live and Let Live"))
        assertFalse(LyricsClean.isLive("Live and Learn"))
        assertTrue(LyricsClean.isLiveAlbum("Live at the Harbour"))
        assertTrue(LyricsClean.isLiveAlbum("Unplugged in New Town (Live)"))
        assertFalse(LyricsClean.isLiveAlbum("Live Through the Winter"))
        assertFalse(LyricsClean.isLiveAlbum("Alive"))
        assertFalse(LyricsClean.isLiveAlbum(null))
    }

    @Test fun `channels, VEVO names and other artists come down to the main artist`() {
        mapOf(
            "Scott Joplin - Topic" to "Scott Joplin",
            "ScottJoplinVEVO" to "Scott Joplin",
            "ClaraSchumannVEVO" to "Clara Schumann",
            "Stephen Foster, Scott Joplin" to "Stephen Foster",
            "Franz Schubert feat. Clara Schumann" to "Franz Schubert",
            "Vivaldi x Handel" to "Vivaldi",
            "Chopin; Liszt" to "Chopin",
            "Simon & Garfunkel" to "Simon & Garfunkel",
            "Old Mister X" to "Old Mister X",
        ).forEach { (raw, main) -> assertEquals(raw, main, LyricsClean.mainArtist(raw)) }
    }

    @Test fun `names compare alike whatever the spelling`() {
        assertEquals(LyricsClean.artistKey("Simon & Garfunkel"), LyricsClean.artistKey("Simon and Garfunkel"))
        assertEquals(LyricsClean.artistKey("Fauré"), LyricsClean.artistKey("Faure"))
        assertEquals(LyricsClean.artistKey("ScottJoplinVEVO"), LyricsClean.artistKey("Scott Joplin"))
        assertEquals(LyricsClean.titleKey("Frankie & Johnny (Remastered)"), LyricsClean.titleKey("Frankie and Johnny"))
    }

    @Test fun `YouTube uploads named Artist - Song are split`() {
        fun q(title: String, artist: String, video: Boolean = true) = LyricsClean.query(LyricsQuery(title, artist, null, 200), video)
        q("Scott Joplin - Maple Leaf Rag (Official Music Video)", "Scott Joplin").let {
            assertEquals("Maple Leaf Rag", it.title)
            assertEquals("Scott Joplin", it.artist)
        }
        q("Franz Schubert - Ave Maria (Official Audio) ft. Clara Schumann, Franz Liszt", "FranzSchubertVEVO").let {
            assertEquals("Ave Maria", it.title)
            assertEquals("Franz Schubert", it.artist)
        }
        // Uploaded by someone else: the name before the dash is the artist.
        q("Chopin - Nocturne", "Evening Piano").let {
            assertEquals("Nocturne", it.title)
            assertEquals("Chopin", it.artist)
        }
        q("BLUEKITE - '아리랑 (A-RI A-RI RANG)' M/V", "BLUEKITE").let { assertEquals("아리랑 (A-RI A-RI RANG)", it.title) }
        // A song called "Clean" isn't an extra once its artist is split off.
        q("Clara Schumann - Clean (Official Audio)", "Clara Schumann").let { assertEquals("Clean", it.title) }
        // A remaster's dash isn't an artist's.
        q("Hungarian Rhapsody - Remastered 2011", "Liszt").let {
            assertEquals("Hungarian Rhapsody", it.title)
            assertEquals("Liszt", it.artist)
        }
        // A file in the library is only split when the name before the dash is its own artist.
        assertEquals("Song", q("Artist - Song", "Artist", video = false).title)
        assertEquals("Pt. 1 - Intro", q("Pt. 1 - Intro", "Artist", video = false).title)
    }

    private fun rec(id: Long, title: String, artist: String, sec: Double, synced: Boolean = true, plain: Boolean = true, album: String = "a", instrumental: Boolean = false) =
        LyricsRecord(id, title, artist, album, sec, instrumental, if (plain) "words" else null, if (synced) "[00:01.00]words" else null)

    @Test fun `timed lyrics within two seconds come first, the closest first`() {
        val q = LyricsQuery("Hungarian Rhapsody - Remastered 2011", "Liszt", "An Evening at the Piano", 355)
        val pick = LrclibMatch.pick(
            q,
            listOf(rec(1, "Hungarian Rhapsody", "Liszt", 357.0), rec(2, "Hungarian Rhapsody (Remastered 2011)", "Liszt", 355.5), rec(3, "Hungarian Rhapsody", "Liszt", 355.0, synced = false)),
        )!!
        assertEquals(2L, pick.record.id)
        assertTrue(pick.timed)
    }

    @Test fun `timed lyrics up to four seconds out only for exactly the same song`() {
        val q = LyricsQuery("Ave Maria", "Franz Schubert feat. Clara Schumann", null, 248)
        assertEquals(1L, LrclibMatch.pick(q, listOf(rec(1, "Ave Maria", "Franz Schubert", 251.5)))?.record?.id)
        // A near title ("Ave Maria Remix") at 3.5 s isn't close enough for timed lyrics, nor the same title at 4.5 s.
        assertNull(LrclibMatch.pick(q, listOf(rec(1, "Ave Maria Remix", "Franz Schubert", 251.5, plain = false))))
        assertNull(LrclibMatch.pick(q, listOf(rec(1, "Ave Maria", "Franz Schubert", 252.5, plain = false))))
    }

    @Test fun `plain lyrics up to ten seconds out, without timings that would be out of step`() {
        val q = LyricsQuery("Greensleeves", "Kite", null, 258)
        val pick = LrclibMatch.pick(q, listOf(rec(1, "Greensleeves", "Kite", 266.0)))!!
        assertEquals(1L, pick.record.id)
        assertFalse(pick.timed)
        assertNull(pick.record.synced)
        assertEquals("words", pick.record.plain)
        assertNull(LrclibMatch.pick(q, listOf(rec(1, "Greensleeves", "Kite", 269.0))))
        // Ten seconds out needs exactly the same song.
        assertNull(LrclibMatch.pick(q, listOf(rec(1, "Greensleeves Remix", "Kite", 266.0))))
    }

    @Test fun `a live recording only matches live lyrics, and a studio one never does`() {
        val live = LyricsQuery("Scarborough Fair (Live)", "Ada Vance", "The Long Thaw", 430)
        val studio = rec(1, "Scarborough Fair", "Ada Vance", 430.0, album = "Scarborough Fair")
        val liveRec = rec(2, "Scarborough Fair - Live", "Ada Vance", 431.0)
        val liveAlbum = rec(3, "Scarborough Fair", "Ada Vance", 430.0, album = "Live at the Mill")
        assertEquals(2L, LrclibMatch.pick(live, listOf(studio, liveRec))?.record?.id)
        assertEquals(3L, LrclibMatch.pick(live, listOf(studio, liveAlbum))?.record?.id)
        assertNull(LrclibMatch.pick(live, listOf(studio)))
        assertNull(LrclibMatch.pick(LyricsQuery("Scarborough Fair", "Ada Vance", null, 430), listOf(liveRec, liveAlbum)))
    }

    @Test fun `channel names match the artist's own records`() {
        val q = LyricsQuery("Maple Leaf Rag", "ScottJoplinVEVO", null, 213)
        assertNotNull(LrclibMatch.pick(q, listOf(rec(1, "Maple Leaf Rag", "Scott Joplin", 213.0))))
        assertNotNull(LrclibMatch.pick(q.copy(artist = "Scott Joplin - Topic"), listOf(rec(1, "Maple Leaf Rag", "Scott Joplin", 213.0))))
    }

    @Test fun `a record without a usable title never matches`() {
        val q = LyricsQuery("Song Title", "Artist", null, 200)
        assertNull(LrclibMatch.pick(q, listOf(rec(1, "...", "Artist", 200.0))))
        assertNull(LrclibMatch.pick(q, listOf(rec(1, "Song Title", "", 200.0))))
    }

    @Test fun `an instrumental counts as found`() {
        val q = LyricsQuery("Gymnopedie", "Erik Satie", null, 177)
        val pick = LrclibMatch.pick(q, listOf(rec(1, "Gymnopedie", "Erik Satie", 177.0, synced = false, plain = false, instrumental = true)))!!
        assertTrue(pick.timed)
    }

    @Test fun `the plan asks at most four things, without repeats`() {
        fun steps(q: LyricsQuery, video: Boolean = false) = LrclibPlan.steps(q, video)
        // Tagged with an album: exact, search, exact without the album, title alone.
        val tagged = steps(LyricsQuery("Greensleeves", "Kite", "(What Shall We Do with) The Drunken Sailor?", 258))
        assertEquals(4, tagged.size)
        assertEquals(LrclibPlan.Step.Get(LyricsQuery("Greensleeves", "Kite", "(What Shall We Do with) The Drunken Sailor?", 258)), tagged[0])
        assertEquals("Kite Greensleeves", (tagged[1] as LrclibPlan.Step.Search).text)
        assertEquals(LrclibPlan.Step.Get(LyricsQuery("Greensleeves", "Kite", null, 258)), tagged[2])
        assertEquals("Greensleeves", (tagged[3] as LrclibPlan.Step.Search).text)

        // Already tidy and without an album: the two exact lookups are the same, so it's asked once.
        assertEquals(3, steps(LyricsQuery("Greensleeves", "Kite", null, 258)).size)

        // Messy tags: first as tagged, then tidied.
        val messy = steps(LyricsQuery("Hungarian Rhapsody - Remastered 2011", "Liszt, Clara Schumann", "An Evening at the Piano", 355))
        assertEquals("Hungarian Rhapsody - Remastered 2011", (messy[0] as LrclibPlan.Step.Get).query.title)
        assertEquals("Liszt Hungarian Rhapsody", (messy[1] as LrclibPlan.Step.Search).text)
        assertEquals(LyricsQuery("Hungarian Rhapsody", "Liszt", null, 355), (messy[2] as LrclibPlan.Step.Get).query)

        // YouTube uploads start tidied (they have no album), so the exact lookup isn't repeated.
        val video = steps(LyricsQuery("Scott Joplin - Maple Leaf Rag (Official Music Video)", "Scott Joplin", "", 213), video = true)
        assertEquals(3, video.size)
        assertEquals(LyricsQuery("Maple Leaf Rag", "Scott Joplin", null, 213), (video[0] as LrclibPlan.Step.Get).query)

        // A live song's searches only take live records.
        assertTrue(steps(LyricsQuery("Shenandoah (Live)", "Ada Vance", null, 250)).filterIsInstance<LrclibPlan.Step.Search>().all { it.live })
    }
}
