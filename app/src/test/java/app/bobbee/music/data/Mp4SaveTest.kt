package app.bobbee.music.data

import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.Tag
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.util.logging.Level
import java.util.logging.Logger
import kotlin.random.Random

/** Saving an M4A's tags leaves everything else in the file as it was, or leaves the file alone. */
class Mp4SaveTest {
    private val dir = File(System.getProperty("java.io.tmpdir"), "m4a-${System.nanoTime()}").apply { mkdirs() }
    private val song = File(dir, "song.m4a")
    private val copies = SongCopies("app.test", null)

    init { Logger.getLogger("org.jaudiotagger").level = Level.OFF }

    @After fun tidy() { dir.deleteRecursively() }

    private val why = ArrayList<String>()

    private fun save(change: (Tag) -> Unit) {
        val m4a = SongSave.open(song)
        change(m4a.tag)
        m4a.commit(copies)
    }

    private fun edit(change: (TagFields) -> TagFields) = save { TagValues.apply(it, change(TagValues.fields(it))) }

    private val several = listOf(
        M4aFiles.item("©nam", "Flower Duet"), M4aFiles.item("©ART", "Clara Schumann", "Nellie Melba"), M4aFiles.item("©gen", "Opera", "Lieder"),
        M4aFiles.named("ARTISTS", "Clara Schumann", "Nellie Melba"), M4aFiles.named("MusicBrainz Artist Id", "id-one", "id-two"),
    )

    /** Everything but [ids] is as it was in [before]: the other items, the sound, where its chunks are, and the rest. */
    private fun onlyChanged(what: String, before: ByteArray, after: ByteArray, ids: Set<String>) {
        fun others(f: ByteArray) = M4aFiles.items(f).filter { it.first !in ids }.groupBy({ it.first }, { it.second.toList() })
        assertEquals("$what: other items", others(before), others(after))
        assertEquals("$what: sound", M4aFiles.audio(before).map { it.toList() }, M4aFiles.audio(after).map { it.toList() })
        assertEquals("$what: chunks", M4aFiles.chunks(before), M4aFiles.chunks(after))
        assertEquals("$what: the rest", M4aFiles.rest(before), M4aFiles.rest(after))
    }

    @Test fun `changing the album keeps every artist, genre and ID`() {
        song.writeBytes(M4aFiles.build(M4aFiles.Plan(several)))
        val before = song.readBytes()
        edit { it.copy(album = "Edited") }
        onlyChanged("album", before, song.readBytes(), setOf("©alb"))
        assertEquals(listOf("Edited"), M4aFiles.values(song.readBytes(), "©alb"))
        assertEquals(listOf("id-one", "id-two"), M4aFiles.values(song.readBytes(), "----:com.apple.iTunes:MusicBrainz Artist Id"))
    }

    @Test fun `a vibe and a rating keep them too`() {
        song.writeBytes(M4aFiles.build(M4aFiles.Plan(several)))
        val before = song.readBytes()
        save { TagWriter.set(it, FieldKey.MOOD, "chill"); TagWriter.set(it, FieldKey.RATING, "80") }
        onlyChanged("vibe", before, song.readBytes(), setOf("----:com.apple.iTunes:MOOD", "rate"))
        assertEquals(listOf("chill"), M4aFiles.values(song.readBytes(), "----:com.apple.iTunes:MOOD"))
    }

    @Test fun `several artists show in one line and go back as one item with a value each`() {
        song.writeBytes(M4aFiles.build(M4aFiles.Plan(several)))
        save { assertEquals("Clara Schumann; Nellie Melba", TagValues.fields(it).artist) }
        edit { it.copy(artist = "Clara Schumann; Nellie Melba; Anon") }
        assertEquals(listOf("Clara Schumann", "Nellie Melba", "Anon"), M4aFiles.values(song.readBytes(), "©ART"))
        assertEquals(1, M4aFiles.items(song.readBytes()).count { it.first == "©ART" })
        edit { it.copy(artist = "Anon") }
        assertEquals(listOf("Anon"), M4aFiles.values(song.readBytes(), "©ART"))
        edit { it.copy(artist = "") }
        assertEquals(emptyList<String>(), M4aFiles.values(song.readBytes(), "©ART"))
    }

