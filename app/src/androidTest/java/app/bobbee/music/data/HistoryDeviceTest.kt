package app.bobbee.music.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** History's YouTube listens against a real database: what keeps their songs, and how Most played splits by tag. */
@RunWith(AndroidJUnit4::class)
class HistoryDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun row(id: String) = OnlineTrackEntity("yt:$id", id, "Artist", "", 1000, "t/$id", savedAt = null)

    @Test fun youTubeListensKeepTheirSongs() = runBlocking<Unit> {
        val db = Room.inMemoryDatabaseBuilder(context, BobbeeDatabase::class.java).build()
        val dao = db.online()
        dao.remember(listOf(row("heard"), row("queued")))
        assertFalse(db.listens().anyOnline().first())
        db.listens().insert(ListenEntity(path = "yt:heard", timestamp = 100))
        db.listens().insert(ListenEntity(path = "/m/a.flac", timestamp = 200))
        assertTrue(db.listens().anyOnline().first())
        assertEquals(listOf("yt:heard"), dao.listened().first().map { it.path })
        // A song a listen refers to stays after it leaves the queue (and isn't in the page's own history); others go.
        dao.forgetUnsaved(emptyList())
        assertEquals(listOf("yt:heard"), dao.byPaths(listOf("yt:heard", "yt:queued")).map { it.path })
        db.close()
    }

    @Test fun mostPlayedCountsEachTagsListens() = runBlocking<Unit> {
        val db = Room.inMemoryDatabaseBuilder(context, BobbeeDatabase::class.java).build()
        val listens = db.listens()
        repeat(3) { listens.insert(ListenEntity(path = "yt:a", timestamp = 100L + it)) }
        repeat(2) { listens.insert(ListenEntity(path = "/m/a.flac", timestamp = 200L + it)) }
        listens.insert(ListenEntity(path = "/m/b.flac", timestamp = 300))
        assertEquals(listOf("yt:a" to 3, "/m/a.flac" to 2, "/m/b.flac" to 1), listens.topOf(0, own = true, youtube = true, limit = 10).first().map { it.path to it.count })
        assertEquals(listOf("/m/a.flac", "/m/b.flac"), listens.topOf(0, own = true, youtube = false, limit = 10).first().map { it.path })
        assertEquals(listOf("yt:a"), listens.topOf(0, own = false, youtube = true, limit = 10).first().map { it.path })
        // The one left out can't take places at the top: a limit of one still finds your own music's first.
        assertEquals(listOf("/m/a.flac"), listens.topOf(0, own = true, youtube = false, limit = 1).first().map { it.path })
        assertEquals(listOf("/m/b.flac"), listens.topOf(250, own = true, youtube = true, limit = 10).first().map { it.path })
        db.close()
    }
}
