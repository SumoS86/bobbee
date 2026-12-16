package app.bobbee.music.data

import org.jaudiotagger.tag.FieldKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

/** A change to a song's vibes changes just those in its file, whatever another app put there or took out. */
class VibeSaveTest {
    private val root = File(System.getProperty("java.io.tmpdir"), "vibes-${System.nanoTime()}")
    private val dir = File(root, "music").apply { mkdirs() }
    private val copies = SongCopies("app.test", null)

    init { TagWriter.prepareLibrary() }

    @After fun tidy() { root.deleteRecursively() }

    private fun tiny(format: String) = File("src/androidTest/assets/tags/tiny.$format").readBytes()
    private val sound = tiny("mp3").let { it.copyOfRange(Frames.size(it), it.size) }

    /** A song in each format, and an MP3 with each version of its tags. */
    private fun songs(): List<File> {
        val mp3s = (2..4).map { v ->
            File(dir, "v$v.mp3").apply { writeBytes(Frames.build(v, listOf(Frames.Frame(if (v == 2) "TT2" else "TIT2", byteArrayOf(0) + "Greensleeves".toByteArray()))) + sound) }
        }
        return mp3s + listOf("flac", "ogg", "m4a").map { File(dir, "a.$it").apply { writeBytes(tiny(it)) } }
    }

    private fun moods(f: File) = TagValues.all(SongSave.open(f).tag, FieldKey.MOOD)
    private fun vibes(f: File) = VibeTag.parse(moods(f)).toSet()

    /** Another program's [values], each as its own. */
    private fun mood(f: File, vararg values: String) {
        SongSave.open(f).run {
            runCatching { tag.deleteField(FieldKey.MOOD) }
            values.forEach { tag.addField(FieldKey.MOOD, it) }
            commit(copies)
        }
    }

    /** One of our apps: its own list and notes, over the same files. */
    private inner class App(name: String) {
        private val own = File(root, name).apply { mkdirs() }
        var notes = VibeNotes(own)
        val list = HashMap<String, LinkedHashSet<String>>()
        fun of(f: File) = list[f.path].orEmpty().toSet()

        fun put(vibe: String, vararg on: File) {
            val v = Vibes.normalize(vibe)!!
            on.forEach { list.getOrPut(it.path) { LinkedHashSet() } += v }
            notes.put(on.associate { it.path to setOf(v) })
        }

        fun takeOff(vibe: String, vararg off: File) {
            notes.takeOff(off.map { it.path }, vibe)
            off.forEach { list[it.path]?.remove(vibe) }
        }

        fun deleteVibe(vibe: String) = takeOff(vibe, *list.filterValues { vibe in it }.keys.map(::File).toTypedArray())

        fun rename(from: String, to: String) {
            val on = list.filterValues { from in it }.keys.map(::File).toTypedArray()
            takeOff(from, *on)
            put(to, *on)
        }

        fun save(works: Boolean = true) {
            for (path in notes.paths()) {
                val noted = notes.of(path)
                if (!works) continue
                SongSave.open(File(path)).run { if (VibeTag.save(tag, list[path].orEmpty(), noted)) commit(copies) }
                notes.done(noted)
            }
        }

        /** Reads a song's tags again, as after it has changed, or all of them when the setting is turned on. */
        fun read(f: File, at: Long = System.currentTimeMillis() + 1) {
            vibes(f).filter { notes.takes(f.path, it, at) }.forEach { list.getOrPut(f.path) { LinkedHashSet() } += it }
        }

        fun turnOn(songs: List<File>) {
            songs.forEach { f ->
                read(f)
                val missing = of(f) - vibes(f)
                if (missing.isNotEmpty()) notes.put(mapOf(f.path to missing))
            }
            save()
        }

        fun restart() { notes = VibeNotes(own) }
    }

    private fun each(check: (File, App, App) -> Unit) = songs().forEach { f -> check(f, App("one-${f.name}"), App("two-${f.name}")) }

    @Test fun `a vibe from each of two apps, and both stay`() = each { f, one, two ->
        one.put("One", f); one.save()
        two.put("two", f); two.save()
        assertEquals(f.name, setOf("one", "two"), vibes(f))
        one.put("three", f); one.save()
        assertEquals(f.name, setOf("one", "two", "three"), vibes(f))
        assertEquals(f.name, listOf("one; two; three"), moods(f))
    }

    @Test fun `a vibe one app takes off stays out of the file when the other saves`() = each { f, one, two ->
        one.put("one", f); one.save()
        two.read(f)
        two.put("two", f); two.save()
        assertEquals(f.name, setOf("one", "two"), two.of(f))
        one.takeOff("one", f); one.save()
        assertEquals(f.name, setOf("two"), vibes(f))
        two.put("three", f); two.save()
        assertEquals(f.name, setOf("two", "three"), vibes(f))
        one.read(f)
        assertEquals(f.name, setOf("two", "three"), one.of(f))
    }

