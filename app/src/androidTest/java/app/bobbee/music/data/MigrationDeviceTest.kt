package app.bobbee.music.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The database's newest migrations, on the device. A current database is turned back into an older version (the newer
 * tables dropped, the version set back), with data in an existing table; opening it again runs the migrations, after
 * which Room checks every table against the app's entities, so a migration that doesn't match fails here.
 */
@RunWith(AndroidJUnit4::class)
class MigrationDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "migration-test.db"

    @Test fun version5MigratesToVersion6KeepingItsData() = runBlocking<Unit> {
        context.deleteDatabase(name)
        val created = BobbeeDatabase.create(context, name)
        created.listens().insert(ListenEntity(path = "/m/a.mp3", timestamp = 1))
        created.openHelper.writableDatabase.apply {
            execSQL("DROP TABLE `online_tracks`")
            execSQL("DROP TABLE `hidden`")
            execSQL("DROP TABLE `online_plays`")
            version = 5
        }
        created.close()

        val migrated = BobbeeDatabase.create(context, name)
        // Opening runs the migration and Room's schema check.
        assertEquals(1, migrated.keeping().listens().size)
        migrated.online().remember(listOf(OnlineTrackEntity("yt:abc", "Song", "Artist", "", 1000, null, savedAt = null)))
        migrated.online().setSaved("yt:abc", 42)
        assertEquals(listOf("yt:abc"), migrated.online().saved().first().map { it.path })
        migrated.close()
        context.deleteDatabase(name)
    }

    @Test fun version6MigratesToVersion7KeepingItsData() = runBlocking<Unit> {
        context.deleteDatabase(name)
        val created = BobbeeDatabase.create(context, name)
        created.listens().insert(ListenEntity(path = "/m/a.mp3", timestamp = 1))
        created.openHelper.writableDatabase.apply {
            execSQL("DROP TABLE `hidden`")
            execSQL("DROP TABLE `online_plays`")
            version = 6
        }
        created.close()

        val migrated = BobbeeDatabase.create(context, name)
        assertEquals(1, migrated.keeping().listens().size)
        migrated.hidden().add(listOf(HiddenEntity(HiddenEntity.SONG, "/m/a.mp3", 5), HiddenEntity(HiddenEntity.ARTIST, "kite", 6)))
        assertEquals(listOf("kite", "/m/a.mp3"), migrated.hidden().all().first().map { it.key })
        // Relinking a moved file carries its hidden mark along.
        migrated.keeping().relink(mapOf("/m/a.mp3" to "/m/b.mp3"))
        assertEquals(setOf("kite", "/m/b.mp3"), migrated.hidden().list().map { it.key }.toSet())
        migrated.close()
        context.deleteDatabase(name)
    }

    @Test fun version7MigratesToVersion8KeepingItsData() = runBlocking<Unit> {
        context.deleteDatabase(name)
        val created = BobbeeDatabase.create(context, name)
        created.listens().insert(ListenEntity(path = "/m/a.mp3", timestamp = 1))
        created.online().remember(listOf(OnlineTrackEntity("yt:abc", "Song", "Artist", "", 1000, null, savedAt = 9)))
        created.openHelper.writableDatabase.apply {
            execSQL("DROP TABLE `online_plays`")
            version = 7
        }
        created.close()

        val migrated = BobbeeDatabase.create(context, name)
        assertEquals(1, migrated.keeping().listens().size)
        assertEquals(listOf("yt:abc"), migrated.online().saved().first().map { it.path })
        migrated.online().played(OnlineTrackEntity("yt:abc", "Song", "Artist", "", 1000, null, savedAt = null), 10)
        assertEquals(listOf("yt:abc"), migrated.online().recentPlays(5).first().map { it.track.path })
        // Playing a saved song leaves it saved.
        assertEquals(listOf("yt:abc"), migrated.online().saved().first().map { it.path })
        migrated.close()
        context.deleteDatabase(name)
    }

    @Test fun version8MigratesToVersion9KeepingItsData() = runBlocking<Unit> {
        context.deleteDatabase(name)
        val created = BobbeeDatabase.create(context, name)
        created.listens().insert(ListenEntity(path = "yt:abc", timestamp = 1))
        created.online().played(OnlineTrackEntity("yt:abc", "Song", "Artist", "", 1000, null, savedAt = 9), 5)
        created.openHelper.writableDatabase.apply {
            execSQL("DROP TABLE `online_playlist_items`")
            execSQL("DROP TABLE `online_playlists`")
            version = 8
        }
        created.close()

        val migrated = BobbeeDatabase.create(context, name)
        assertEquals(1, migrated.keeping().listens().size)
        assertEquals(listOf("yt:abc"), migrated.online().saved().first().map { it.path })
        assertEquals(listOf("yt:abc"), migrated.online().recentPlays(5).first().map { it.track.path })
        // The new tables work: a playlist with the saved song in it.
        val playlists = migrated.onlinePlaylists()
        val id = playlists.insertPlaylist(OnlinePlaylistEntity(name = "Mine", created = 1))
        assertEquals(1, playlists.append(id, listOf("yt:abc")))
        assertEquals(listOf("Mine" to 1), playlists.playlists().first().map { it.name to it.count })
        migrated.close()
        context.deleteDatabase(name)
    }

    @Test fun version9MigratesToVersion10KeepingItsData() = runBlocking<Unit> {
        context.deleteDatabase(name)
        val created = BobbeeDatabase.create(context, name)
        val lists = created.onlinePlaylists()
        val id = lists.create(OnlinePlaylistEntity(name = "Mine", created = 1), listOf(OnlineTrackEntity("yt:a", "a", "A", "", 1000, null, null)))
        created.openHelper.writableDatabase.apply {
            execSQL("DROP INDEX `index_online_playlist_items_playlistId_position`")
            version = 9
        }
        created.close()

        // Opening it runs the migration, and Room checks the index is back as the entity declares it.
        val migrated = BobbeeDatabase.create(context, name)
        assertEquals(listOf("yt:a"), migrated.onlinePlaylists().items(id).first().map { it.track.path })
        val indexes = migrated.openHelper.readableDatabase.query("PRAGMA index_list(`online_playlist_items`)").use { c ->
            buildList { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
        }
        assertEquals(true, "index_online_playlist_items_playlistId_position" in indexes)
        migrated.close()
        context.deleteDatabase(name)
    }

    @Test fun youTubeHistoryKeepsItsSongsAndCountsThem() = runBlocking<Unit> {
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, BobbeeDatabase::class.java).build()
        val dao = db.online()
        fun row(id: String) = OnlineTrackEntity("yt:$id", id, "Artist", "", 1000, "t/$id", savedAt = null)
        dao.played(row("a"), 100)
        dao.played(row("b"), 200)
        dao.played(row("a"), 300)
        dao.remember(listOf(row("queued")))
        assertEquals(listOf("yt:a", "yt:b", "yt:a"), dao.recentPlays(10).first().map { it.track.path })
        assertEquals(listOf(300L, 200L, 100L), dao.recentPlays(10).first().map { it.timestamp })
        assertEquals(listOf("yt:a" to 2, "yt:b" to 1), dao.topPlays(0, 10).first().map { it.track.path to it.count })
        assertEquals(listOf("yt:a" to 1), dao.topPlays(250, 10).first().map { it.track.path to it.count })
        // Songs in the history are kept after they leave the queue; others aren't.
        dao.forgetUnsaved(emptyList())
        assertEquals(setOf("yt:a", "yt:b"), dao.byPaths(listOf("yt:a", "yt:b", "yt:queued")).map { it.path }.toSet())
        dao.clearPlays()
        assertEquals(0, dao.recentPlays(10).first().size)
        dao.forgetUnsaved(emptyList())
        assertEquals(0, dao.byPaths(listOf("yt:a", "yt:b")).size)
        db.close()
    }
}
