package app.bobbee.music.data

import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.Tag
import org.jaudiotagger.tag.mp4.field.Mp4TagTextField
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.util.logging.Level
import java.util.logging.Logger

/** Editing a file's tags keeps the values it isn't asked to change, in every format the editor writes. */
class TagValuesTest {
    private val dir = File(System.getProperty("java.io.tmpdir"), "tags-${System.nanoTime()}").apply { mkdirs() }
    private val formats = listOf("mp3", "flac", "ogg", "m4a")
    private val two = listOf("Clara Schumann", "Nellie Melba")

    init { Logger.getLogger("org.jaudiotagger").level = Level.OFF }

    @After fun tidy() { dir.deleteRecursively() }

    private fun song(format: String) = File(dir, "song.$format").apply { writeBytes(File("src/androidTest/assets/tags/tiny.$format").readBytes()) }

    private val copies = SongCopies("app.test", null)

    private fun File.change(change: (Tag) -> Unit): TagUndo? = SongSave.open(this).run { change(tag); commit(copies) }

    private fun File.undo(undo: TagUndo?) = assertTrue(SongSave.open(this).undo(undo!!, copies))

    private fun <T> File.look(look: (Tag) -> T): T = look(SongSave.open(this).tag)

    private fun File.all(key: FieldKey) = look { TagValues.all(it, key) }

    private fun File.edit(change: (TagFields) -> TagFields) = change { TagValues.apply(it, change(TagValues.fields(it))) }

    private fun duet(format: String) = song(format).also { f ->
        f.change { tag ->
            TagValues.apply(tag, TagFields(title = "Flower Duet", artist = "a", album = "Two", genre = "Opera", composer = "Anon", track = "3", trackTotal = "9", disc = "1", discTotal = "2"))
            // The editor only takes a second value where there are two already, so they go in as another app would put them.
            for ((key, values) in listOf(FieldKey.ARTIST to two, FieldKey.GENRE to listOf("Opera", "Lieder"), FieldKey.COMPOSER to listOf("Anon", "Trad."))) {
                tag.deleteField(key)
                values.forEach { if (format == "m4a" && key == FieldKey.GENRE) tag.addField(Mp4TagTextField("©gen", it)) else tag.addField(key, it) }
            }
        }
    }

    @Test fun `changing the album keeps the other artists, genres and composers`() {
        for (format in formats) {
            val f = duet(format)
            assertEquals(format, two, f.all(FieldKey.ARTIST))
            f.edit { it.copy(album = "Edited") }
            assertEquals(format, "Edited", f.look { TagValues.fields(it).album })
            assertEquals(format, two, f.all(FieldKey.ARTIST))
            assertEquals(format, listOf("Opera", "Lieder"), f.all(FieldKey.GENRE))
            assertEquals(format, listOf("Anon", "Trad."), f.all(FieldKey.COMPOSER))
        }
    }

    @Test fun `several values are edited in one line`() {
        for (format in formats) {
            val f = duet(format)
            assertEquals(format, "Clara Schumann; Nellie Melba", f.look { TagValues.fields(it).artist })
            f.edit { it.copy(artist = "Clara Schumann;Nellie Melba; Anon;") }
            assertEquals(format, two + "Anon", f.all(FieldKey.ARTIST))
            f.edit { it.copy(artist = "Nellie Melba") }
            assertEquals(format, listOf("Nellie Melba"), f.all(FieldKey.ARTIST))
            // One value is one value, whatever is in it.
            f.edit { it.copy(artist = "Clara; Nellie") }
            assertEquals(format, listOf("Clara; Nellie"), f.all(FieldKey.ARTIST))
            f.edit { it.copy(artist = "") }
            assertEquals(format, emptyList<String>(), f.all(FieldKey.ARTIST))
        }
    }

    @Test fun `undo puts every value back`() {
        for (format in formats) {
            val f = duet(format)
            val before = f.look { TagValues.fields(it) to TagValues.several(it) }
            val undo = f.edit { TagFields(title = "Other", artist = "Anon") }
            assertEquals(format, emptyList<String>(), f.all(FieldKey.GENRE))
            f.undo(undo)
            assertEquals(format, before, f.look { TagValues.fields(it) to TagValues.several(it) })
            assertEquals(format, two, f.all(FieldKey.ARTIST))
        }
    }

    @Test fun `changing the track number keeps the number of tracks, and the other way round`() {
        for (format in formats) {
            val f = duet(format)
            f.edit { it.copy(track = "4", discTotal = "3") }
            f.look { t -> TagValues.fields(t).let { assertEquals(format, listOf("4", "9", "1", "3"), listOf(it.track, it.trackTotal, it.disc, it.discTotal)) } }
            f.edit { it.copy(track = "", discTotal = "") }
            f.look { t -> TagValues.fields(t).let { assertEquals(format, listOf("9", "1"), listOf(it.trackTotal, it.disc)) } }
            // "3/12" is kept by the formats that can.
            runCatching { f.edit { it.copy(track = "3/12", trackTotal = "") } }
        }
    }

    @Test fun `a number the file can't hold is refused, and nothing is written`() {
        for ((format, track) in listOf("m4a" to "3/12", "m4a" to "abc", "mp3" to "abc")) {
            val f = duet(format)
            val bytes = f.readBytes()
            try {
                f.edit { it.copy(album = "Edited", track = track) }
                fail("$format took $track")
            } catch (e: TagRefused) {
                assertEquals(FieldKey.TRACK to track, e.key to e.value)
            }
            assertTrue(format, bytes.contentEquals(f.readBytes()))
        }
        // Numbers written another way are fine, and a FLAC can say anything.
        duet("mp3").let { f -> f.edit { it.copy(track = "07") }; assertEquals(7, f.look { TagValues.fields(it).track }.toInt()) }
        duet("flac").let { f -> f.edit { it.copy(track = "A1") }; assertEquals("A1", f.look { TagValues.fields(it).track }) }
    }

