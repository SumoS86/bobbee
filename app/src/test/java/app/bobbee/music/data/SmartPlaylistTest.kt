package app.bobbee.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartPlaylistTest {
    private val day = 86_400_000L
    private val now = 1_000 * day
    private var id = 0L

    private fun t(
        title: String,
        genre: String = "",
        year: Int = 0,
        ext: String = "mp3",
        addedDaysAgo: Long = 400,
        minutes: Long = 3,
        artist: String = "Band",
    ) = Track(
        id = ++id, title = title, artist = artist, album = "Record", albumId = 1, albumArtist = artist, durationMs = minutes * 60_000,
        trackNumber = 0, discNumber = 1, year = year, genre = genre, path = "/m/$title.$ext", folder = "/m",
        fileName = "$title.$ext", mimeType = "", sizeBytes = 1, bitrateKbps = 0,
        // MediaStore's date added is in seconds.
        dateAdded = (now - addedDaysAgo * day) / 1000, dateModified = 0,
    )

    private val a = t("a", genre = "Hip-Hop", year = 2019, addedDaysAgo = 3)
    private val b = t("b", genre = "Jazz", year = 1965, ext = "flac", minutes = 9)
    private val c = t("c", year = 2023, artist = "Other")
    private val d = t("d")
    private val tracks = listOf(a, b, c, d)

    private val stats = mapOf(
        a.path to TrackStats(count = 12, first = now - 300 * day, last = now - 2 * day),
        b.path to TrackStats(count = 6, first = now - 400 * day, last = now - 200 * day),
        c.path to TrackStats(count = 1, first = now - 10 * day, last = now - 10 * day),
    )
    private val meta = mapOf(a.path to TrackMetaEntity(a.path, liked = true, rating = 5), c.path to TrackMetaEntity(c.path, rating = 3))
    private val vibes = mapOf(a.path to listOf("chill", "late-night"), b.path to listOf("chill"))

    private fun run(vararg rules: SmartRule, all: Boolean = true, sort: SmartSort = SmartSort.Title, limit: Int = 0) =
        SmartEval.tracks(SmartPlaylist(name = "x", matchAll = all, rules = rules.toList(), sort = sort, limit = limit), tracks, stats, meta, vibes, now)
            .map { it.title }

    @Test fun `vibes, likes and ratings`() {
        assertEquals(listOf("a", "b"), run(SmartRule(SmartField.Vibe, SmartOp.Has, "#Chill")))
        assertEquals(listOf("c", "d"), run(SmartRule(SmartField.Vibe, SmartOp.Lacks, "chill")))
        assertEquals(listOf("a"), run(SmartRule(SmartField.Liked, SmartOp.Is)))
        assertEquals(listOf("a", "c"), run(SmartRule(SmartField.Rating, SmartOp.AtLeast, "3")))
        assertEquals(listOf("b", "c", "d"), run(SmartRule(SmartField.Liked, SmartOp.IsNot)))
    }

    @Test fun `plays and when they were`() {
        assertEquals(listOf("a", "b"), run(SmartRule(SmartField.Plays, SmartOp.AtLeast, "5")))
        assertEquals(listOf("c", "d"), run(SmartRule(SmartField.Plays, SmartOp.AtMost, "1")))
        assertEquals(listOf("d"), run(SmartRule(SmartField.LastPlayed, SmartOp.Never)))
        assertEquals(listOf("a", "c"), run(SmartRule(SmartField.LastPlayed, SmartOp.Within, "30")))
        // Never played counts as not played lately.
        assertEquals(listOf("b", "d"), run(SmartRule(SmartField.LastPlayed, SmartOp.NotWithin, "30")))
        // Forgotten gems: played a lot, not lately.
        assertEquals(listOf("b"), run(SmartRule(SmartField.Plays, SmartOp.AtLeast, "5"), SmartRule(SmartField.LastPlayed, SmartOp.NotWithin, "90")))
    }

    @Test fun `added, year, length, lossless and text`() {
        assertEquals(listOf("a"), run(SmartRule(SmartField.Added, SmartOp.Within, "7")))
        assertEquals(listOf("b", "c", "d"), run(SmartRule(SmartField.Added, SmartOp.NotWithin, "7")))
        // A year range is two rules; songs without a year never match a year rule.
        assertEquals(listOf("a", "c"), run(SmartRule(SmartField.Year, SmartOp.AtLeast, "2010"), SmartRule(SmartField.Year, SmartOp.AtMost, "2025")))
        assertEquals(listOf("b"), run(SmartRule(SmartField.Year, SmartOp.AtMost, "2000")))
        assertEquals(listOf("b"), run(SmartRule(SmartField.Length, SmartOp.AtLeast, "8")))
        assertEquals(listOf("b"), run(SmartRule(SmartField.Lossless, SmartOp.Is)))
        assertEquals(listOf("a"), run(SmartRule(SmartField.Genre, SmartOp.Contains, "hip")))
        assertEquals(listOf("a", "b", "d"), run(SmartRule(SmartField.Artist, SmartOp.NotContains, "other")))
    }

    @Test fun `any rule, half-written rules, order and limit`() {
        assertEquals(listOf("a", "b"), run(SmartRule(SmartField.Liked, SmartOp.Is), SmartRule(SmartField.Lossless, SmartOp.Is), all = false))
        // A rule still missing its value is skipped rather than matching nothing.
        assertEquals(listOf("a"), run(SmartRule(SmartField.Liked, SmartOp.Is), SmartRule(SmartField.Plays, SmartOp.AtLeast, "")))
        assertEquals(listOf("a", "b", "c", "d"), run(sort = SmartSort.MostPlayed))
        assertEquals(listOf("a", "c"), run(sort = SmartSort.RecentlyPlayed, limit = 2))
        assertEquals("a", run(sort = SmartSort.RecentlyAdded).first())
        val shuffled = run(sort = SmartSort.Random)
        assertEquals(shuffled, run(sort = SmartSort.Random))
        assertEquals(tracks.map { it.title }.toSet(), shuffled.toSet())
    }

    @Test fun `saved as JSON and back`() {
        val p = SmartPlaylist(
            id = 7, name = "Night", matchAll = false, sort = SmartSort.RecentlyAdded, limit = 25,
            rules = listOf(SmartRule(SmartField.Vibe, SmartOp.Has, "late-night"), SmartRule(SmartField.LastPlayed, SmartOp.Never)),
        )
        assertEquals(p, SmartPlaylist.fromJson(7, "Night", p.toJson()))
        // Unknown fields from a newer version are dropped, not fatal.
        val newer = """{"matchAll":true,"rules":[{"field":"Mood","op":"Has","value":"x"},{"field":"Liked","op":"Is","value":""}]}"""
        assertEquals(listOf(SmartRule(SmartField.Liked, SmartOp.Is)), SmartPlaylist.fromJson(1, "n", newer).rules)
    }

    @Test fun `rules read as words`() {
        assertEquals("Played at least 5 times · Not played in the last 90 days", SmartStarters.all.first().summary())
        assertEquals("With #chill or never played", SmartPlaylist(name = "", matchAll = false, rules = listOf(SmartRule(SmartField.Vibe, SmartOp.Has, "chill"), SmartRule(SmartField.LastPlayed, SmartOp.Never))).summary())
        assertTrue(SmartField.entries.all { f -> SmartRule.start(f).describe().isNotBlank() })
    }
}

class FileTagsTest {
    @Test fun `vibes in a MOOD tag`() {
        assertEquals(listOf("chill", "late-night"), VibeTag.parse(listOf("chill; late-night")))
        // Moods written by other apps become vibes too.
        assertEquals(listOf("happy", "upbeat", "late-night", "sad"), VibeTag.parse(listOf("Happy, Upbeat", "Late Night\u0000sad", "happy")))
        assertEquals("chill; late-night", VibeTag.format(listOf("chill", "late-night", "chill")))
        assertEquals(emptyList<String>(), VibeTag.parse(listOf(" ; ")))
    }

    @Test fun `stars in rating tags`() {
        assertEquals("196", RatingTag.toFile(4, id3 = true))
        assertEquals("255", RatingTag.toFile(5, id3 = true))
        assertEquals("80", RatingTag.toFile(4, id3 = false))
        assertEquals("", RatingTag.toFile(0, id3 = false))
        assertTrue(RatingTag.usesId3("/m/a.MP3"))
        assertTrue(!RatingTag.usesId3("/m/a.flac"))
    }
}
