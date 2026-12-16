package app.bobbee.music.data

import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest

/** A song that can't be changed safely, or a save that didn't come out right. The file is as it was. */
class TagsUnsafe(message: String) : IOException(message)

/**
 * What an M4A holds, read strictly: its tag items byte for byte, where its audio is, the offsets that point into the
 * audio, and a fingerprint of everything else. Two of these tell whether a save changed only the tags it meant to.
 *
 * A file can be in fragments, as YouTube's are: each has its own index, which counts from where that fragment starts, so
 * all of them can move along together. From the first one on, nothing at all may change. Fragments that say where they
 * are in the whole file are refused.
 *
 * Throws [TagsUnsafe] for a file that's cut short, or put together in any way not described here.
 */
internal class Mp4Layout private constructor(
    /** The tag items (moov/udta/meta/ilst) in order. */
    val items: List<Item>,
    /** Where each mdat's contents start and end. */
    val audio: List<LongRange>,
    /** Every chunk offset (stco and co64) in order. */
    private val chunks: List<Long>,
    /** Where in the file each offset is kept, for the 64-bit ones (co64); -1 for the others. */
    private val wideAt: List<Long>,
    /** Of everything but the tag items, the audio, the offsets' values and padding. */
    private val rest: ByteArray,
    /** What says the tags are iTunes's kind (meta/hdlr); null when there were no tags yet. */
    private val handler: ByteArray?,
    /** Where the tags are in a file that's in fragments, for [write]; null for other files. */
    private val place: Place?,
    /** The index (moov), which the tags are in: it starts and ends here. */
    val index: LongRange,
) {
    /**
     * One tag item as it is in the file. [id] is the one jaudiotagger gives it. [values] is its text when that's all it
     * holds (several artists are several data boxes in one item), or null; [data] is how many data boxes it has,
     * and [says] whether there's anything in them but zeros.
     */
    class Item(val id: String, val bytes: ByteArray, val values: List<String>?, val data: Int, val says: Boolean)

    /** The sound is in fragments, after the index. jaudiotagger can't make the tags of such a file bigger; [write] can. */
    val inFragments: Boolean get() = place != null

    /** Bytes [from]..[to] are the list of tags, or where it goes (with [missing] boxes around it), inside the boxes [within]. */
    private class Place(val from: Long, val to: Long, val within: List<Box>, val missing: List<String>)

    /**
     * Writes [file], which has this layout, to [to] with [items] as its tags. Everything after them moves along, which is
     * only right for a file in fragments.
     */
    fun write(file: File, to: File, items: List<ByteArray>) {
        val p = place ?: throw TagsUnsafe("Not in fragments")
        var new = box("ilst", items)
        for (type in p.missing) new = box(type, if (type == "meta") listOf(ByteArray(4), ITUNES, new) else listOf(new))
        val longer = new.size - (p.to - p.from)
        RandomAccessFile(file, "r").use { f ->
            to.outputStream().use { out ->
                copy(f, out, 0, p.from)
                out.write(new)
                copy(f, out, p.to, f.length())
            }
        }
        RandomAccessFile(to, "rw").use { f ->
            for (b in p.within) {
                val size = b.end - b.start + longer
                if (b.body - b.start == 16L) { f.seek(b.start + 8); f.writeLong(size) }
                else { if (size > Int.MAX_VALUE) throw TagsUnsafe("Too big"); f.seek(b.start); f.writeInt(size.toInt()) }
            }
        }
    }

    val byId: Map<String, List<Item>> by lazy { items.groupBy { it.id } }

    /**
     * Compares [file], which has this layout, with [other], a copy of it with other tags: the audio, the offsets into it
     * and everything that isn't tags must be the same. Throws [TagsUnsafe] saying what isn't.
     */
    fun sameButForTags(file: File, other: Mp4Layout, otherFile: File) {
        fun need(ok: Boolean, what: String) { if (!ok) throw TagsUnsafe("$what wouldn't be the same") }
        need(rest.contentEquals(other.rest), "The parts that aren't tags")
        need(handler == null || handler.contentEquals(other.handler), "The kind of tags")
        need(audio.map { it.last - it.first } == other.audio.map { it.last - it.first }, "The audio's size")
        need(hashOf(file, audio).contentEquals(hashOf(otherFile, other.audio)), "The audio")
        need(chunks.size == other.chunks.size, "The number of chunks")
        for (i in chunks.indices) need(other.chunks[i] == moved(i, other), "Where the audio's chunks are")
    }

    /** Where chunk [i] is in [other]: as far into the same stretch of audio, wherever that is now. */
    private fun moved(i: Int, other: Mp4Layout): Long {
        val n = audio.indexOfFirst { chunks[i] in it }
        if (n < 0 || n >= other.audio.size) throw TagsUnsafe("A chunk is outside the audio")
        return chunks[i] - audio[n].first + other.audio[n].first
    }

    /** Points [otherFile]'s 64-bit offsets at where the audio is now: jaudiotagger moves the audio but only follows 32-bit ones. */
    fun moveWideOffsets(other: Mp4Layout, otherFile: File) {
        if (other.wideAt.size != wideAt.size) return
        val off = wideAt.indices.filter { wideAt[it] >= 0 && other.wideAt[it] >= 0 && other.chunks[it] != moved(it, other) }
        if (off.isEmpty()) return
        RandomAccessFile(otherFile, "rw").use { f -> for (i in off) { f.seek(other.wideAt[i]); f.writeLong(moved(i, other)) } }
    }

    private class Box(val type: String, val start: Long, val body: Long, val end: Long)

    private class Reader(private val f: RandomAccessFile) {
        val items = ArrayList<Item>()
        val audio = ArrayList<LongRange>()
        val chunks = ArrayList<Long>()
        val wideAt = ArrayList<Long>()
        val rest: MessageDigest = MessageDigest.getInstance("SHA-256")
        var handler: ByteArray? = null
        private var place: Place? = null
        private var index = 0L..0L
        private var moov = 0
        private var udta = 0
        private var meta = 0
        private var ilst = 0

        private fun bad(why: String): Nothing = throw TagsUnsafe(why)

        fun read(): Mp4Layout {
            var fragments = -1L
            var moofs = 0
            for (b in boxes(0, f.length(), top = true)) {
                if (b.type == "sidx" || b.type == "moof") {
                    // A list of fragments (sidx) counts from its own end, so the index, with the tags, can't come after it.
                    if (moov == 0) bad("Fragments before the index")
                    if (b.type == "sidx" && moofs > 0) bad("A list among the fragments")
                    if (b.type == "moof") moofs++
                    if (fragments < 0) fragments = b.start
                }
                when (b.type) {
                    in padding -> {}
                    "mdat" -> { audio += b.body..b.end; note("mdat") }
                    "moov" -> { if (++moov > 1) bad("Two indexes"); index = b.start..b.end; note("moov"); movie(b) }
                    "moof" -> fragment(b)
                    else -> leaf(b)
                }
            }
            if (moov == 0 || audio.isEmpty() || (chunks.isEmpty() && moofs == 0)) bad("No index or no audio")
            if (fragments < 0) return Mp4Layout(items, audio, chunks, wideAt, rest.digest(), handler, null, index)
            // Sound the index points to, and sound in fragments too: not followed.
            if (chunks.isNotEmpty() || audio.first().first < fragments) bad("Only partly in fragments")
            note("fragments")
            hash(rest, f, fragments, f.length())
            return Mp4Layout(items, audio, chunks, wideAt, rest.digest(), handler, place, index)
        }

        private fun fragment(moof: Box) {
            for (t in boxes(moof.body, moof.end)) if (t.type == "traf") for (b in boxes(t.body, t.end)) {
                if (b.type in unknown) bad("Not a plain M4A (${b.type})")
                // Its flags' lowest bit: where its sound is, counted from the start of the file.
                if (b.type == "tfhd" && (b.end - b.body < 4 || bytes(b.body + 3, b.body + 4)[0].toInt() and 1 != 0)) bad("A fragment that says where it is")
            }
        }

        private fun movie(moov: Box) {
            place = Place(moov.end, moov.end, listOf(moov), listOf("meta", "udta"))
            for (b in boxes(moov.body, moov.end)) when (b.type) {
                in padding -> {}
                "udta" -> {
                    if (++udta > 1) bad("Two user data boxes")
                    place = Place(b.body, b.body, listOf(moov, b), listOf("meta"))
                    userData(moov, b)
                }
                "trak" -> track(b)
                else -> leaf(b)
            }
        }

        private fun track(box: Box) {
            note(box.type)
            for (b in boxes(box.body, box.end)) when (b.type) {
                in trackParts -> track(b)
                "stco", "co64" -> offsets(b)
                else -> leaf(b)
            }
        }

        private fun offsets(b: Box) {
            val wide = b.type == "co64"
            val size = b.end - b.body
            if (size < 8 || size > MAX_INDEX) bad("A broken list of chunks")
            val all = java.io.DataInputStream(bytes(b.body, b.end).inputStream())
            val flags = all.readInt()
            val count = all.readInt()
            if (count < 0 || 8 + count.toLong() * (if (wide) 8 else 4) != size) bad("A broken list of chunks")
            note(b.type + flags + ":" + count)
            repeat(count) { i ->
                chunks += if (wide) all.readLong() else all.readInt().toLong() and 0xffffffffL
                wideAt += if (wide) b.body + 8 + i * 8L else -1L
            }
        }

        private fun userData(moov: Box, box: Box) {
            for (b in boxes(box.body, box.end, endMark = true)) when (b.type) {
                in padding -> {}
                "meta" -> { if (++meta > 1) bad("Two tag boxes"); tags(b, listOf(moov, box, b)) }
                else -> leaf(b)
            }
        }

        private fun tags(box: Box, within: List<Box>) {
            place = Place(box.end, box.end, within, emptyList())
            if (box.end - box.body < 4 || bytes(box.body, box.body + 4).any { it != 0.toByte() }) bad("Tags of another kind")
            for (b in boxes(box.body + 4, box.end)) when (b.type) {
                in padding -> {}
                "hdlr" -> { if (handler != null) bad("Two kinds of tags"); handler = bytes(b.start, b.end) }
                "ilst" -> {
                    if (++ilst > 1) bad("Two lists of tags")
                    place = Place(b.start, b.end, within, emptyList())
                    for (i in boxes(b.body, b.end)) items += item(i)
                }
                else -> leaf(b)
            }
            if (handler == null) bad("Tags that don't say their kind")
        }

        private fun item(b: Box): Item {
            val all = bytes(b.start, b.end)
            // Some items (other apps' own) aren't made of boxes. They're kept as they are, like any other.
            val parts = runCatching { boxes(b.body, b.end) }.getOrDefault(emptyList())
            fun text(type: String) = parts.singleOrNull { it.type == type }?.takeIf { it.end - it.body >= 4 }?.let { String(bytes(it.body + 4, it.end)) }
            val id = if (b.type != "----") b.type else {
                val mean = text("mean")
                val name = text("name")
                if (mean == null || name == null) b.type else "----:$mean:$name"
            }
            val data = parts.filter { it.type == "data" }
            val values = data.map { d ->
                if (d.end - d.body < 8) return@map null
                val v = bytes(d.body, d.end)
                // The kind of value (1 is UTF-8 text), then its language, then the value.
                if (v[0].toInt() == 0 && v[1].toInt() == 0 && v[2].toInt() == 0 && v[3].toInt() == 1) String(v, 8, v.size - 8) else null
            }
            return Item(id, all, values.filterNotNull().takeIf { it.isNotEmpty() && it.size == values.size }, data.size, data.any { Piece(id, all.copyOfRange((it.body - b.start).toInt(), (it.end - b.start).toInt())).says(8) })
        }

        /** Anything else, taken whole. */
        private fun leaf(b: Box) {
            if (b.type in unknown) bad("Not a plain M4A (${b.type})")
            note(b.type)
            hash(rest, f, b.body, b.end)
        }

        private fun note(s: String) = rest.update((s + "\n").toByteArray())

        private fun bytes(from: Long, to: Long): ByteArray {
            if (to - from > MAX_INDEX) bad("A tag too big to keep")
            return ByteArray((to - from).toInt()).also { f.seek(from); f.readFully(it) }
        }

        /** The boxes filling [from]..[to] exactly. [endMark]: user data may end in four zero bytes. */
        private fun boxes(from: Long, to: Long, top: Boolean = false, endMark: Boolean = false): List<Box> {
            val out = ArrayList<Box>()
            var at = from
            while (at < to) {
                val left = to - at
                if ((top || (endMark && left == 4L)) && zeros(at, to)) break
                if (left < 8) bad("It's cut short")
                f.seek(at)
                var size = f.readInt().toLong() and 0xffffffffL
                val name = ByteArray(4).also { f.readFully(it) }
                var body = at + 8
                if (size == 1L) {
                    if (left < 16) bad("It's cut short")
                    size = f.readLong()
                    body = at + 16
                } else if (size == 0L) {
                    if (!top) bad("A box without a size")
                    size = left
                }
                if (size < body - at || size > left) bad("It's cut short, or a size in it is wrong")
                out += Box(String(name, Charsets.ISO_8859_1), at, body, at + size)
                at += size
            }
            return out
        }

        /** Only zeros from [from] to [to] (padding some apps leave at the end). */
        private fun zeros(from: Long, to: Long): Boolean {
            if (to - from > MAX_INDEX) return false
            f.seek(from)
            val head = ByteArray(minOf(8L, to - from).toInt()).also { f.readFully(it) }
            return head.all { it == 0.toByte() } && bytes(from, to).all { it == 0.toByte() }
        }
    }

    companion object {
        private const val MAX_INDEX = 64L * 1024 * 1024

        /** The box that says tags are iTunes's kind. */
        private val ITUNES = box("hdlr", listOf(ByteArray(8), "mdirappl".toByteArray(), ByteArray(9)))

        private fun box(type: String, content: List<ByteArray>): ByteArray =
            java.nio.ByteBuffer.allocate(8 + content.sumOf { it.size }).apply { putInt(capacity()); put(type.toByteArray()); content.forEach { put(it) } }.array()

        private fun copy(f: RandomAccessFile, out: java.io.OutputStream, from: Long, to: Long) = FileParts.each(f, from, to) { b, n -> out.write(b, 0, n) }
        private val padding = setOf("free", "skip", "wide")
        private val trackParts = setOf("mdia", "minf", "stbl")

        /** Boxes with places in the file that this doesn't follow. */
        private val unknown = setOf("mfra", "ssix", "saio", "iloc", "cmov")

        fun read(file: File): Mp4Layout = try {
            RandomAccessFile(file, "r").use(::read)
        } catch (e: java.io.EOFException) {
            throw TagsUnsafe("It's cut short")
        }

        fun read(f: RandomAccessFile): Mp4Layout = Reader(f).read()

        private fun hashOf(file: File, parts: List<LongRange>): ByteArray {
            val d = MessageDigest.getInstance("SHA-256")
            FileParts.each(file, parts) { b, n -> d.update(b, 0, n) }
            return d.digest()
        }

        private fun hash(d: MessageDigest, f: RandomAccessFile, from: Long, to: Long) = FileParts.each(f, from, to) { b, n -> d.update(b, 0, n) }
    }
}

