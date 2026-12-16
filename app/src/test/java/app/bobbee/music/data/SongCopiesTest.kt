package app.bobbee.music.data

import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.logging.Level
import java.util.logging.Logger
import kotlin.concurrent.thread
import kotlin.random.Random

/** Bobbee, Bobbee+ and the Nightly can all be saving in one folder: no song may end up as another, or empty, or lose its sound. */
class SongCopiesTest {
    private val root = File(System.getProperty("java.io.tmpdir"), "copies-${System.nanoTime()}")
    private val dir = File(root, "music").apply { mkdirs() }
    private val plain = SongCopies("app.bobbee.music", File(root, "plain/saving"))
    private val plus = SongCopies("app.bobbee.music.plus", File(root, "plus/saving"))

    init { Logger.getLogger("org.jaudiotagger").level = Level.OFF }

    @After fun tidy() { root.deleteRecursively() }

    /** A song of its own [seed], big enough that saving it takes a moment. */
    private fun song(name: String, seed: Int, size: Int = 600_000) = File(dir, name).apply {
        writeBytes(M4aFiles.build(M4aFiles.Plan(listOf(M4aFiles.item("©nam", "Song $seed"), M4aFiles.item("©ART", "One", "Two")), indexFirst = true)) + M4aFiles.box("mdat", Random(seed).nextBytes(size)))
    }

    private fun sound(b: ByteArray) = runCatching { M4aFiles.audio(b).map { it.contentHashCode() } }.getOrNull()

    private fun save(f: File, copies: SongCopies, key: FieldKey, value: String) {
        val song = SongSave.open(f)
        song.tag.setField(key, value)
        song.commit(copies)
    }

    private fun tag(f: File, key: FieldKey): String = AudioFileIO.read(f).tag.getFirst(key)

    private fun names(folder: File) = folder.list().orEmpty().sorted()

    /** The songs each app has saved, once Android has read them again. */
    private fun scanned() = listOf(plain to "plain", plus to "plus").forEach { (app, folder) ->
        // Here both are in one process, which two apps never are.
        app.scanned(app.unscanned(dir.listFiles()!!.map { it.path }).keys.filter { it in names(File(root, "$folder/saving")) })
    }

    /** With one copy name for all, 8 songs of 300 ended up holding the other one. */
    @Test fun `two apps saving in one folder never swap songs`() {
        val songs = listOf(song("a.m4a", 1) to plain, song("b.m4a", 2) to plus)
        val was = songs.map { sound(it.first.readBytes()) }
        val wrong = ArrayList<String>()
        songs.mapIndexed { n, (file, copies) ->
            thread {
                repeat(100) { i ->
                    runCatching { save(file, copies, FieldKey.ALBUM, "album $i") }.onFailure { synchronized(wrong) { wrong += "$n, $i: $it" } }
                    val now = file.readBytes()
                    if (sound(now) != was[n] || M4aFiles.values(now, "©alb") != listOf("album $i")) synchronized(wrong) { wrong += "$n, $i: not its own" }
                }
            }
        }.forEach { it.join() }
        scanned()
        assertEquals(emptyList<String>(), wrong)
        assertEquals(listOf("a.m4a", "b.m4a"), names(dir))
        assertEquals(emptyList<String>(), names(File(root, "plain/saving")) + names(File(root, "plus/saving")))
    }

    /** 21 songs of 400 came out as empty files. */
    @Test fun `something that removes the copy never costs the song`() {
        val file = song("c.m4a", 3)
        val was = sound(file.readBytes())
        val run = AtomicBoolean(true)
        val removed = AtomicInteger()
        val remover = thread {
            val r = Random(5)
            while (run.get()) for (f in dir.listFiles().orEmpty()) if (f.name.startsWith(".")) { Thread.sleep(r.nextLong(0, 8)); if (f.delete()) removed.incrementAndGet() }
        }
        var saved = 0
        repeat(200) { i ->
            val ok = runCatching { save(file, plain, FieldKey.ALBUM, "album $i") }.isSuccess
            if (ok) saved++
            assertEquals("round $i", was, sound(file.readBytes()))
            if (ok) assertEquals("album $i", tag(file, FieldKey.ALBUM))
        }
        run.set(false)
        remover.join()
        assertTrue("removed $removed, saved $saved", removed.get() > 20 && saved > 20)
        assertEquals(listOf("c.m4a"), names(dir))
    }

    @Test fun `two apps saving the same song leave its sound and other tags`() {
        val file = song("d.m4a", 4, 200_000)
        val was = sound(file.readBytes())
        val other = AtomicInteger()
        listOf(plain to FieldKey.ALBUM, plus to FieldKey.COMPOSER).map { (copies, key) ->
            thread {
                repeat(150) { i -> runCatching { save(file, copies, key, "$i") }.onFailure { if (it !is SongChanged) { other.incrementAndGet(); println(it) } } }
            }
        }.forEach { it.join() }
        assertEquals(was, sound(file.readBytes()))
        assertEquals(listOf("One", "Two"), M4aFiles.values(file.readBytes(), "©ART"))
        assertEquals("the only trouble is the other one having been there first", 0, other.get())
        assertEquals(listOf("d.m4a"), names(dir))
    }

