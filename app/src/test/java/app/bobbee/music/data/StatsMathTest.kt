package app.bobbee.music.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StatsMathTest {
    // St John's: a half-hour offset and daylight saving, so day and hour bucketing can't lean on UTC.
    private val zone = ZoneId.of("America/St_Johns")
    private fun at(y: Int, mo: Int, d: Int, h: Int = 12, mi: Int = 0) = LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant().toEpochMilli()

    private var nextId = 0L
    private fun track(title: String, artists: List<String>, albumId: Long, album: String, minutes: Long, path: String = "/m/$title.flac", genres: List<String> = listOf("Rock")) = Track(
        id = ++nextId, title = title, artist = artists.joinToString(", "), album = album, albumId = albumId, albumArtist = artists.first(),
        durationMs = minutes * 60_000, trackNumber = 1, discNumber = 1, year = 2024, genre = genres.joinToString(";"), path = path,
        folder = path.substringBeforeLast('/'), fileName = path.substringAfterLast('/'), mimeType = "audio/flac", sizeBytes = 1,
        bitrateKbps = 900, dateAdded = 0, dateModified = 0, artists = artists, genres = genres,
    )

    private val kite1 = track("Morning", listOf("Kite"), 1, "Skies", 4)
    // The same album in a second folder: merged into one album by the library.
    private val kite2 = track("Noon", listOf("Kite"), 11, "Skies", 3, path = "/m/disc2/Noon.flac")
    private val duet = track("Harbour", listOf("Kite", "Wren"), 2, "Coast", 5, genres = listOf("Folk", "Rock"))
    private val wren = track("Tide", listOf("Wren"), 2, "Coast", 2, genres = listOf("Folk"))
    private val copyOfTide = "/old/Tide.mp3"
    private val skies = Album(1, "Skies", "Kite", 2024, listOf(kite1, kite2))
    private val coast = Album(2, "Coast", "Kite", 2024, listOf(duet, wren))
    private val lib = Library(
        tracks = listOf(kite1, kite2, duet, wren),
        albums = listOf(skies, coast),
        artists = listOf(Artist("Kite", listOf(kite1, kite2, duet), listOf(skies, coast)), Artist("Wren", listOf(duet, wren), listOf(coast))),
        aliases = mapOf(copyOfTide to wren),
    )

    private var nextListen = 0L
    private fun rows(vararg l: Pair<String, Long>) = l.map { (p, t) -> ListenEntity(++nextListen, p, t) }

    @Test fun `the last week is today and the six days before it, in whole days`() {
        val now = at(2024, 3, 13, 15)
        val s = StatsMath.span(StatsWindow.Last(StatsRange.Week), now, zone, null)
        assertEquals(LocalDate.of(2024, 3, 7), s.firstDay)
        assertEquals(LocalDate.of(2024, 3, 13), s.lastDay)
        assertEquals(at(2024, 3, 7, 0), s.from)
        assertEquals(at(2024, 3, 14, 0), s.until)
    }

    @Test fun `calendar windows stop at today, and all time starts at the first listen`() {
        val now = at(2024, 2, 10)
        val feb = StatsMath.span(StatsWindow.CalendarMonth(YearMonth.of(2024, 2)), now, zone, null)
        assertEquals(LocalDate.of(2024, 2, 1), feb.firstDay)
        assertEquals(LocalDate.of(2024, 2, 10), feb.lastDay)
        assertEquals(at(2024, 3, 1, 0), feb.until)
        val leap = StatsMath.span(StatsWindow.CalendarMonth(YearMonth.of(2024, 2)), at(2024, 6, 1), zone, null)
        assertEquals(LocalDate.of(2024, 2, 29), leap.lastDay)
        val all = StatsMath.span(StatsWindow.Last(StatsRange.All), now, zone, at(2023, 12, 30, 23, 30))
        assertEquals(LocalDate.of(2023, 12, 30), all.firstDay)
        assertNull(StatsMath.span(StatsWindow.Last(StatsRange.All), now, zone, null).firstDay)
    }

    private val week = rows(
        kite1.path to at(2024, 3, 11, 8), kite1.path to at(2024, 3, 11, 9), kite1.path to at(2024, 3, 12, 22),
        duet.path to at(2024, 3, 12, 8),
        copyOfTide to at(2024, 3, 13, 7), wren.path to at(2024, 3, 13, 7, 30),
        kite2.path to at(2024, 3, 9, 23, 59),
        "/gone/Deleted.flac" to at(2024, 3, 13, 8),
    )
    private val heard = StatsMath.resolve(week, lib)

    @Test fun `listens resolve to the library, copies to the song shown, missing files drop out`() {
        assertEquals(7, heard.size)
        assertEquals(2, heard.count { it.track == wren })
        assertEquals(6, StatsMath.resolve(week, lib) { it == kite2 }.size)
    }

    @Test fun `songs rank by plays, then minutes`() {
        val top = StatsMath.topSongs(heard, 10)
        assertEquals(listOf(kite1, wren, duet, kite2), top.map { it.item })
        assertEquals(Ranked(kite1, 3, 12), top[0])
        assertEquals(Ranked(wren, 2, 4), top[1])
    }

    @Test fun `a song with two artists counts for each, and names come from the library`() {
        val artists = StatsMath.topArtists(heard, lib, 10)
        assertEquals(listOf("Kite", "Wren"), artists.map { it.item.name })
        assertEquals(5, artists[0].plays) // kite1 ×3, duet, kite2
        assertEquals(kite1, artists[0].item.art)
        assertEquals(3, artists[1].plays) // duet, wren ×2
        assertEquals(wren, artists[1].item.art)
    }

    @Test fun `an album split across folders counts as one`() {
        val albums = StatsMath.topAlbums(heard, lib, 10)
        assertEquals(listOf(1L, 2L), albums.map { it.item.albumId })
        assertEquals(4, albums[0].plays)
        assertEquals("Skies", albums[0].item.title)
        assertEquals(3, albums[1].plays)
    }

    @Test fun `genres split like artists`() {
        assertEquals(listOf("Rock" to 5, "Folk" to 3), StatsMath.topGenres(heard, 10).map { it.item to it.plays })
    }

    @Test fun `minutes by day include days without listening`() {
        val span = StatsMath.span(StatsWindow.Last(StatsRange.Week), at(2024, 3, 13, 15), zone, null)
        val days = StatsMath.minutesByDay(heard, span, zone)
        assertEquals(7, days.size)
        assertEquals(
            listOf(0L, 0L, 3L, 0L, 8L, 9L, 4L),
            days.map { it.second },
        )
        assertEquals(LocalDate.of(2024, 3, 9), days[2].first)
    }

    @Test fun `minutes by hour and by weekday, Monday first`() {
        val hours = StatsMath.minutesByHour(heard, zone)
        assertEquals(24, hours.size)
        assertEquals(listOf(4L, 9L, 4L, 4L, 3L), listOf(hours[7], hours[8], hours[9], hours[22], hours[23]))
        assertEquals(24L, hours.sum())
        val weekdays = StatsMath.minutesByWeekday(heard, zone)
        // 11 March 2024 was a Monday, the day after the clocks went forward.
        assertArrayEquals(longArrayOf(8, 9, 4, 0, 0, 3, 0), weekdays)
    }

    @Test fun `new songs are those first ever heard inside the window`() {
        val span = StatsMath.span(StatsWindow.Last(StatsRange.Week), at(2024, 3, 13, 15), zone, null)
        val stats = mapOf(
            kite1.path to TrackStats(3, at(2023, 1, 1), at(2024, 3, 12, 22)),
            duet.path to TrackStats(1, at(2024, 3, 12, 8), at(2024, 3, 12, 8)),
            wren.path to TrackStats(1, at(2024, 3, 13, 7, 30), at(2024, 3, 13, 7, 30)),
            copyOfTide to TrackStats(1, at(2024, 3, 13, 7), at(2024, 3, 13, 7)),
            kite2.path to TrackStats(1, at(2024, 3, 9, 23, 59), at(2024, 3, 9, 23, 59)),
        )
        val first = StatsMath.firstHeard(stats, lib)
        assertEquals(at(2024, 3, 13, 7), first[wren.path]) // the copy was heard first
        assertEquals(listOf(wren, duet, kite2), StatsMath.newDiscoveries(heard, first, span, 10))
        assertEquals(3, StatsMath.summary(StatsWindow.Last(StatsRange.Week), heard, first, span, zone, lib).newSongs)
    }

    @Test fun `the summary adds it all up`() {
        val span = StatsMath.span(StatsWindow.Last(StatsRange.Week), at(2024, 3, 13, 15), zone, null)
        val s = StatsMath.summary(StatsWindow.Last(StatsRange.Week), heard, emptyMap(), span, zone, lib)
        assertEquals(24L, s.minutes)
        assertEquals(7, s.plays)
        assertEquals(4, s.songs)
        assertEquals(2, s.artists)
        assertEquals(3, s.longestStreakDays) // 11, 12 and 13 March
        assertEquals(LocalDate.of(2024, 3, 12), s.busiestDay)
        assertEquals(kite1, s.topSong!!.item)
        assertEquals("Kite", s.topArtist!!.item.name)
        assertEquals(1L, s.topAlbum!!.item.albumId)
    }

    @Test fun `song of each month, and the first listen`() {
        val year = StatsMath.resolve(
            rows(wren.path to at(2024, 3, 2), duet.path to at(2024, 3, 9), duet.path to at(2024, 3, 10), kite1.path to at(2024, 1, 31, 23)),
            lib,
        )
        val months = StatsMath.songOfEachMonth(year, zone)
        assertEquals(listOf(YearMonth.of(2024, 1), YearMonth.of(2024, 3)), months.map { it.first })
        assertEquals(duet, months[1].second.item)
        assertEquals(kite1, StatsMath.firstListen(year)!!.track)
        assertNull(StatsMath.firstListen(emptyList()))
    }
}