    @Test fun `renaming a vibe, or deleting it, reaches every file and stays`() {
        val songs = songs()
        val one = App("one"); val two = App("two")
        one.put("rainy day", *songs.toTypedArray()); one.put("calm", *songs.toTypedArray()); one.save()
        songs.forEach { two.read(it) }
        one.rename("rainy-day", "wet"); one.save()
        songs.forEach { assertEquals(it.name, setOf("calm", "wet"), vibes(it)) }
        songs.forEach { two.read(it) }
        two.put("new", *songs.toTypedArray()); two.save()
        songs.forEach { assertEquals(it.name, setOf("calm", "wet", "new"), vibes(it)) }
        one.deleteVibe("calm"); one.save()
        songs.forEach { assertEquals(it.name, setOf("wet", "new"), vibes(it)); one.read(it); assertEquals(setOf("wet", "new"), one.of(it)) }
        one.deleteVibe("wet"); one.deleteVibe("new"); one.save()
        songs.forEach { assertEquals(it.name, emptyList<String>(), moods(it)) }
    }

    @Test fun `a removal that couldn't be saved is remembered after a restart`() = each { f, one, _ ->
        one.put("one", f); one.put("two", f); one.save()
        one.takeOff("one", f)
        one.save(works = false)
        one.restart()
        // Read again before it's saved: it doesn't come back.
        one.read(f)
        assertEquals(f.name, setOf("two"), one.of(f))
        one.save()
        assertEquals(f.name, setOf("two"), vibes(f))
        assertEquals(f.name, emptyList<String>(), one.notes.paths())
        // Somebody puts it there anew: that's a vibe like any other.
        mood(f, "two; one")
        one.restart()
        one.read(f)
        assertEquals(f.name, setOf("one", "two"), one.of(f))
    }

    @Test fun `a vibe that couldn't be saved is remembered as well, and Undo takes a removal back`() = each { f, one, two ->
        one.put("one", f)
        one.save(works = false)
        one.restart()
        two.put("two", f); two.save()
        one.save()
        assertEquals(f.name, setOf("one", "two"), vibes(f))
        one.takeOff("one", f)
        one.put("one", f)
        one.restart()
        one.save()
        assertEquals(f.name, setOf("one", "two"), vibes(f))
    }

    @Test fun `tags read before a vibe was taken off don't bring it back`() {
        val f = songs().first()
        val one = App("one")
        one.put("one", f); one.save()
        val before = System.currentTimeMillis()
        one.takeOff("one", f)
        assertFalse(one.notes.takes(f.path, "one", before))
        one.save()
        assertFalse(one.notes.takes(f.path, "one", before))
        assertTrue(one.notes.takes(f.path, "one", System.currentTimeMillis() + 1))
        one.put("one", f)
        assertTrue(one.notes.takes(f.path, "one", before))
    }

    @Test fun `a change made while a save runs keeps its note`() {
        val notes = VibeNotes(root)
        notes.put(mapOf("/m/a.mp3" to setOf("one", "two")))
        val saving = notes.of("/m/a.mp3")
        notes.takeOff(listOf("/m/a.mp3"), "one")
        notes.done(saving)
        for (n in listOf(notes, VibeNotes(root))) assertEquals(listOf("one" to false), n.of("/m/a.mp3").map { it.vibe to it.put })
    }

    @Test fun `notes outlast a restart for songs with any name, and for a year where the song isn't there`() {
        val names = listOf("/m/a\tb.mp3", "/m/line\nbreak.mp3", "/m/ünï – 音楽.mp3", " ")
        VibeNotes(root, 1000).run { put(names.associateWith { setOf("one") }, 1000); takeOff(names, "two", 1000) }
        val back = VibeNotes(root, 1000 + VibeNotes.KEEP_MISSING_MS)
        assertEquals(names, back.paths())
        for (n in names) assertEquals(listOf("one" to true, "two" to false), back.of(n).map { it.vibe to it.put })
        assertEquals(emptyList<String>(), VibeNotes(root, 1001 + VibeNotes.KEEP_MISSING_MS).paths())
        back.done(names.flatMap { back.of(it) })
        assertEquals(emptyList<String>(), root.list()!!.filter { "notes" in it })
        File(root, "vibes-to-save.notes").writeText("not\u0000a\tnote\u0000+\tx\tone\t/m/a.mp3")
        assertEquals(emptyList<String>(), VibeNotes(root).paths())
    }