    /** An MP3's comments or lyrics, read without the app's code: language, name, text. */
    private fun File.words(id: String) = Frames.read(readBytes()).filter { it.id == id }.map { f ->
        val wide = f.body[0].toInt() in 1..2
        val rest = String(f.body, 4, f.body.size - 4, if (wide) Charsets.UTF_16 else Charsets.ISO_8859_1).replace("\uFEFF", "").split('\u0000')
        listOf(String(f.body, 1, 3), rest[0], rest[1])
    }

    private fun words(id: String, language: String, name: String, text: String) =
        Frames.Frame(id, byteArrayOf(0) + language.toByteArray() + name.toByteArray() + 0 + text.toByteArray())

    private fun mp3(vararg frames: Frames.Frame, version: Int = 3) = song("mp3").apply {
        val sound = readBytes().let { it.copyOfRange(Frames.size(it), it.size) }
        writeBytes(Frames.build(version, frames.toList()) + sound)
    }

    private val volume = listOf("eng", "iTunNORM", " 00000123 00000456")
    private val numbers = listOf("eng", "iTunSMPB", " 00000000 00000210")

    @Test fun `only a comment without a name is shown and changed`() {
        val f = mp3(words("COMM", volume[0], volume[1], volume[2]), words("COMM", numbers[0], numbers[1], numbers[2]))
        assertEquals("", f.look { TagValues.fields(it).comment })
        f.edit { it.copy(album = "Edited") }
        assertEquals(listOf(volume, numbers), f.words("COMM"))
        f.edit { it.copy(comment = "a note") }
        assertEquals("a note", f.look { TagValues.fields(it).comment })
        assertEquals(setOf(volume, numbers), f.words("COMM").filter { it[1] != "" }.toSet())
        assertEquals(listOf("a note"), f.words("COMM").filter { it[1] == "" }.map { it[2] })
        f.edit { it.copy(comment = "another note") }
        assertEquals(listOf("another note"), f.words("COMM").filter { it[1] == "" }.map { it[2] })
        f.edit { it.copy(comment = "") }
        assertEquals(setOf(volume, numbers), f.words("COMM").toSet())
        f.undo(f.edit { it.copy(comment = "a note") })
        assertEquals(setOf(volume, numbers), f.words("COMM").toSet())
    }

    @Test fun `comments and lyrics keep their language and name, through an edit and its undo`() {
        for (version in 3..4) for (id in listOf("COMM", "USLT")) {
            val (name, other) = if (id == "COMM") "" to "deu" else "Sung" to "ces"
            fun TagFields.with(v: String) = if (id == "COMM") copy(comment = v) else copy(lyrics = v)
            fun TagFields.shown() = if (id == "COMM") comment else lyrics
            val had = listOf(listOf("fra", name, "Au clair"), listOf(other, "", "Der Mond"))
            for (after in listOf("", "By the light")) {
                val f = mp3(*had.map { words(id, it[0], it[1], it[2]) }.toTypedArray(), version = version)
                assertEquals("Au clair", f.look { TagValues.fields(it).shown() })
                val undo = f.edit { it.with(after) }
                assertEquals(listOf(listOf("fra", name, after)).filter { after != "" } + had.drop(1), f.words(id))
                f.undo(undo)
                assertEquals(had, f.words(id))
            }
        }
    }

    @Test fun `changing the first of several comments leaves the others`() {
        for (format in listOf("flac", "ogg", "m4a")) {
            val f = song(format)
            f.change { tag -> tag.deleteField(FieldKey.COMMENT); listOf("one", "two").forEach { tag.addField(FieldKey.COMMENT, it) } }
            assertEquals(format, "one", f.look { TagValues.fields(it).comment })
            f.edit { it.copy(comment = "three") }
            assertEquals(format, listOf("three", "two"), f.all(FieldKey.COMMENT))
            val undo = f.edit { it.copy(comment = "") }
            assertEquals(format, listOf("two"), f.all(FieldKey.COMMENT))
            f.undo(undo)
            assertEquals(format, listOf("three", "two"), f.all(FieldKey.COMMENT))
        }
    }

    @Test fun `an MP3 with only the old kind of tag keeps what it said`() {
        val f = song("mp3")
        // Without its new kind of tag, whose length is in bytes 6 to 9, seven bits each.
        val bytes = f.readBytes().let { b -> b.copyOfRange(10 + (6..9).fold(0) { n, i -> n * 128 + b[i] }, b.size) }
        fun p(s: String, n: Int) = s.toByteArray().copyOf(n)
        f.writeBytes(bytes + "TAG".toByteArray() + p("Danny Boy", 30) + p("Fred Weatherly", 30) + p("Songs", 30) + p("1910", 4) + ByteArray(31))
        assertEquals("Fred Weatherly", f.look { TagValues.fields(it).artist })
        f.edit { f.look { t -> TagValues.fields(t) }.copy(album = "Edited") }
        f.look { t -> TagValues.fields(t).let { assertEquals(listOf("Danny Boy", "Fred Weatherly", "Edited", "1910"), listOf(it.title, it.artist, it.album, it.year)) } }
    }
}
