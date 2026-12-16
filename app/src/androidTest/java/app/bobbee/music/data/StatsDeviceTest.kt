package app.bobbee.music.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Stats against a real database: its SQL (years, windows) on SQLite itself. */
@RunWith(AndroidJUnit4::class)
class StatsDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val zone = ZoneId.systemDefault()
    private fun at(y: Int, mo: Int, d: Int, h: Int = 12) = LocalDateTime.of(y, mo, d, h, 0).atZone(zone).toInstant().toEpochMilli()

    private val song = Track(
        id = 1, title = "Morning", artist = "Kite", album = "Skies", albumId = 1, albumArtist = "Kite", durationMs = 180_000,
        trackNumber = 1, discNumber = 1, year = 2024, genre = "Rock", path = "/m/a.flac", folder = "/m", fileName = "a.flac",
        mimeType = "audio/flac", sizeBytes = 1, bitrateKbps = 900, dateAdded = 0, dateModified = 0,
    )

    @Test fun yearsAndCalendarWindowsComeFromTheDatabase() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, BobbeeDatabase::class.java).build()
        db.keeping().insertListens(
            listOf(
                ListenEntity(path = song.path, timestamp = at(2023, 12, 31, 23)),
                ListenEntity(path = song.path, timestamp = at(2024, 1, 1, 0)),
                ListenEntity(path = song.path, timestamp = at(2024, 6, 15)),
                ListenEntity(path = "/m/gone.flac", timestamp = at(2022, 5, 1)),
            ),
        )
        val lib = Library(tracks = listOf(song), albums = listOf(Album(1, "Skies", "Kite", 2024, listOf(song))), artists = listOf(Artist("Kite", listOf(song), emptyList())))
        val stats = StatsRepository(db, MutableStateFlow(lib), MutableStateFlow(emptyMap()), now = { at(2024, 7, 1) })
        assertEquals(listOf(2024, 2023, 2022), stats.yearsWithListens().first())
        val year = stats.summary(StatsWindow.CalendarYear(2024)).first()
        assertEquals(2, year.plays)
        assertEquals(6L, year.minutes)
        assertEquals(listOf(1, 6), stats.songOfEachMonth(2024).first().map { it.first.monthValue })
        assertEquals(183, stats.minutesByDay(StatsWindow.CalendarYear(2024)).first().size) // 1 January to today, 1 July (a leap year)
        db.close()
    }
}
