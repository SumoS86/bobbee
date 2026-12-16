package app.bobbee.music.data

import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.Tag
import org.jaudiotagger.tag.images.ArtworkFactory
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The editor shows what's in a song, says so where it can't, and Undo puts back just what an edit changed.
 *
 * Where jaudiotagger stopped reading a tag halfway, the editor showed blanks for what came after. A save
 * wrote all of it properly, and its Undo then put the blanks "back": the title, the artist and the cover were gone.
 */
class TagUndoTest {
    private val root = File(System.getProperty("java.io.tmpdir"), "undo-${System.nanoTime()}")
    private val dir = File(root, "music").apply { mkdirs() }
    private val copies = SongCopies("app.test", null)

    init { TagWriter.prepareLibrary() }

    @After fun tidy() { root.deleteRecursively() }

    private fun tiny(format: String) = File("src/androidTest/assets/tags/tiny.$format").readBytes()
    private fun song(name: String, bytes: ByteArray) = File(dir, name).apply { writeBytes(bytes) }
    private fun open(f: File) = SongSave.open(f)
    private fun shows(f: File) = TagValues.fields(open(f).tag)
    private fun covers(f: File) = open(f).tag.artworkList.map { it.binaryData.toList() }
    private fun save(f: File, change: (Tag) -> Unit): TagUndo? = open(f).run { change(tag); commit(copies) }
    private fun edit(f: File, change: (TagFields) -> TagFields) = save(f) { fields(it, change) }
    private fun undo(f: File, undo: TagUndo?) = open(f).undo(undo!!, copies)

    private fun fields(tag: Tag, change: (TagFields) -> TagFields) = TagValues.apply(tag, change(TagValues.fields(tag)))
    private fun vibe(tag: Tag, vibes: String) { runCatching { tag.deleteField(FieldKey.MOOD) }; TagWriter.set(tag, FieldKey.MOOD, vibes) }
    private fun rate(tag: Tag, stars: Int) = TagWriter.set(tag, FieldKey.RATING, RatingTag.toFile(stars, true))
    private fun cover(tag: Tag, bytes: ByteArray?) {
        runCatching { tag.deleteArtworkField() }
        if (bytes != null) tag.setField(tag.createField(ArtworkFactory.getNew().apply { binaryData = bytes; mimeType = "image/jpeg"; pictureType = 3 }))
    }

    private val every = mapOf<String, (Tag) -> Unit>(
        "a composer" to { t -> fields(t) { it.copy(composer = "New") } },
        "an album" to { t -> fields(t) { it.copy(album = "Other") } },
        "no title" to { t -> fields(t) { it.copy(title = "") } },
        "every field" to { t -> fields(t) { TagFields("T", "A", "B", "C", "Folk", "1999", "7", "9", "1", "2", "D", "90", "note", "la la", "t", "a", "b", "c") } },
        "no fields" to { t -> fields(t) { TagFields() } },
        "another cover" to { t -> cover(t, ByteArray(300) { 9 }) },
        "no cover and another artist" to { t -> cover(t, null); fields(t) { it.copy(artist = "Other") } },
    )

    // MP3s

    private val mp3 = tiny("mp3").let { it.copyOfRange(Frames.size(it), it.size) }
    private val jpeg = byteArrayOf(-1, -40, -1, -32) + ByteArray(20_000) { (it * 31).toByte() }

    private fun frame(id: String, vararg body: Any, flags: Int = 0) = Frames.Frame(id, body.fold(ByteArray(0)) { all, b -> all + when (b) { is Int -> byteArrayOf(b.toByte()); is String -> b.toByteArray(Charsets.ISO_8859_1); else -> b as ByteArray } }, flags)
    private fun text(id: String, value: String) = frame(id, 0, value)
    private val picture = frame("APIC", 0, "image/jpeg\u0000", 3, 0, jpeg)
    private val names = listOf(text("TIT2", "Greensleeves"), text("TPE1", "Trad."), text("TALB", "Airs"))
    private val named = TagFields(title = "Greensleeves", artist = "Trad.", album = "Airs")