    @Test fun `a copy that's gone, or isn't what was checked, never takes the song's place`() {
        val file = song("e.m4a", 5, 1000)
        val was = file.readBytes()
        fun replace(check: (File) -> Unit) = plain.of(file).use { c -> c.file.writeBytes(ByteArray(500) { 1 }); c.replace(Seen.reading(file, {}) { _, end -> listOf(0L..end) }.second) { check(c.file) } }
        for ((what, check) in listOf<Pair<String, (File) -> Unit>>(
            "gone" to { it.delete() }, "emptied" to { it.writeBytes(ByteArray(0)) }, "longer" to { it.appendBytes(ByteArray(1)) }, "made again" to { it.delete(); it.createNewFile() },
        )) {
            try {
                replace(check)
                fail("$what was let through")
            } catch (_: java.io.IOException) {
            }
            assertArrayEquals(what, was, file.readBytes())
            assertEquals(what, listOf("e.m4a"), names(dir))
        }
        replace {}
        assertEquals(500, file.length())
    }

    @Test fun `a song something else has changed meanwhile is left as that made it`() {
        val file = song("f.m4a", 6, 1000)
        val date = file.lastModified()
        save(file, plain, FieldKey.ALBUM, "aaaa")
        file.setLastModified(date)
        val mine = SongSave.open(file)
        mine.tag.setField(FieldKey.ALBUM, "bbbb")
        // As Bobbee+ would: the same size, and the date put back.
        val size = file.length()
        save(file, plus, FieldKey.ALBUM, "cccc")
        file.setLastModified(date)
        assertEquals(size, file.length())
        try {
            mine.commit(plain)
            fail("the other app's change was lost")
        } catch (_: SongChanged) {
        }
        assertEquals("cccc", tag(file, FieldKey.ALBUM))
        assertEquals(listOf("f.m4a"), names(dir))
    }

    /** Another app's save that landed while ours was still reading was overwritten, and ours said it worked. */
    @Test fun `a song saved by another app while it's being read is noticed`() {
        val f = song("a.m4a", 1)
        save(f, plain, FieldKey.ALBUM, "Same length 1")
        val theirs = File(root, "theirs.m4a").apply { writeBytes(f.readBytes()) }
        save(theirs, plus, FieldKey.ALBUM, "Same length 2")
        assertEquals(f.length(), theirs.length())
        for (before in listOf(true, false)) {
            val swapped = theirs.copyTo(File(root, "swapped.m4a"), overwrite = true).apply { setLastModified(f.lastModified()) }
            Thread.sleep(20)
            fun swap() { java.nio.file.Files.move(swapped.toPath(), f.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE) }
            val (_, seen) = Seen.reading(f, { r -> if (before) swap(); Mp4Layout.read(r).also { if (!before) swap() } }) { l, _ -> listOf(l.index) }
            assertFalse("$before", seen.still())
        }
    }

    @Test fun `a song whose sound alone was changed, with its size and date put back, is noticed`() {
        val f = song("a.m4a", 1)
        val (_, seen) = Seen.reading(f, Mp4Layout::read) { l, _ -> listOf(l.index) }
        assertTrue(seen.still())
        val date = f.lastModified()
        Thread.sleep(20)
        java.io.RandomAccessFile(f, "rw").use { it.seek(f.length() - 100); it.write(ByteArray(50)) }
        f.setLastModified(date)
        assertFalse(seen.still())
    }

    @Test fun `saving one song over and over isn't mistaken for another app's doing`() {
        val f = song("a.m4a", 1, 20_000)
        repeat(300) { i ->
            val date = 1_577_836_800_000L
            f.setLastModified(f.lastModified())
            save(f, plain, FieldKey.ALBUM, "album ${i % 7}")
            f.setLastModified(date)
        }
        assertEquals("album ${299 % 7}", tag(f, FieldKey.ALBUM))
    }

    /** The date put back on the song after a save made another app's second try fail as well. */
    @Test fun `a song that keeps its date has it all along, and nothing touches it after a save`() {
        val f = song("a.m4a", 1, 20_000)
        val date = 1_577_836_800_000L
        f.setLastModified(date)
        val stop = AtomicBoolean()
        val others = java.util.Collections.synchronizedSet(HashSet<Long>())
        val watch = thread { while (!stop.get()) f.lastModified().let { if (it != date) others += it } }
        repeat(100) { i ->
            val copies = SongCopies("app.bobbee.music", File(root, "plain/saving"), date)
            save(f, copies, FieldKey.ALBUM, "album ${i % 7}")
            assertFalse(copies.dateRefused)
        }
        stop.set(true)
        watch.join()
        assertEquals(emptySet<Long>(), others)
        // The other app looks while the first one saves: its second try is sure to work.
        val theirs = SongSave.open(f).apply { tag.setField(FieldKey.ALBUM, "theirs") }
        Thread.sleep(20)
        save(f, SongCopies("app.bobbee.music", null, date), FieldKey.ARTIST, "ours")
        try { theirs.commit(plus); fail("ours was lost") } catch (_: SongChanged) {}
        save(f, plus, FieldKey.ALBUM, "theirs")
        assertEquals("ours" to "theirs", tag(f, FieldKey.ARTIST) to tag(f, FieldKey.ALBUM))
    }

