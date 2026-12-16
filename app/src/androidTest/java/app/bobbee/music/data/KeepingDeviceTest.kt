package app.bobbee.music.data

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Backup, restore and relink against a real database and real files, on the device. */
@RunWith(AndroidJUnit4::class)
class KeepingDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val settings = SettingsRepository(context, CoroutineScope(Dispatchers.Default))
    private fun db() = Room.inMemoryDatabaseBuilder(context, BobbeeDatabase::class.java).build()

    @Test fun backupRestoresIntoAnEmptyLibraryWithoutDoubling() = runBlocking {
        val source = db()
        val k = source.keeping()
        k.insertListens(listOf(ListenEntity(path = "/m/a.mp3", timestamp = 1), ListenEntity(path = "/m/a.mp3", timestamp = 2), ListenEntity(path = "/m/b.mp3", timestamp = 3)))
        k.upsertMeta(listOf(TrackMetaEntity("/m/a.mp3", liked = true, rating = 5)))
        val pid = k.insertPlaylist(PlaylistEntity(name = "Road", created = 42))
        k.insertPlaylistItems(listOf(PlaylistItemEntity(playlistId = pid, path = "/m/b.mp3", position = 0), PlaylistItemEntity(playlistId = pid, path = "/m/a.mp3", position = 1)))
        k.insertVibes(listOf(VibeEntity("/m/a.mp3", "happy", 1)))
        val file = File(context.cacheDir, "bobbee-test-backup.json").apply { delete() }
        val uri = Uri.fromFile(file)
        assertEquals(3, Keeping(context, source, settings).backup(uri).getOrThrow())

        val target = db()
        val keeping = Keeping(context, target, settings)
        val first = keeping.restore(uri).getOrThrow()
        assertEquals(3, first.listens)
        assertEquals(1, first.playlists)
        assertEquals(3, target.keeping().listens().size)
        assertEquals(listOf("/m/b.mp3", "/m/a.mp3"), target.keeping().playlistItems().map { it.path })
        assertEquals(true, target.keeping().meta().single().liked)
        assertEquals("happy", target.keeping().vibes().single().vibe)

        // Restoring the same backup again adds nothing.
        val again = keeping.restore(uri).getOrThrow()
        assertEquals(0, again.listens)
        assertEquals(0, again.playlists)
        assertEquals(3, target.keeping().listens().size)
        source.close()
        target.close()
        file.delete()
        Unit
    }

    /**
     * The old app's backups carry its YouTube page: songs among the listens, likes, playlists, vibes and saved queues, and
     * the page's own lists. All of that is left out, and everything else in the same backup comes across.
     */
    @Test fun youTubeSongsAndListsAreLeftOutAndTheRestComesAcross() = runBlocking {
        val backup = """
            {"app":"Bobbee","format":1,"exportedAt":1763900000000,
             "listens":[["/m/a.mp3",1],["yt:heard",2],["/m/b.mp3",3]],
             "meta":[{"path":"/m/a.mp3","liked":true,"rating":5},{"path":"yt:saved","liked":true,"rating":4}],
             "playlists":[{"name":"Road","created":42,"paths":["/m/b.mp3","yt:listed","/m/a.mp3"]}],
             "vibes":[["/m/a.mp3","happy",1],["yt:heard","happy",2]],
             "savedQueues":[{"name":"Mixed","created":43,"paths":["yt:heard","/m/a.mp3","/m/b.mp3"],"index":1},
                            {"name":"Online only","created":44,"paths":["yt:heard"],"index":0}],
             "youtubeSongs":[{"path":"yt:saved","title":"saved","artist":"A","album":"","durationMs":1000,"thumbUrl":null,"savedAt":5},
                             {"path":"yt:heard","title":"heard","artist":"A","album":"","durationMs":1000,"thumbUrl":null,"savedAt":null}],
             "youtubePlays":[["yt:heard",7]],
             "youtubePlaylists":[{"name":"YouTube mix","created":9,"source":null,"paths":["yt:heard","yt:saved"]}]}
        """.trimIndent()
        val file = File(context.cacheDir, "bobbee-test-backup-yt.json").apply { writeText(backup) }
        val uri = Uri.fromFile(file)
        val target = db()
        val restored = Keeping(context, target, settings).restore(uri).getOrThrow()

        // What was restored counts only what came in.
        assertEquals(Triple(2, 1, 1), Triple(restored.listens, restored.playlists, restored.vibes))
        val k = target.keeping()
        assertEquals(listOf("/m/a.mp3", "/m/b.mp3"), k.listens().map { it.path }.sorted())
        assertEquals(Triple("/m/a.mp3", true, 5), k.meta().single().let { Triple(it.path, it.liked, it.rating) })
        assertEquals(listOf("Road"), k.playlists().map { it.name })
        assertEquals(listOf("/m/b.mp3", "/m/a.mp3"), k.playlistItems().sortedBy { it.position }.map { it.path })
        assertEquals("/m/a.mp3" to "happy", k.vibes().single().let { it.path to it.vibe })
        // A queue keeps its own songs and its place among them; one with nothing else left isn't kept.
        assertEquals(Triple("Mixed", "/m/a.mp3\n/m/b.mp3", 0), k.savedQueues().single().let { Triple(it.name, it.paths, it.index) })
        // And nothing reached the YouTube page's tables.
        assertEquals(0, target.online().saved().first().size)
        assertEquals(0, target.online().byPaths(listOf("yt:saved", "yt:heard", "yt:listed")).size)
        assertEquals(0, target.online().recentPlays(10).first().size)
        assertEquals(0, target.onlinePlaylists().playlists().first().size)
        target.close()
        file.delete()
        Unit
    }

    /** A restore that fails partway changes nothing: it's one transaction. */
    @Test fun aRestoreThatFailsPartwayLeavesEverythingAsItWas() = runBlocking {
        val source = db()
        source.keeping().insertListens(listOf(ListenEntity(path = "/m/a.mp3", timestamp = 1)))
        val pid = source.keeping().insertPlaylist(PlaylistEntity(name = "Road", created = 42))
        source.keeping().insertPlaylistItems(listOf(PlaylistItemEntity(playlistId = pid, path = "/m/a.mp3", position = 0)))
        val file = File(context.cacheDir, "bobbee-test-backup-fail.json").apply { delete() }
        val uri = Uri.fromFile(file)
        Keeping(context, source, settings).backup(uri).getOrThrow()

        val target = db()
        val keeping = Keeping(context, target, settings)
        // Fails after the listens and playlists are in, before the vibes and the rest.
        keeping.restoreStep = { if (it == "playlists") error("cut off") }
        assertEquals(true, keeping.restore(uri).isFailure)
        assertEquals(0, target.keeping().listens().size)
        assertEquals(0, target.keeping().playlists().size)
        assertEquals(0, target.keeping().playlistItems().size)
        // And then it can be restored in full.
        keeping.restoreStep = null
        assertEquals(1 to 1, keeping.restore(uri).getOrThrow().let { it.listens to it.playlists })
        assertEquals(1, target.keeping().listens().size)
        assertEquals(listOf("/m/a.mp3"), target.keeping().playlistItems().map { it.path })
        source.close()
        target.close()
        file.delete()
        Unit
    }

    /** A playlist renamed here isn't brought back as a second one by restoring the same backup again. */
    @Test fun aRenamedPlaylistIsntDoubledByRestoringAgain() = runBlocking {
        val source = db()
        val pid = source.keeping().insertPlaylist(PlaylistEntity(name = "Road", created = 42))
        source.keeping().insertPlaylistItems(listOf(PlaylistItemEntity(playlistId = pid, path = "/m/a.mp3", position = 0)))
        val file = File(context.cacheDir, "bobbee-test-backup-rename.json").apply { delete() }
        val uri = Uri.fromFile(file)
        Keeping(context, source, settings).backup(uri).getOrThrow()

        val target = db()
        val keeping = Keeping(context, target, settings)
        val first = keeping.restore(uri).getOrThrow()
        assertEquals(1, first.playlists)
        target.openHelper.writableDatabase.execSQL("UPDATE playlists SET name = 'Road trip'")
        val again = keeping.restore(uri).getOrThrow()
        assertEquals(0, again.playlists)
        assertEquals(listOf("Road trip"), target.keeping().playlists().map { it.name })
        source.close()
        target.close()
        file.delete()
        Unit
    }

    @Test fun relinkMovesEverythingTogether() = runBlocking {
        val db = db()
        val k = db.keeping()
        k.insertListens(listOf(ListenEntity(path = "/old/a.mp3", timestamp = 1)))
        k.upsertMeta(listOf(TrackMetaEntity("/old/a.mp3", liked = true)))
        val pid = k.insertPlaylist(PlaylistEntity(name = "P", created = 1))
        k.insertPlaylistItems(listOf(PlaylistItemEntity(playlistId = pid, path = "/old/a.mp3", position = 0)))
        k.insertVibes(listOf(VibeEntity("/old/a.mp3", "chill", 1)))
        k.insertSavedQueue(SavedQueueEntity(name = "Q", created = 1, paths = "/old/a.mp3\n/x.mp3", index = 0))
        k.relink(mapOf("/old/a.mp3" to "/new/a.mp3"))
        assertEquals(listOf("/new/a.mp3"), k.listens().map { it.path })
        assertEquals(listOf("/new/a.mp3"), k.meta().map { it.path })
        assertEquals(listOf("/new/a.mp3"), k.playlistItems().map { it.path })
        assertEquals(listOf("/new/a.mp3"), k.vibes().map { it.path })
        assertEquals("/new/a.mp3\n/x.mp3", k.savedQueues().single().paths)
        db.close()
    }
}