    private class Mp3(val what: String, val bytes: ByteArray, val shown: TagFields, val covers: Int = 1, val unseen: Set<FieldKey> = emptySet(), val vibes: List<String> = emptyList())

    private fun mp3(what: String, version: Int, frames: List<Frames.Frame>, shown: TagFields = named, covers: Int = 1, unseen: Set<FieldKey> = emptySet(), vibes: List<String> = emptyList(), otherSizes: Boolean = false) =
        Mp3("2.$version with $what", Frames.build(version, frames, otherSizes = otherSizes) + mp3, shown, covers, unseen, vibes)

    /** Each of these stopped jaudiotagger, or was shown as if it weren't there. */
    private val odd: List<Mp3> = buildList {
        for (version in 3..4) {
            add(mp3("the other version's sizes", version, listOf(picture) + names, otherSizes = true))
            add(mp3("the other version's sizes and the cover last", version, listOf(text("TCOP", "c".repeat(200))) + names + picture, otherSizes = true))
            // In front, so that everything is after them.
            val stops = listOf(
                frame("COMR", 0, "USD1\u000020301231shop\u0000", 0, "seller\u0000about\u0000"), frame("RBUF", 0, 1, 0, 1, 0, 0, 0, 0), frame("EQUA", 16, 0, 100, 0, 5),
                frame("XYZ9", 1, 2, 3), frame("RVA2", "x\u0000", 1), frame("COMM", 0, "e"), frame("USLT", 9, "eng\u0000la"), frame("POPM", "who"), text("TS2 ", "Sorted").takeIf { version == 3 },
            )
            for (s in stops.filterNotNull()) {
                val hides = when (s.id) { "COMM" -> FieldKey.COMMENT; "USLT" -> FieldKey.LYRICS; else -> null }
                add(mp3("a ${s.id.trim()} first", version, listOf(s) + names + picture, if (s.id == "TS2 ") named.copy(albumArtistSort = "Sorted") else named, unseen = setOfNotNull(hides)))
            }
            add(mp3("a cover that can't be read", version, listOf(frame("APIC", 0, "image")) + names, covers = 0, unseen = setOf(FieldKey.COVER_ART)))
            add(mp3("a locked composer", version, listOf(frame("TCOM", 1, 5, 6, 7, flags = if (version == 3) 0x40 else 4)) + names + picture, unseen = setOf(FieldKey.COMPOSER)))
            add(mp3("a name in letters that aren't any", version, listOf(frame("TCOM", 9, "Anon")) + names + picture, unseen = setOf(FieldKey.COMPOSER)))
            add(mp3("two artists apart", version, names + text("TPE1", "Anon") + picture, named.copy(artist = "Trad.; Anon")))
            add(mp3("a side for a track", version, names + text("TRCK", "A1/9") + picture, unseen = setOf(FieldKey.TRACK, FieldKey.TRACK_TOTAL)))
            add(mp3("only how many tracks there are", version, names + text("TRCK", "/9") + picture, unseen = setOf(FieldKey.TRACK_TOTAL)))
            add(mp3("vibes by the other version's name", version, names + (if (version == 3) frame("TMOO", 3, "chill\u0000late-night") else frame("TXXX", 3, "MOOD\u0000chill\u0000late-night")) + picture, vibes = listOf("chill", "late-night")))
            add(mp3("vibes in small letters", version, names + frame("TXXX", 0, "mood\u0000chill") + picture, vibes = listOf("chill")))
        }
        val old = listOf(text("TT2 ", "Greensleeves"), text("TP1\u0000", "Trad."), text("TCP ", "1"), frame("PIC\u0000", 0, "JPG", 3, 0, jpeg), text("TAL ", "Airs"), text("TCM ", "Anon"))
        add(mp3("a 2.2 tag's names", 3, old, named.copy(composer = "Anon")))
        add(mp3("a 2.2 tag's names", 4, old, named.copy(composer = "Anon")))
        add(mp3("a 2.4 tag's date", 3, names + text("TDRC", "1580-09-03") + picture, named.copy(year = "1580")))
        add(mp3("a 2.3 tag's year", 4, names + text("TYER", "1580") + picture, named.copy(year = "1580")))
        add(mp3("a broken comment first", 2, listOf(frame("COM", 0, "e"), text("TT2", "Greensleeves"), text("TP1", "Trad."), text("TAL", "Airs"), frame("PIC", 0, "JPG", 3, 0, jpeg)), unseen = setOf(FieldKey.COMMENT)))
        val v1 = ("TAG" + "Greensleeves".padEnd(30, '\u0000') + "Trad.".padEnd(30, '\u0000') + "Airs".padEnd(30, '\u0000') + "1580" + "\u0000".repeat(30) + "P").toByteArray()
        add(Mp3("only an old tag", mp3 + v1, named.copy(year = "1580", genre = "Folk"), covers = 0))
        add(Mp3("no tag", mp3, TagFields(), covers = 0))
    }