    @Test fun `only what this app left behind is cleared`() {
        val file = song("g.m4a", 7, 1000)
        // Left as they'd be by a stop: never closed, and not known to this run.
        fun left(copies: SongCopies): File = copies.of(file).file.also { it.writeBytes(ByteArray(9)) }
        val mine = left(plain)
        val theirs = left(plus)
        val busy = plain.of(file)
        val named = listOf(".app.bobbee.music-saving-1.m4a", ".app.bobbee.music-saving-.m4a", ".bobbee-saving.m4a", "app.bobbee.music-saving-" + "0".repeat(32) + ".m4a").map { n -> File(dir, n).apply { writeBytes(ByteArray(3)) } }
        // A note that names something else is never followed.
        File(root, "plain/saving/" + "0".repeat(32)).writeText(named[0].path)
        File(root, "plain/saving/" + "1".repeat(32)).writeText(file.path)
        File(root, "plain/saving/" + "2".repeat(32)).writeText(theirs.path)
        File(root, "plain/saving/" + "3".repeat(32)).writeText("")
        plain.clear()
        assertTrue("one being made now stays", mine.exists() && busy.file.exists())
        SongCopies.forget(mine)
        SongCopies.forget(theirs)
        assertEquals(listOf(file.path), plain.clear())
        scanned()
        assertFalse(mine.exists())
        assertTrue(busy.file.exists() && theirs.exists() && file.exists() && named.all { it.exists() })
        assertEquals("the one being made keeps its note", 1, names(File(root, "plain/saving")).size)
        plus.clear()
        scanned()
        assertFalse(theirs.exists())
        busy.close()
        assertEquals((named.map { it.name } + "g.m4a").sorted(), names(dir))
        assertEquals(emptyList<String>(), names(File(root, "plain/saving")) + names(File(root, "plus/saving")))
    }

    /** Until Android has read a song again after a save, it lists it blank, so the next start has to have it read. */
    @Test fun `wherever a save is stopped, the next start tidies up and has the song scanned`() {
        val notes = File(root, "plain/saving")
        fun nextStart(): List<String> { SongCopies.forget(); return plain.clear().also { plain.scanned(plain.unscanned(it).keys) } }
        val file = song("i.m4a", 9, 1000)
        val was = file.readBytes()

        // Between the note and the copy.
        plain.of(file).file.delete()
        assertEquals(listOf(file.path), nextStart())
        assertEquals(listOf("i.m4a") to emptyList<String>(), names(dir) to names(notes))

        // Halfway through the copy.
        plain.of(file).file.writeBytes(was.copyOf(500))
        assertEquals(listOf(file.path), nextStart())
        assertEquals(listOf("i.m4a") to emptyList<String>(), names(dir) to names(notes))
        assertArrayEquals(was, file.readBytes())

        // Just after the copy took the song's place: the note is still there.
        save(file, plain, FieldKey.ALBUM, "Saved")
        assertEquals(1, names(notes).size)
        assertEquals("one this run still sees to isn't touched", emptyList<String>(), plain.clear())
        assertEquals(1, names(notes).size)
        assertEquals(listOf(file.path), nextStart())
        assertEquals(listOf("i.m4a") to emptyList<String>(), names(dir) to names(notes))
        assertEquals("Saved", tag(file, FieldKey.ALBUM))

        // Saved again while Android was reading it: that reading doesn't count for the second save.
        save(file, plain, FieldKey.ALBUM, "Again")
        val first = plain.unscanned(listOf(file.path))
        save(file, plain, FieldKey.ALBUM, "And again")
        plain.scanned(first.keys)
        assertEquals(1, names(notes).size)
        assertEquals(listOf(file.path), nextStart())

        // A save that didn't work leaves nothing to scan, and a song that's gone isn't scanned.
        runCatching { SongSave.open(file).run { tag.setField(FieldKey.ALBUM, "x"); file.appendBytes(ByteArray(1)); commit(plain) } }
        assertEquals(emptyList<String>(), names(notes))
        file.writeBytes(was)
        save(file, plain, FieldKey.ALBUM, "Last")
        file.delete()
        assertEquals(emptyList<String>(), nextStart())
        assertEquals(emptyList<String>(), names(notes))
    }

    @Test fun `a copy on a card that's out is looked for again`() {
        val card = File(root, "card").apply { mkdirs() }
        val file = song("h.m4a", 8, 1000).copyTo(File(card, "h.m4a"))
        val left = plain.of(file).file
        SongCopies.forget(left)
        val out = File(root, "out")
        assertTrue(card.renameTo(out))
        plain.clear()
        assertTrue(out.renameTo(card) && left.exists())
        plain.scanned(plain.unscanned(plain.clear()).keys)
        assertEquals(listOf("h.m4a"), names(card))
        assertEquals(emptyList<String>(), names(File(root, "plain/saving")))
    }
}