    @Test fun `case and spacing don't make a vibe twice`() = each { f, one, _ ->
        mood(f, "Rainy Day,  CALM ")
        one.read(f)
        assertEquals(f.name, setOf("rainy-day", "calm"), one.of(f))
        one.put("rainy   day", f); one.put("#Calm", f); one.save()
        assertEquals(f.name, setOf("rainy-day", "calm"), vibes(f))
        one.put("new", f); one.save()
        assertEquals(f.name, listOf("rainy-day", "calm", "new"), VibeTag.parse(moods(f)))
        one.takeOff("rainy-day", f); one.save()
        assertEquals(f.name, setOf("calm", "new"), vibes(f))
    }

    /** A long one is cut, and a dash where it's cut isn't there when it's read back. */
    @Test fun `a vibe reads back as it was written`() {
        val random = Random(4)
        val letters = "abé ß-_#İΣς1٣字́.🙂 ".toList()
        repeat(20_000) {
            val v = Vibes.normalize(String(CharArray(random.nextInt(60)) { letters[random.nextInt(letters.size)] })) ?: return@repeat
            assertEquals(v, Vibes.normalize(v))
            assertEquals(listOf(v), VibeTag.parse(listOf(VibeTag.format(listOf(v)))))
        }
        assertEquals("a".repeat(31), Vibes.normalize("a".repeat(31) + " b"))
    }

    @Test fun `what another program wrote stays as it's written`() = each { f, one, two ->
        val long = "Something to play at the end of a very long day, ♥♥♥ / Energetic"
        mood(f, long)
        one.put("chill", f); one.save()
        assertEquals(f.name, listOf("$long; chill"), moods(f))
        one.takeOff("chill", f); one.save()
        assertEquals(f.name, listOf(long), moods(f))
        one.read(f)
        one.takeOff("energetic", f); one.save()
        assertEquals(f.name, listOf("Something to play at the end of a very long day, ♥♥♥"), moods(f))
        // Each as its own value, if the program wrote them so.
        mood(f, "Happy", "Late Night", "!!!")
        val apart = moods(f)
        assertEquals(f.name, setOf("happy", "late-night"), vibes(f))
        two.put("chill", f); two.save()
        assertEquals(f.name, if (apart.size == 1) listOf(apart[0] + "; chill") else apart + "chill", moods(f))
        two.takeOff("late-night", f); two.save()
        assertEquals(f.name, setOf("happy", "chill"), vibes(f))
        assertTrue(f.name, moods(f).any { "!!!" in it })
    }

    @Test fun `turning it on merges`() = each { f, one, two ->
        mood(f, "Energetic")
        one.list[f.path] = linkedSetOf("one", "both")
        one.turnOn(listOf(f))
        assertEquals(f.name, listOf("Energetic; one; both"), moods(f))
        assertEquals(f.name, setOf("energetic", "one", "both"), one.of(f))
        two.list[f.path] = linkedSetOf("two", "both")
        two.turnOn(listOf(f))
        assertEquals(f.name, setOf("energetic", "one", "both", "two"), vibes(f))
        assertEquals(f.name, vibes(f), two.of(f))
    }

    /** Copied over again from a computer, say, without its vibes: they all go back in with the next change. */
    @Test fun `a song that has lost all its vibes gets them back`() = each { f, one, _ ->
        val was = f.readBytes()
        one.put("one", f); one.put("two", f); one.save()
        f.writeBytes(was)
        one.put("three", f); one.save()
        assertEquals(f.name, setOf("one", "two", "three"), vibes(f))
    }

    @Test fun `the change, worked out`() {
        fun changed(values: List<String>, ours: String, put: String = "", off: String = "") = VibeTag.changed(values, ours.split(' ').filter { it.isNotEmpty() }, put.split(' ').filter { it.isNotEmpty() }, off.split(' ').filter { it.isNotEmpty() })
        assertEquals(listOf("a"), changed(emptyList(), "a", put = "a"))
        assertEquals(emptyList<String>(), changed(listOf("a"), "", off = "a"))
        assertEquals(listOf("b/ c"), changed(listOf("a; b/ c"), "", off = "a"))
        assertEquals(listOf("a; c"), changed(listOf("a/b; c"), "", off = "b"))
        assertEquals(listOf("A b; c , d"), changed(listOf("A b / E; c , d"), "", off = "e"))
        assertEquals(listOf("a"), changed(listOf("a; B"), "", off = "b"))
        assertEquals(listOf("a; b"), changed(listOf("a; "), "a b", put = "b"))
        assertEquals(listOf("A", "x"), changed(listOf("A", "b", "x"), "", off = "b"))
        // Noted as taken off and then put back: it stays.
        assertEquals(listOf("a"), changed(listOf("a"), "a", off = "a"))
        // Noted as put on, and taken off since with the setting off: it isn't written.
        assertEquals(listOf("b"), changed(listOf("b"), "", put = "a"))
        assertEquals(listOf("a\u0000b"), changed(listOf("a\u0000b"), "a b"))
        assertEquals(listOf(" A ,; "), changed(listOf(" A ,; "), "", off = "b"))
    }
}