    private fun frames(b: ByteArray): List<String>? = if (Frames.size(b) == 0) null else Frames.read(b).map { it.toString() }
    private fun sound(b: ByteArray) = b.drop(Frames.size(b))

    @Test fun `the editor shows every MP3's tags, or says that it can't`() {
        for (song in odd) {
            val f = song("a.mp3", song.bytes)
            assertEquals(song.what, song.shown.copy(genre = ""), shows(f).copy(genre = ""))
            assertEquals(song.what, if (song.covers == 0) emptyList() else listOf(jpeg.toList()), covers(f))
            assertEquals(song.what, song.unseen, open(f).unseen)
            assertEquals(song.what, song.vibes, TagValues.all(open(f).tag, FieldKey.MOOD))
        }
    }

    @Test fun `Undo of any edit leaves an MP3's tag as it was, byte for byte`() {
        for (song in odd) for ((what, change) in every) {
            val f = song("a.mp3", song.bytes)
            val undo = save(f, change) ?: continue
            assertTrue("${song.what}, $what", undo(f, undo))
            val now = f.readBytes()
            assertEquals("${song.what}, $what", frames(song.bytes), frames(now))
            assertEquals("${song.what}, $what", sound(song.bytes), sound(now))
        }
    }

    @Test fun `an edit changes its own frames and no others`() {
        for (song in odd.filter { frames(it.bytes) != null }) {
            val f = song("a.mp3", song.bytes)
            edit(f) { it.copy(composer = "New") }
            assertEquals(song.what, "New", shows(f).composer)
            val composer = setOf("TCOM", "TCM", "TCM ")
            fun others(b: ByteArray) = Frames.read(b).filter { it.id !in composer }.map { it.toString() }
            assertEquals(song.what, others(song.bytes), others(f.readBytes()))
        }
    }

    /** A batch: each song is undone by what its own save did, whatever has been written into it since. */
    @Test fun `vibes and ratings written after an edit stay when it's undone`() {
        val album = odd.mapIndexed { i, song -> song to song("$i.mp3", song.bytes) }
        val undos = album.map { (_, f) -> save(f) { t -> fields(t) { it.copy(album = "Other", genre = "Rock; Dream Pop") }; cover(t, ByteArray(300) { 9 }) } }
        album.forEach { (_, f) -> save(f) { vibe(it, "rainy; calm") }; save(f) { rate(it, 4) } }
        for ((i, pair) in album.withIndex()) {
            val (song, f) = pair
            assertTrue(song.what, undo(f, undos[i]))
            val tag = open(f).tag
            assertEquals(song.what, song.shown.copy(genre = ""), TagValues.fields(tag).copy(genre = ""))
            assertEquals(song.what, if (song.covers == 0) emptyList() else listOf(jpeg.toList()), covers(f))
            assertEquals(song.what, listOf("rainy; calm"), TagValues.all(tag, FieldKey.MOOD))
            assertEquals(song.what, RatingTag.toFile(4, true), tag.getAll(FieldKey.RATING).last { it.isNotBlank() })
            assertEquals(song.what, sound(song.bytes), sound(f.readBytes()))
        }
    }

