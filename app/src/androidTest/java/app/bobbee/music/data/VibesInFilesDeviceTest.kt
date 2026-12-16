package app.bobbee.music.data

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.bobbee.music.BobbeeApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * "Save vibes in song files", on in two apps with the same songs. Each is the app's own code with its own lists and
 * notes. Needs the permissions to read music and to change files (all-files access from Android 11 on).
 */
@RunWith(AndroidJUnit4::class)
class VibesInFilesDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val settings = (context.applicationContext as BobbeeApp).graph.settings
    private val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "vibes-test")
    private val own = File(context.cacheDir, "vibes-test")
    private val apps = ArrayList<App>()
    private var shortest = 0

    private inner class App(name: String) {
        private val notesIn = File(own, name).apply { mkdirs() }
        private val db = Room.inMemoryDatabaseBuilder(context, BobbeeDatabase::class.java).build()
        lateinit var scope: CoroutineScope
        lateinit var notes: VibeNotes
        lateinit var library: LibraryRepository
        lateinit var history: HistoryRepository
        lateinit var files: FileTags

        init { apps += this; start() }

        fun start() {
            // One thread at a time, as on the app's main one.
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
            notes = VibeNotes(notesIn)
            library = LibraryRepository(context, scope, settings, db).also { it.start() }
            val n = notes
            history = HistoryRepository(db, scope, library.library, takingOff = { paths, vibe -> n.takeOff(paths, vibe) })
            files = FileTags(context, scope, db, settings, library, notes).also { it.start() }
        }

        fun stop() = scope.cancel()
        fun close() { stop(); db.close() }
        fun list(f: File) = runBlocking { db.vibes().of(f.path) }.toSet()
        fun saved() = waitFor("the vibes to be saved") { Thread.sleep(300); notes.paths().isEmpty() }
    }

    @Before fun start() = runBlocking<Unit> {
        assumeTrue("no file access", TagWriter.hasFileAccess(context))
        dir.deleteRecursively(); own.deleteRecursively()
        dir.mkdirs()
        shortest = settings.current().minTrackSeconds
        settings.update { it.copy(minTrackSeconds = 0, vibesInFiles = false) }
    }

    @After fun tidy() = runBlocking<Unit> {
        settings.update { it.copy(minTrackSeconds = shortest, vibesInFiles = false) }
        apps.forEach { it.close() }
        val songs = dir.listFiles().orEmpty().toList()
        dir.deleteRecursively(); own.deleteRecursively()
        if (songs.isNotEmpty()) scan(songs)
    }

    private fun scan(files: List<File>) {
        val left = CountDownLatch(files.size)
        MediaScannerConnection.scanFile(context, files.map { it.path }.toTypedArray(), null) { _, _ -> left.countDown() }
        assertTrue("scanned", left.await(60, TimeUnit.SECONDS))
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 30_000
        while (!condition()) {
            check(System.currentTimeMillis() < until) { "Timed out waiting for $what" }
            Thread.sleep(50)
        }
    }

    /** A song of each kind; the first two with moods of another program's. */
    private fun songs(): List<File> = runBlocking {
        val songs = listOf("mp3", "flac", "m4a", "ogg", "mp3").mapIndexed { i, kind ->
            val f = File(context.cacheDir, "made-$i.$kind")
            InstrumentationRegistry.getInstrumentation().context.assets.open("tags/tiny.$kind").use { from -> f.outputStream().use { from.copyTo(it) } }
            TagWriter.write(context, f.path, TagFields(title = "Song $i", artist = "Anon"), keepFileDate = false).getOrThrow()
            if (i < 2) TagWriter.edit(context, f.path) { TagWriter.set(it, FieldKey.MOOD, "Late Evening, Energetic"); true }.getOrThrow()
            File(dir, "song-$i.$kind").also { f.copyTo(it); f.delete() }
        }
        scan(songs)
        songs
    }

    private fun moods(f: File) = TagValues.all(SongSave.open(f).tag, FieldKey.MOOD)
    private fun vibes(f: File) = VibeTag.parse(moods(f)).toSet()

    /** Two apps that have the songs, each with a vibe of its own on them, and then the setting turned on. */
    private fun two(songs: List<File>): Pair<App, App> {
        val one = App("one"); val two = App("two")
        for (a in listOf(one, two)) waitFor("the songs") { songs.all { it.path in a.library.library.value.byPath } }
        one.history.addVibe(songs.map { it.path }, "one")
        two.history.addVibe(songs.map { it.path }, "two")
        waitFor("the vibes") { songs.all { "one" in one.list(it) && "two" in two.list(it) } }
        one.files.setVibesInFiles(true)
        two.files.setVibesInFiles(true)
        // Each in its own time, the second perhaps without having read what the first wrote.
        waitFor("both to be through") { listOf(one, two).all { it.files.status.value.note != null } }
        songs.forEachIndexed { i, f -> assertEquals(f.name, setOf("one", "two") + if (i < 2) setOf("late-evening", "energetic") else emptySet(), vibes(f)) }
        return one to two
    }

    @Test fun eachKeepsWhatTheOtherWrote() {
        val songs = songs()
        val (one, two) = two(songs)
        assertTrue(moods(songs[0]).single().startsWith("Late Evening, Energetic; "))
        one.history.addVibe(songs.map { it.path }, "three"); Thread.sleep(300); one.saved()
        for (f in songs) assertTrue(f.name, vibes(f).containsAll(setOf("one", "two", "three")))
        // Taken off in one app, it stays out when the other saves.
        songs.forEach { one.history.removeVibe(it.path, "one") }; Thread.sleep(300); one.saved()
        for (f in songs) assertTrue(f.name, "one" !in vibes(f) && vibes(f).containsAll(setOf("two", "three")))
        two.history.addVibe(songs.map { it.path }, "four"); Thread.sleep(300); two.saved()
        for (f in songs) assertTrue("${f.name} ${moods(f)}", "one" !in vibes(f) && vibes(f).containsAll(setOf("two", "three", "four")))
        // Renamed and deleted.
        one.history.renameVibe("three", "Number 3"); Thread.sleep(300); one.saved()
        for (f in songs) assertTrue("${f.name} ${moods(f)}", "three" !in vibes(f) && vibes(f).containsAll(setOf("two", "number-3", "four")))
        two.history.deleteVibe("two"); two.history.deleteVibe("four"); Thread.sleep(300); two.saved()
        for (f in songs) assertTrue("${f.name} ${moods(f)}", vibes(f).none { it in setOf("one", "two", "three", "four") } && "number-3" in vibes(f))
        // Read again from the start, neither has back what it took off.
        runBlocking { for (a in listOf(one, two)) a.library.retagged(songs.map { it.path }) }
        waitFor("the second to have the first's") { songs.all { "number-3" in two.list(it) } }
        for (f in songs) assertTrue(f.name, one.list(f).none { it in setOf("one", "three") } && two.list(f).none { it in setOf("two", "four") })
    }

    @Test fun whatCouldntBeSavedIsSavedAtTheNextStart() {
        val songs = songs()
        val (one, _) = two(songs)
        // Away for a moment, as on a card that's out.
        val away = songs.associateWith { File(own, it.name) }
        fun move(there: Boolean) = away.forEach { (f, a) -> val (from, to) = if (there) f to a else a to f; from.copyTo(to); to.setLastModified(from.lastModified()); from.delete() }
        move(there = true)
        one.history.deleteVibe("one")
        one.history.addVibe(songs.map { it.path }, "late")
        Thread.sleep(3000)
        assertEquals(songs.map { it.path }.toSet(), one.notes.paths().toSet())
        one.stop()
        move(there = false)
        scan(songs)
        for (f in songs) assertTrue(f.name, "one" in vibes(f) && "late" !in vibes(f))
        one.start()
        one.saved()
        for (f in songs) assertTrue("${f.name} ${moods(f)}", "one" !in vibes(f) && vibes(f).containsAll(setOf("two", "late")))
        runBlocking { one.library.retagged(songs.map { it.path }) }
        Thread.sleep(2000)
        for (f in songs) assertTrue(f.name, "one" !in one.list(f))
    }
}