    @Test fun `nothing changed, nothing written`() {
        song.writeBytes(M4aFiles.build(M4aFiles.Plan(several)))
        val before = song.readBytes()
        assertTrue(song.setLastModified(1_000_000_000_000L))
        edit { it }
        assertArrayEquals(before, song.readBytes())
        assertEquals(1_000_000_000_000L, song.lastModified())
    }

    @Test fun `a file without tags yet gets them`() {
        for (first in listOf(true, false)) {
            song.writeBytes(M4aFiles.build(M4aFiles.Plan(items = null, indexFirst = first)))
            val before = song.readBytes()
            edit { it.copy(title = "Danny Boy") }
            onlyChanged("untagged", before, song.readBytes(), setOf("©nam"))
            assertEquals(listOf("Danny Boy"), M4aFiles.values(song.readBytes(), "©nam"))
        }
    }

    private fun refused(what: String, file: ByteArray) {
        song.writeBytes(file)
        try {
            edit { it.copy(album = "A".repeat(4000)) }
            fail("$what was written")
        } catch (e: AssertionError) {
            throw e
        } catch (e: Throwable) {
            assertArrayEquals("$what: $e", file, song.readBytes())
            assertEquals("$what left something behind", listOf("song.m4a"), dir.list()!!.toList())
        }
    }

    @Test fun `a file it doesn't fully understand is left alone`() {
        val good = M4aFiles.build(M4aFiles.Plan(several))
        val top = M4aFiles.boxes(good)
        val moov = top.first { it.type == "moov" }
        fun withIndex(change: (List<ByteArray>) -> List<ByteArray>) =
            M4aFiles.cat(*top.map { b -> if (b === moov) M4aFiles.box("moov", *change(M4aFiles.boxes(moov.content).map { it.bytes }).toTypedArray()) else b.bytes }.toTypedArray())
        val udta = M4aFiles.boxes(moov.content).first { it.type == "udta" }
        val meta = M4aFiles.boxes(udta.content).first { it.type == "meta" }
        val parts = M4aFiles.boxes(meta.content.copyOfRange(4, meta.content.size)).map { it.bytes }
        fun withMeta(vararg content: ByteArray) = withIndex { it.dropLast(1) + M4aFiles.box("udta", M4aFiles.box("meta", *content)) }
        assertArrayEquals(good, withIndex { it })

        val fragments = M4aFiles.build(M4aFiles.Plan(several, fragments = true))
        refused("a fragment that says where it is", fragments + M4aFiles.fragment(4, ByteArray(40), at = 1000))
        refused("a fragment with other places in it", fragments + M4aFiles.fragment(4, ByteArray(40), more = M4aFiles.box("saio", ByteArray(12))))
        refused("a list of where the fragments are", fragments + M4aFiles.box("mfra", ByteArray(20)))
        refused("a broken fragment", fragments + M4aFiles.box("moof", ByteArray(20)))
        refused("fragments before the index", M4aFiles.boxes(fragments).let { b -> M4aFiles.cat(*b.sortedBy { it.type == "moov" }.map { it.bytes }.toTypedArray()) })
        refused("a list among the fragments", M4aFiles.boxes(fragments).let { b -> M4aFiles.cat(*(b + b.filter { it.type == "sidx" }).map { it.bytes }.toTypedArray()) })
        refused("some of the sound not in fragments", good + M4aFiles.fragment(1, ByteArray(40)))
        refused("sound before the fragments", M4aFiles.boxes(fragments).let { b -> M4aFiles.cat(*b.flatMap { if (it.type == "sidx") listOf(M4aFiles.box("mdat", ByteArray(40)), it.bytes) else listOf(it.bytes) }.toTypedArray()) })
        for (cut in listOf(1, 7, 1000)) refused("fragments cut short by $cut", fragments.copyOf(fragments.size - cut))
        refused("two indexes", good + moov.bytes)
        refused("two user data boxes", withIndex { it + udta.bytes })
        refused("two tag boxes", withIndex { it.dropLast(1) + M4aFiles.box("udta", meta.bytes, meta.bytes) })
        refused("two lists of tags", withMeta(M4aFiles.ints(0), *(parts + parts.last()).toTypedArray()))
        refused("tags without their kind", withMeta(M4aFiles.ints(0), parts.last()))
        refused("QuickTime's kind of tags", withMeta(*parts.toTypedArray()))
        refused("no index", M4aFiles.cat(*top.filter { it !== moov }.map { it.bytes }.toTypedArray()))
        refused("no sound", M4aFiles.cat(*top.filter { it.type != "mdat" }.map { it.bytes }.toTypedArray()))
        refused("something after the end", good + "TAG and more".toByteArray())
        for (cut in listOf(1, 7, 100, moov.bytes.size / 2, moov.bytes.size, moov.bytes.size + 10)) refused("cut short by $cut", good.copyOf(good.size - cut))
    }