    /** What a vibe and a rating leave: all that was there, once. */
    @Test fun `a vibe and a rating take the place of the ones before, and of nothing else`() {
        for (song in odd.filter { frames(it.bytes) != null }) {
            val f = song("a.mp3", song.bytes)
            save(f) { vibe(it, "rainy") }
            save(f) { rate(it, 4) }
            fun mood(x: Frames.Frame) = x.id == "TMOO" || (x.id.startsWith("TXX") && "mood" in String(x.body).lowercase())
            val now = Frames.read(f.readBytes())
            assertEquals(song.what, 1, now.count(::mood))
            val before = Frames.read(song.bytes).filter { !mood(it) }.map { it.toString() }
            val (kept, new) = now.filter { !mood(it) }.map { it.toString() }.partition { it in before }
            assertEquals(song.what, before, kept)
            assertTrue("${song.what}: $new", new.single().startsWith("POP"))
        }
    }

    @Test fun `what an edit wrote that has been changed since isn't undone`() {
        val f = song("a.mp3", odd[0].bytes)
        val undo = edit(f) { it.copy(album = "Other", composer = "New") }
        edit(f) { it.copy(album = "Yet another") }
        val was = f.readBytes()
        assertFalse(undo(f, undo))
        assertArrayEquals(was, f.readBytes())
        // Another field is no reason not to.
        val again = edit(f) { it.copy(album = "Last") }
        edit(f) { it.copy(title = "A later title") }
        assertTrue(undo(f, again))
        assertEquals(named.copy(title = "A later title", album = "Yet another", composer = "New"), shows(f))
    }

    @Test fun `nothing changed leaves nothing to undo`() {
        for (song in odd) {
            val f = song("a.mp3", song.bytes)
            assertNull(song.what, edit(f) { it })
            assertArrayEquals(song.what, song.bytes, f.readBytes())
        }
    }

    // The other formats

    /** [was] shows what it should, and any edit and its Undo leave [look] as it was. */
    private fun undoes(what: String, name: String, was: ByteArray, shown: TagFields, unseen: Set<FieldKey> = emptySet(), look: (ByteArray) -> Any) {
        for ((edit, change) in every) {
            val f = song(name, was)
            assertEquals(what, shown to unseen, shows(f) to open(f).unseen)
            // Not every one can hold a cover here, or every field: then it's refused, and as it was.
            val undo = runCatching { save(f, change) }.getOrElse { e -> if (e is TagRefused || "cover" in edit) null else throw AssertionError("$what, $edit", e) }
            if (undo == null) assertArrayEquals("$what, $edit", was, f.readBytes())
            else assertTrue("$what, $edit", undo(f, undo))
            assertEquals("$what, $edit", look(was), look(f.readBytes()))
            assertEquals("$what, $edit", shown, shows(f))
        }
    }

    private fun comments(vararg c: String): ByteArray {
        val all = listOf("maker") + c
        val out = ByteBuffer.allocate(4 + all.sumOf { 4 + it.toByteArray().size }).order(ByteOrder.LITTLE_ENDIAN)
        all.forEachIndexed { i, s -> s.toByteArray().let { out.putInt(it.size).put(it) }; if (i == 0) out.putInt(c.size) }
        return out.array()
    }

    @Test fun `a FLAC's comments and pictures are all shown, or said to be there`() {
        val was = Blocks(tiny("flac"))
        val info = was.blocks.first { it.first == 0 }
        val mine = arrayOf("TITLE=Greensleeves", "ARTIST=Trad.", "ALBUM=Airs")
        fun flac(vararg c: String, pictures: List<ByteArray> = emptyList()) = was.with(listOf(info, 4 to comments(*c)) + pictures.map { 6 to it } + (3 to ByteArray(18)))
        fun look(b: ByteArray) = Blocks(b).let { f -> f.blocks.filter { it.first != 1 }.map { it.first to it.second.contentHashCode() } to f.sound.contentHashCode() }
        // Over 10 MB, it stopped reading.
        undoes("a comment of 10 MB", "a.flac", flac("BIG=" + "x".repeat(10_000_100), *mine), named, look = ::look)
        undoes("other apps' names", "a.flac", flac(*mine, "TOTALTRACKS=9", "DESCRIPTION=a note"), named, setOf(FieldKey.TRACK_TOTAL, FieldKey.COMMENT), ::look)
        val picture = ByteBuffer.allocate(32 + 10 + 5).putInt(3).putInt(10).put("image/jpeg".toByteArray()).putInt(0).putInt(1).putInt(1).putInt(24).putInt(0).putInt(5).put(ByteArray(5) { 7 }).array()
        undoes("a picture that can't be read", "a.flac", flac(*mine, pictures = listOf(byteArrayOf(0, 0, 0, 3, 0, 1), picture)), named, setOf(FieldKey.COVER_ART), ::look)
    }

