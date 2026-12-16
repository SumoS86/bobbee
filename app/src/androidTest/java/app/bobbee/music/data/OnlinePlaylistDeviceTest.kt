package app.bobbee.music.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The YouTube page's playlists against a real database: adding, order, covers, and keeping their songs. */
@RunWith(AndroidJUnit4::class)
class OnlinePlaylistDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun row(id: String, ms: Long = 1000) = OnlineTrackEntity("yt:$id", id, "Artist", "", ms, "t/$id", savedAt = null)

    @Test fun playlistsKeepTheirSongsInOrder() = runBlocking<Unit> {
        val db = Room.inMemoryDatabaseBuilder(context, BobbeeDatabase::class.java).build()
        val songs = db.online()
        val lists = db.onlinePlaylists()
        songs.remember(listOf(row("a", 1000), row("b", 2000), row("c", 3000), row("d"), row("e"), row("queued")))
        val id = lists.insertPlaylist(OnlinePlaylistEntity(name = "Road", created = 1))
        val other = lists.insertPlaylist(OnlinePlaylistEntity(name = "Empty", created = 2))
        assertEquals(3, lists.append(id, listOf("yt:a", "yt:b", "yt:c", "yt:a")))
        // A song already there isn't added twice.
        assertEquals(1, lists.append(id, listOf("yt:b", "yt:d")))
        assertEquals(listOf("yt:a", "yt:b", "yt:c", "yt:d"), lists.items(id).first().map { it.track.path })
        assertEquals(listOf(Triple("Empty", 0, 0L), Triple("Road", 4, 7000L)), lists.playlists().first().map { Triple(it.name, it.count, it.durationMs) })

        // A drag: the last song to the top.
        val items = lists.items(id).first()
        lists.reorder(listOf(items[3].itemId, items[0].itemId, items[1].itemId, items[2].itemId))
        assertEquals(listOf("yt:d", "yt:a", "yt:b", "yt:c"), lists.items(id).first().map { it.track.path })

        // Covers take the first four of each playlist.
        lists.append(id, listOf("yt:e"))
        assertEquals(listOf("yt:d", "yt:a", "yt:b", "yt:c"), lists.covers().first().filter { it.playlistId == id }.map { it.track.path })

        // Taking one out and putting it back (Undo) returns it to its place.
        val removed = lists.items(id).first()[1]
        val before = lists.items(id).first()[0].itemId
        lists.deleteItem(removed.itemId)
        lists.restoreItem(OnlinePlaylistItemEntity(removed.itemId, id, removed.track.path, removed.position), row("a", 1000), before, 1)
        assertEquals(listOf("yt:d", "yt:a", "yt:b", "yt:c", "yt:e"), lists.items(id).first().map { it.track.path })
        assertEquals(listOf(0, 1, 2, 3, 4), lists.items(id).first().map { it.position })

        // Songs in a playlist are kept after they leave the queue; others aren't.
        songs.forgetUnsaved(emptyList())
        assertEquals(setOf("yt:a", "yt:b", "yt:c", "yt:d", "yt:e"), songs.byPaths(listOf("yt:a", "yt:b", "yt:c", "yt:d", "yt:e", "yt:queued")).map { it.path }.toSet())

        // Deleting a playlist takes its items with it; its songs can then be forgotten.
        lists.deletePlaylist(id)
        assertEquals(listOf("Empty"), lists.playlists().first().map { it.name })
        assertEquals(0, lists.items(id).first().size)
        songs.forgetUnsaved(emptyList())
        assertEquals(0, songs.byPaths(listOf("yt:a")).size)
        lists.deletePlaylist(other)
        db.close()
    }

    /** Undo after a drag: [A,B,C], C to the top, C swiped away, B to the top, Undo: C comes back first. */
    @Test fun undoAfterADragPutsTheSongBackWhereItWas() = runBlocking<Unit> {
        val db = Room.inMemoryDatabaseBuilder(context, BobbeeDatabase::class.java).build()
        val lists = db.onlinePlaylists()
        val id = lists.create(OnlinePlaylistEntity(name = "R", created = 1), listOf(row("a"), row("b"), row("c")))
        fun paths() = runBlocking { lists.items(id).first().map { it.track.path } }
        val (a, b, c) = lists.items(id).first()
        lists.reorder(listOf(c.itemId, a.itemId, b.itemId))
        val cNow = lists.items(id).first().first()
        lists.deleteItem(cNow.itemId)
        lists.reorder(listOf(b.itemId, a.itemId))
        lists.restoreItem(OnlinePlaylistItemEntity(cNow.itemId, id, cNow.track.path, cNow.position), row("c"), after = null, oldIndex = 0)
        assertEquals(listOf("yt:c", "yt:b", "yt:a"), paths())
        assertEquals(listOf(0, 1, 2), lists.items(id).first().map { it.position })
        db.close()
    }

    /** Adding songs while the queue is tidied over and over never loses any: each add is one transaction. */
    @Test fun songsAddedWhileTheQueueIsTidiedAreKept() = runBlocking<Unit> {
        val db = Room.inMemoryDatabaseBuilder(context, BobbeeDatabase::class.java).build()
        val lists = db.onlinePlaylists()
        val id = lists.insertPlaylist(OnlinePlaylistEntity(name = "Busy", created = 1))
        coroutineScope {
            val tidying = launch(Dispatchers.IO) { while (isActive) db.online().forgetUnsaved(emptyList()) }
            for (i in 0 until 200) lists.addSongs(id, listOf(row("s$i")))
            tidying.cancelAndJoin()
        }
        assertEquals(200, lists.items(id).first().size)
        assertEquals(200, db.online().byPaths((0 until 200).map { "yt:s$it" }).size)
        db.close()
    }

    /** The queue's list of songs to keep can be any length (SQLite before Android 12 takes 999 values at most). */
    @Test fun aHugeQueueDoesntBreakTheTidying() = runBlocking<Unit> {
        val db = Room.inMemoryDatabaseBuilder(context, BobbeeDatabase::class.java).build()
        val songs = db.online()
        songs.remember(listOf(row("queued"), row("gone"), row("inSavedQueue")))
        db.keeping().insertSavedQueue(SavedQueueEntity(name = "Q", created = 1, paths = "/m/a.mp3\nyt:inSavedQueue", index = 0))
        val keep = (0 until 40_000).map { "yt:other$it" } + "yt:queued"
        songs.forgetUnsaved(keep)
        assertEquals(setOf("yt:queued", "yt:inSavedQueue"), songs.byPaths(listOf("yt:queued", "yt:gone", "yt:inSavedQueue")).map { it.path }.toSet())
        db.close()
    }
}