    @Test fun `a cover can be added and taken out again`() {
        for (tags in listOf(several, null)) for (fragments in listOf(true, false)) for (first in listOf(true, false)) {
            song.writeBytes(M4aFiles.build(M4aFiles.Plan(tags, fragments = fragments, indexFirst = first)))
            val before = song.readBytes()
            val picture = byteArrayOf(-1, -40, -1, -32) + Random(1).nextBytes(150_000)
            save { it.setField(org.jaudiotagger.tag.mp4.field.Mp4TagCoverField(picture)) }
            val covered = song.readBytes()
            onlyChanged("cover", before, covered, setOf("covr"))
            assertArrayEquals(picture, M4aFiles.boxes(M4aFiles.items(covered).single { it.first == "covr" }.second.drop(8).toByteArray()).single().content.drop(8).toByteArray())
            save { it.deleteArtworkField() }
            val without = song.readBytes()
            onlyChanged("no cover", before, without, emptySet())
            assertTrue("${before.size} ${covered.size} ${without.size}", covered.size > before.size + 150_000 && (!fragments || without.size <= before.size + 100))
        }
    }

    /** As YouTube sends them. The fragments count from where they start, so from the first one on nothing may change. */
    @Test fun `a file in fragments keeps every one of them as it was`() {
        for (tags in listOf(several, emptyList(), null)) for (first in listOf(true, false)) for (gap in listOf(0, 40, 9000)) {
            song.writeBytes(M4aFiles.build(M4aFiles.Plan(tags, fragments = true, indexFirst = first, gap = gap)))
            val before = song.readBytes()
            for (album in listOf("A".repeat(4000), "B")) {
                edit { it.copy(album = album) }
                val after = song.readBytes()
                onlyChanged("fragments", before, after, setOf("©alb"))
                assertEquals(listOf(album), M4aFiles.values(after, "©alb"))
                fun tail(f: ByteArray) = M4aFiles.boxes(f).dropWhile { it.type != "sidx" }.flatMap { it.bytes.toList() }
                assertEquals(tail(before), tail(after))
            }
        }
    }

    /** As Android's own MP4 writer makes them. jaudiotagger moves the sound along, but not these. */
    @Test fun `64-bit offsets still point at the sound when the tags before it grow`() {
        song.writeBytes(M4aFiles.build(M4aFiles.Plan(several, indexFirst = true, wideOffsets = true, audioParts = 2, inIndex = listOf(M4aFiles.androidVersion))))
        val before = song.readBytes()
        edit { it.copy(album = "A".repeat(4000)) }
        onlyChanged("64-bit", before, song.readBytes(), setOf("©alb"))
        assertFalse(M4aFiles.offsets(before) == M4aFiles.offsets(song.readBytes()))
    }