    @Test fun `an Ogg's comments after a big cover are shown`() {
        val f = song("a.ogg", tiny("ogg"))
        save(f) { t -> t.deleteField(FieldKey.TITLE); t.addField(t.createField(FieldKey.CUSTOM1, "x".repeat(10_000_100))) }
        save(f) { t -> fields(t) { named } }
        fun look(b: ByteArray) = Pages.packets(Pages.read(b)).map { it.contentHashCode() }
        val was = f.readBytes()
        assertEquals(named, shows(f))
        for (album in listOf("Other", "")) {
            val undo = edit(f) { it.copy(album = album, composer = "New") }
            assertEquals(named.copy(album = album, composer = "New"), shows(f))
            assertTrue(undo(f, undo))
            assertEquals(look(was), look(f.readBytes()))
        }
    }

    private fun chunks(head: String, kind: String, order: ByteOrder, vararg parts: Pair<String, ByteArray>): ByteArray {
        val all = parts.fold(kind.toByteArray()) { a, (id, b) -> a + id.toByteArray() + ByteBuffer.allocate(4).order(order).putInt(b.size).array() + b + ByteArray(b.size % 2) }
        return head.toByteArray() + ByteBuffer.allocate(4).order(order).putInt(all.size).array() + all
    }

    private fun parts(b: ByteArray, order: ByteOrder): List<Pair<String, Any>> {
        val r = ByteBuffer.wrap(b).order(order).apply { position(12) }
        return buildList { while (r.hasRemaining()) {
            val id = String(ByteArray(4).also { r.get(it) })
            val part = ByteArray(r.int).also { r.get(it) }
            if (part.size % 2 == 1) r.get()
            add(id to if (id.uppercase() == "ID3 ") frames(part).orEmpty() else part.toList())
        } }
    }

    @Test fun `a WAV's and an AIFF's tags are all shown, or said to be there`() {
        val le = ByteOrder.LITTLE_ENDIAN
        val fmt = "fmt " to ByteBuffer.allocate(16).order(le).putShort(1).putShort(1).putInt(22050).putInt(44100).putShort(2).putShort(16).array()
        val data = "data" to ByteArray(8000) { (it * 7).toByte() }
        fun info(vararg t: Pair<String, String>) = "LIST" to t.fold("INFO".toByteArray()) { a, (id, v) -> a + id.toByteArray() + ByteBuffer.allocate(4).order(le).putInt(v.length).array() + v.toByteArray() + ByteArray(v.length % 2) }
        fun wav(vararg p: Pair<String, ByteArray>) = chunks("RIFF", "WAVE", le, *p)
        val mine = arrayOf("INAM" to "Greensleeves", "IART" to "Trad.", "IPRD" to "Airs")
        undoes("a name with a digit first", "a.wav", wav(fmt, data, info("IAS1" to "eng", *mine)), named) { parts(it, le) }
        undoes("a track by another name", "a.wav", wav(fmt, data, info(*mine, "IPRT" to "3")), named, setOf(FieldKey.TRACK)) { parts(it, le) }
        val id3 = Frames.build(3, listOf(picture) + names, padding = 11, otherSizes = true)
        undoes("the other version's sizes", "a.wav", wav(fmt, data, "id3 " to id3), named) { parts(it, le) }
        undoes("two kinds of tags", "a.wav", wav(fmt, info("INAM" to "Another", "IMUS" to "Anon"), data, "id3 " to id3), named, setOf(FieldKey.COMPOSER)) { parts(it, le) }

        val be = ByteOrder.BIG_ENDIAN
        val comm = "COMM" to ByteBuffer.allocate(18).putShort(1).putInt(4000).putShort(16).put(byteArrayOf(0x40, 0x0D, 0xAC.toByte(), 0x44, 0, 0, 0, 0, 0, 0)).array()
        val ssnd = "SSND" to ByteArray(8) + data.second
        undoes("its own chunks", "a.aiff", chunks("FORM", "AIFF", be, comm, "AUTH" to "Anon".toByteArray(), ssnd), TagFields(), setOf(FieldKey.ARTIST)) { parts(it, be) }
        undoes("the other version's sizes", "a.aiff", chunks("FORM", "AIFF", be, comm, ssnd, "ID3 " to id3), named) { parts(it, be) }
    }