/** Reads stretches of a file (each from its first to its last, the last not included) piece by piece. */
internal object FileParts {
    private const val AT_ONCE = 256 * 1024

    /** [from]..[to] of [f], which is small enough to hold. */
    fun bytes(f: RandomAccessFile, from: Long, to: Long): ByteArray {
        if (to - from > MAX || to > f.length()) throw TagsUnsafe(if (to > f.length()) "It's cut short" else "A tag too big to keep")
        return ByteArray((to - from).toInt()).also { f.seek(from); f.readFully(it) }
    }

    /** Tags bigger than this aren't taken in. */
    private const val MAX = 128L * 1024 * 1024

    fun copy(f: RandomAccessFile, from: Long, to: Long, out: OutputStream) = each(f, from, to) { b, n -> out.write(b, 0, n) }

    /** Whether [a] from [fromA] to [toA] is the same as [b] from [fromB] to [toB]. */
    fun same(a: RandomAccessFile, fromA: Long, toA: Long, b: RandomAccessFile, fromB: Long, toB: Long): Boolean {
        if (toA - fromA != toB - fromB) return false
        val mine = ByteArray(minOf(AT_ONCE.toLong(), toA - fromA).toInt())
        val other = ByteArray(mine.size)
        a.seek(fromA)
        b.seek(fromB)
        var left = toA - fromA
        while (left > 0) {
            val n = minOf(mine.size.toLong(), left).toInt()
            a.readFully(mine, 0, n)
            b.readFully(other, 0, n)
            for (i in 0 until n) if (mine[i] != other[i]) return false
            left -= n
        }
        return true
    }

    inline fun each(file: File, parts: List<LongRange>, use: (ByteArray, Int) -> Unit) =
        RandomAccessFile(file, "r").use { f -> parts.forEach { each(f, it.first, it.last, use) } }

    /** Throws [TagsUnsafe] if the file ends before [to]. */
    inline fun each(f: RandomAccessFile, from: Long, to: Long, use: (ByteArray, Int) -> Unit) {
        val buffer = ByteArray(minOf(256L * 1024, to - from).toInt())
        f.seek(from)
        var left = to - from
        while (left > 0) {
            val n = f.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
            if (n < 0) throw TagsUnsafe("It's cut short")
            use(buffer, n)
            left -= n
        }
    }
}