    @Test fun `any file comes out with only the asked changes, or isn't touched`() {
        var saved = 0
        why.clear()
        val problems = (1..1500).mapNotNull { seed -> runCatching { if (fuzz(seed)) saved++ }.exceptionOrNull()?.let { "seed $seed: $it" } }
        assertTrue("${problems.size} problems, first: ${problems.take(5).joinToString("\n")}", problems.isEmpty())
        // Not by refusing everything.
        assertTrue("only $saved saved: ${why.groupingBy { it }.eachCount()}", saved > 1440)
    }

    @Test fun `a damaged file is left alone or comes out no worse`() {
        val problems = (1..1500).mapNotNull { seed -> runCatching { fuzz(seed, damage = true) }.exceptionOrNull()?.let { "seed $seed: $it" } }
        assertTrue("${problems.size} problems, first: ${problems.take(5).joinToString("\n")}", problems.isEmpty())
    }

    /** One random file and one random edit. True if it was saved. */
    private fun fuzz(seed: Int, damage: Boolean = false): Boolean {
        val r = Random(seed)
        var file = M4aFiles.build(M4aFiles.random(r))
        if (damage) {
            file = file.copyOf()
            repeat(r.nextInt(1, 4)) {
                when (r.nextInt(4)) {
                    0 -> file = file.copyOf(r.nextInt(file.size))
                    1 -> { val at = r.nextInt(file.size); file = file.copyOfRange(0, at) + r.nextBytes(r.nextInt(1, 20)) + file.copyOfRange(at, file.size) }
                    else -> if (file.isNotEmpty()) file[r.nextInt(file.size)] = r.nextInt().toByte()
                }
            }
        }
        song.writeBytes(file)
        val changed = HashSet<String>()
        val wanted = HashMap<String, List<String>>()
        try {
            save { tag ->
                var f = TagValues.fields(tag)
                fun several(id: String, now: String, set: (String) -> Unit) {
                    if (r.nextInt(3) != 0) return
                    val some = now.contains("; ")
                    val want = if (some && r.nextBoolean()) now.split("; ").drop(1) else listOf("New ${r.nextInt(100)}", "Other").take(if (some) 2 else 1)
                    if (want.joinToString("; ") == now) return
                    changed += id
                    wanted[id] = want
                    set(want.joinToString("; "))
                }
                several("©alb", f.album) { f = f.copy(album = it) }
                several("©ART", f.artist) { f = f.copy(artist = it) }
                several("aART", f.albumArtist) { f = f.copy(albumArtist = it) }
                several("©wrt", f.composer) { f = f.copy(composer = it) }
                several("©gen", f.genre) { f = f.copy(genre = it); changed += "gnre"; wanted["gnre"] = emptyList() }
                if (r.nextInt(4) == 0) { f = f.copy(track = "7"); changed += "trkn" }
                if (r.nextInt(4) == 0) { f = f.copy(lyrics = "la ".repeat(r.nextInt(1, 2000))); changed += "©lyr" }
                TagValues.apply(tag, f)
                if (r.nextInt(3) == 0) {
                    runCatching { tag.deleteField(FieldKey.MOOD) }
                    TagWriter.set(tag, FieldKey.MOOD, "chill; calm")
                    changed += "----:com.apple.iTunes:MOOD"
                    wanted["----:com.apple.iTunes:MOOD"] = listOf("chill; calm")
                }
            }
        } catch (e: Throwable) {
            assertArrayEquals("refused ($e) but changed", file, song.readBytes())
            assertFalse("the copy is still there", dir.list()!!.any { it != "song.m4a" })
            why += e.toString()
            return false
        }
        val after = song.readBytes()
        // Nothing to change after all, so never written (nor checked).
        if (after.contentEquals(file)) return true
        onlyChanged("seed $seed", file, after, changed)
        for ((id, values) in wanted) assertEquals(id, values, M4aFiles.values(after, id))
        assertEquals(listOf("song.m4a"), dir.list()!!.toList())
        return true
    }
}