    @Test fun `an M4A's items are all shown, or said to be there`() {
        val items = listOf(M4aFiles.item("©nam", "Greensleeves"), M4aFiles.item("©ART", "Trad."), M4aFiles.item("©alb", "Airs"), M4aFiles.named("ARTISTS", "Trad.", "Anon"))
        fun look(b: ByteArray) = listOf(M4aFiles.items(b).map { it.first to it.second.toList() }, M4aFiles.audio(b).map { it.toList() }, M4aFiles.rest(b))
        undoes("nothing odd", "a.m4a", M4aFiles.build(M4aFiles.Plan(items)), named, look = ::look)
        // Some apps meant 0x15 and wrote 15.
        val tempo = M4aFiles.box("tmpo", M4aFiles.data(byteArrayOf(0, 90), type = 15))
        undoes("a tempo of the wrong kind", "a.m4a", M4aFiles.build(M4aFiles.Plan(listOf(tempo) + items)), named, setOf(FieldKey.BPM), ::look)
    }

    // What isn't saved

    @Test fun `vibes that can't be read are known to be there`() {
        val f = song("a.mp3", Frames.build(4, listOf(frame("TMOO", 9, "chill")) + names) + mp3)
        assertEquals(setOf(FieldKey.MOOD), open(f).unseen)
    }

    /** In an older MP3's tag, where the year and the day are apart: a new date was put beside the old one, and half of the old one stayed. */
    @Test fun `a new date takes the place of the old one`() {
        val was = mapOf("a year" to listOf(text("TYER", "1580")), "a date" to listOf(text("TYER", "1580"), text("TDAT", "0309")), "a day" to listOf(text("TDAT", "0309")), "a 2.4 tag's" to listOf(text("TDRC", "1580-09-03")), "none" to emptyList())
        for ((what, date) in was) for ((asked, shown) in listOf("2004" to "2004", "2004-05-06" to "2004-05-06", "2004/05/06" to "2004-05-06", "99" to "0099", "" to "")) {
            val bytes = Frames.build(3, names + date) + mp3
            val f = song("a.mp3", bytes)
            val undo = edit(f) { it.copy(year = asked) }
            assertEquals("$what, $asked", named.copy(year = shown), shows(f))
            if (undo != null) assertTrue(undo(f, undo))
            assertEquals("$what, $asked", frames(bytes), frames(f.readBytes()))
        }
        refused(FieldKey.YEAR, "May 2004", Frames.build(3, names + text("TYER", "1580")) + mp3) { it.copy(year = "May 2004") }
    }

    private fun refused(key: FieldKey, value: String, was: ByteArray, name: String = "a.mp3", change: (TagFields) -> TagFields) {
        val f = song(name, was)
        try { edit(f, change); fail("saved $key") } catch (e: TagRefused) { assertEquals(key to value, e.key to e.value) }
        assertArrayEquals("$key", was, f.readBytes())
    }

