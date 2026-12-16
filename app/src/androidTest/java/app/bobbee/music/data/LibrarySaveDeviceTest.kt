package app.bobbee.music.data

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import android.provider.MediaStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.bobbee.music.BobbeeApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.jaudiotagger.tag.FieldKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Saving a song's tags puts a copy in its place, which Android then has as a new file: from Android 11 on blank until
 * it's scanned, and on some versions added today. In the library it's the same song throughout. Needs the permissions
 * to read music and to change files (all-files access from Android 11 on).
 */
@RunWith(AndroidJUnit4::class)
class LibrarySaveDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val graph = (context.applicationContext as BobbeeApp).graph
    private val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "library-save-test")
    private val db = Room.inMemoryDatabaseBuilder(context, BobbeeDatabase::class.java).build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var shortest = 0

    @Before fun start() = runBlocking<Unit> {
        assumeTrue("no file access", TagWriter.hasFileAccess(context))
        dir.deleteRecursively()
        dir.mkdirs()
        // The test's songs are a second long.
        shortest = graph.settings.current().minTrackSeconds
        graph.settings.update { it.copy(minTrackSeconds = 0) }
    }

    @After fun tidy() = runBlocking<Unit> {
        scope.cancel()
        val songs = dir.listFiles().orEmpty().toList()
        dir.deleteRecursively()
        if (songs.isNotEmpty()) scan(songs)
        graph.settings.update { it.copy(minTrackSeconds = shortest) }
        db.close()
        // Of a test that failed: they'd be kept for a while, with the folder gone.
        notes().forEach { it.delete() }
    }

    /** What's noted of saves of the test's songs until Android has read them ([SongCopies]). */
    private fun notes(): List<File> = File(context.noBackupFilesDir, "saving").listFiles().orEmpty().filter { n -> runCatching { dir.path in n.readText() }.getOrDefault(false) }

    private fun scan(files: List<File>) {
        val left = CountDownLatch(files.size)
        MediaScannerConnection.scanFile(context, files.map { it.path }.toTypedArray(), null) { _, _ -> left.countDown() }
        assertTrue("scanned", left.await(60, TimeUnit.SECONDS))
    }

    /** [n] songs in the Music folder, each with its own title, that Android knows about. */
    private suspend fun songs(n: Int): List<File> {
        val songs = List(n) { i ->
            val kind = listOf("mp3", "flac", "m4a", "ogg")[i % 4]
            val made = File(context.cacheDir, "made.$kind")
            InstrumentationRegistry.getInstrumentation().context.assets.open("tags/tiny.$kind").use { from -> made.outputStream().use { from.copyTo(it) } }
            TagWriter.write(context, made.path, TagFields(title = "Saved song $i", artist = "Anon", album = "Album ${i / 4}"), keepFileDate = false).getOrThrow()
            File(dir, "song-$i.$kind").also { made.copyTo(it); made.delete() }
        }
        scan(songs)
        return songs
    }

    private fun library() = LibraryRepository(context, scope, graph.settings, db).also { it.start() }

    private fun Library.mine() = tracks.filter { it.path.startsWith(dir.path) }.associateBy { it.path }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 30_000
        while (!condition()) {
            check(System.currentTimeMillis() < until) { "Timed out waiting for $what" }
            Thread.sleep(50)
        }
    }

    /** Those of the test's songs that Android hasn't read since they were saved. */
    private fun unread(): List<String> = context.contentResolver.query(
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Audio.Media.DATA),
        "${MediaStore.Audio.Media.DATA} LIKE ? AND ${MediaStore.Audio.Media.DATE_MODIFIED} IS NULL", arrayOf("${dir.path}/%"), null,
    )!!.use { c -> List(c.count) { c.moveToNext(); c.getString(0) } }

    @Test fun songsStayAsTheyWereWhileTheirTagsAreSaved() = runBlocking<Unit> {
        val songs = songs(40)
        val library = library()
        waitFor("the songs") { library.library.value.mine().size == songs.size }
        val was = library.library.value.mine()
        // Android's dates are in seconds.
        delay(2_100)
        val wrong = ConcurrentLinkedQueue<String>()
        var most = 0
        scope.launch {
            library.library.collect { l ->
                val now = l.mine()
                (now.keys - was.keys).forEach { wrong += "$it appeared" }
                for ((path, song) in was) {
                    val s = now[path]
                    if (s == null) wrong += "${song.title} isn't there"
                    else if (s.id != song.id || s.title != song.title || s.durationMs != song.durationMs || s.dateAdded != song.dateAdded) wrong += "$song became $s"
                }
            }
        }
        val scans = scope.launch { var n = 0; while (isActive) { library.rescan(full = n++ % 4 == 3); most = maxOf(most, unread().size) } }
        for (f in songs) TagWriter.edit(context, f.path) { TagWriter.set(it, FieldKey.MOOD, "calm"); true }.getOrThrow()
        TagWriter.settle(context, songs.map { f -> f.path to TagWriter.writeForUndo(context, f.path, TagWriter.read(f.path)!!.copy(track = "7"), keepFileDate = true).getOrThrow().date })
        waitFor("Android to read them") { unread().isEmpty() && notes().isEmpty() }
        scans.cancel()
        library.rescan()
        library.rescan(full = true)
        assertEquals(emptyList<String>(), wrong.distinct())
        assertEquals("their new numbers are in", setOf(7), library.library.value.mine().values.map { it.trackNumber }.toSet())
        val restarted = library()
        waitFor("the songs after a restart") { restarted.library.value.mine().size == songs.size }
        restarted.rescan(full = true)
        assertEquals(was.mapValues { it.value.dateAdded }, restarted.library.value.mine().mapValues { it.value.dateAdded })
        android.util.Log.i("LibrarySave", "at most $most songs unread by Android at a time")
    }

    @Test fun aSaveTheAppWasStoppedRightAfterIsScannedAtTheNextStart() = runBlocking<Unit> {
        val songs = songs(4)
        fun save(copies: SongCopies) = songs.forEach { f -> SongSave.open(f).run { TagWriter.set(tag, FieldKey.MOOD, "calm${copies.hashCode()}"); commit(copies) } }
        save(SongCopies.of(context))
        assertEquals(4, notes().size)
        SongCopies.forget()
        TagWriter.replayDates(context)
        assertEquals(emptyList<String>(), unread())
        assertEquals(0, notes().size)
        // Another of these apps, which hasn't been opened again since.
        val library = library()
        waitFor("the songs") { library.library.value.mine().size == 4 }
        val was = library.library.value.mine()
        save(SongCopies("app.other", null))
        library.rescan()
        assertEquals(was.keys, library.library.value.mine().keys)
        waitFor("Android to read them") { unread().isEmpty() }
        library.rescan()
        assertEquals(was.mapValues { it.value.title to it.value.dateAdded }, library.library.value.mine().mapValues { it.value.title to it.value.dateAdded })
    }

    @Test fun aSongThatLeftAndCameBackIsNew() = runBlocking<Unit> {
        val song = songs(1).single()
        val library = library()
        waitFor("the song") { library.library.value.mine().size == 1 }
        val was = library.library.value.mine().values.single().dateAdded
        val away = File(context.cacheDir, song.name)
        song.copyTo(away, overwrite = true)
        song.delete()
        scan(listOf(song))
        library.rescan()
        assertEquals(0, library.library.value.mine().size)
        delay(2_100)
        away.copyTo(song)
        away.delete()
        scan(listOf(song))
        library.rescan()
        assertTrue(library.library.value.mine().values.single().dateAdded > was)
    }

    /** When a file last changed shows what its size and date don't, and our own saves one after another aren't taken for another app's. */
    @Test fun aChangeToTheSoundAloneIsNoticedAndOurOwnSavesAreNot() = runBlocking<Unit> {
        val songs = songs(4)
        repeat(5) { round ->
            for (song in songs) {
                val open = SongSave.open(song)
                TagWriter.set(open.tag, FieldKey.MOOD, "noticed $round")
                val before = Seen.changed(song)
                assertTrue("${song.name}: no change time on this storage", before != null)
                val date = song.lastModified()
                delay(50)
                RandomAccessFile(song, "rw").use { f -> f.seek(f.length() - 1); val last = f.read(); f.seek(f.length() - 1); f.write(last xor 1) }
                song.setLastModified(date)
                val theirs = song.readBytes()
                val refused = runCatching { open.commit(SongCopies.of(context)) }.exceptionOrNull()
                assertTrue("$round ${song.name}: $refused, $before then ${Seen.changed(song)}", refused is SongChanged)
                assertTrue(song.name, theirs.contentEquals(song.readBytes()))
            }
        }
        val date = 1_577_836_800_000L
        for (song in songs) song.setLastModified(date)
        for (song in songs) repeat(25) { i ->
            TagWriter.edit(context, song.path) { TagWriter.set(it, FieldKey.MOOD, "calm $i"); true }.getOrThrow()
            assertEquals("${song.name} keeps its date", date, song.lastModified())
            TagWriter.writeForUndo(context, song.path, TagWriter.read(song.path)!!.copy(album = "Again $i"), keepFileDate = true).getOrThrow()
        }
        TagWriter.settle(context, songs.map { it.path to date })
        waitFor("Android to read them") { unread().isEmpty() && notes().isEmpty() }
    }
}