    /** It's the value in the new song that counts, as that's read. */
    @Test fun `a value that wouldn't show isn't said to be saved`() {
        val was = Frames.build(3, names) + mp3
        refused(FieldKey.TRACK, "-1", was) { it.copy(track = "-1") }
        refused(FieldKey.COMPOSER, "\uFFFD", was) { it.copy(composer = "\uFFFD") }
        val wav = chunks("RIFF", "WAVE", ByteOrder.LITTLE_ENDIAN, "fmt " to ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN).putShort(1).putShort(1).putInt(22050).putInt(44100).putShort(2).putShort(16).array(),
            "data" to ByteArray(800), "LIST" to "INFOINAM".toByteArray() + byteArrayOf(4, 0, 0, 0) + "Airs".toByteArray())
        refused(FieldKey.LYRICS, "la la", wav, "a.wav") { it.copy(lyrics = "la la") }
        // Written another way, it's still what was asked for: no track number is 0 here, and half of an emoji is left out.
        val f = song("a.mp3", was)
        edit(f) { it.copy(trackTotal = "12", composer = "Anon\uD83D") }
        assertEquals("12" to "Anon", shows(f).let { it.trackTotal to it.composer })
    }

    /** Everything [from] holds on to, as far as this app's own objects go. */
    private fun held(from: Any): List<Any> {
        val seen = java.util.IdentityHashMap<Any, Unit>()
        val todo = ArrayDeque(listOf(from))
        while (todo.isNotEmpty()) {
            val o = todo.removeFirst()
            if (seen.put(o, Unit) != null) continue
            when (o) {
                is Map<*, *> -> o.forEach { (k, v) -> k?.let(todo::add); v?.let(todo::add) }
                is Iterable<*> -> o.forEach { it?.let(todo::add) }
                is Array<*> -> o.forEach { it?.let(todo::add) }
                is ByteArray, is String, is Number, is Boolean -> {}
                else -> if (o.javaClass.name.startsWith("app.bobbee")) {
                    generateSequence<Class<*>>(o.javaClass) { it.superclass }.flatMap { it.declaredFields.asSequence() }
                        .filterNot { java.lang.reflect.Modifier.isStatic(it.modifiers) }
                        .forEach { field -> field.isAccessible = true; field.get(o)?.let(todo::add) }
                }
            }
        }
        return seen.keys.toList()
    }

    /** A batch keeps every song's Undo, and with each song's cover in it 400 songs ran out of memory. */
    @Test fun `an edit's Undo doesn't keep what it didn't change`() {
        val big = ByteArray(1_000_000) { (it % 251).toByte() }
        val f = song("a.mp3", tiny("mp3"))
        save(f) { cover(it, big) }
        val undo = edit(f) { it.copy(album = "Another Album") }!!
        val kept = held(undo).filterIsInstance<ByteArray>()
        assertTrue("it keeps ${kept.sumOf { it.size }} bytes", kept.sumOf { it.size } < 10_000)
        assertTrue(undo(f, undo))
        assertEquals(listOf(big.toList()), covers(f))
        // One that changed the cover keeps the old one, as its Undo needs it.
        val other = ByteArray(2000) { 7 }
        val back = save(f) { cover(it, other) }!!
        assertTrue(held(back).filterIsInstance<ByteArray>().sumOf { it.size } > 1_000_000)
        assertTrue(undo(f, back))
        assertEquals(listOf(big.toList()), covers(f))
    }

    /** Running out of memory while a save is checked: that's what it says, not that the song can't be changed safely. */
    @Test fun `running out of memory is said as it is`() {
        val tag = java.lang.reflect.Proxy.newProxyInstance(Tag::class.java.classLoader, arrayOf(Tag::class.java)) { _, m, _ ->
            when (m.name) {
                "getArtworkList" -> throw OutOfMemoryError("test")
                "getAll", "getFields" -> emptyList<Any>()
                "getFirst" -> ""
                else -> null
            }
        } as Tag
        try {
            TagValues.Said(tag)
            fail("it was taken for no cover")
        } catch (e: OutOfMemoryError) {
            assertEquals("Not saved. These files couldn't be saved: the app ran out of memory. Try fewer at a time", TagMessages.saved(2, listOf(e, e)))
            assertEquals("Saved 200 of 400 files. The other 200 couldn't be saved: the app ran out of memory. Try fewer at a time", TagMessages.saved(400, List(200) { e }))
        }
    }
}
