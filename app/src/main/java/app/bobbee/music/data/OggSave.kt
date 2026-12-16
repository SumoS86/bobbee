package app.bobbee.music.data

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * One page of an Ogg, [raw] as it is in the file. A page holds packets (or parts of them), and [laces] says how long
 * each is: 255 means that there's more of it to come.
 */
internal class OggPage(val raw: ByteArray) {
    private val b = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
    val flags = raw[5].toInt()
    /** Where the sound is at the end of this page's last whole packet; -1 if none ends here. */
    val place: Long = b.getLong(6)
    val serial: Int = b.getInt(14)
    val number: Int = b.getInt(18)
    private val sum: Int = b.getInt(22)
    val laces = IntArray(raw[26].toInt() and 0xFF) { raw[27 + it].toInt() and 0xFF }
    val bodyAt = 27 + laces.size
    val whole: Boolean get() = sum == sum(raw)

    /**
     * This page with another [number]. The checksum of two such pages differs by what the number alone makes, whatever
     * is on them, so a page that was damaged (which players pass over) doesn't come out looking whole.
     */
    fun numbered(number: Int): ByteArray {
        val only = ByteArray(raw.size)
        ByteBuffer.wrap(only).order(ByteOrder.LITTLE_ENDIAN).putInt(18, number xor this.number)
        return raw.copyOf().also { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(18, number).putInt(22, sum xor sum(only)) }
    }

    /** Whether [other] holds the same, under whatever number. */
    fun same(other: OggPage): Boolean = raw.size == other.raw.size && whole == other.whole &&
        raw.indices.all { it in 18..25 || raw[it] == other.raw[it] }

    companion object {
        const val CONTINUED = 1
        const val FIRST = 2
        const val LAST = 4
        private val MARK = "OggS".toByteArray()

        private val table = IntArray(256) { i -> (0 until 8).fold(i shl 24) { r, _ -> if (r < 0) (r shl 1) xor 0x04C11DB7 else r shl 1 } }

        /** The checksum of a page, taking its own place in it as zeros. */
        private fun sum(page: ByteArray): Int {
            var c = 0
            for (i in page.indices) c = (c shl 8) xor table[((c ushr 24) xor (if (i in 22..25) 0 else page[i].toInt())) and 0xFF]
            return c
        }

        /** The next page from [input], or what was read looking for one if there isn't a whole one: never more than a page's worth. */
        fun next(input: InputStream): Pair<OggPage?, ByteArray> {
            val head = ByteArray(27 + 255)
            var got = upTo(input, head, 0, 27)
            if (got < 27 || MARK.indices.any { head[it] != MARK[it] } || head[4] != 0.toByte()) return null to head.copyOf(got)
            val bodyAt = 27 + (head[26].toInt() and 0xFF)
            got = upTo(input, head, 27, bodyAt)
            if (got < bodyAt) return null to head.copyOf(got)
            val raw = head.copyOf(bodyAt + (27 until bodyAt).sumOf { head[it].toInt() and 0xFF })
            got = upTo(input, raw, bodyAt, raw.size)
            return if (got == raw.size) OggPage(raw) to NOTHING else null to raw.copyOf(got)
        }

        private val NOTHING = ByteArray(0)

        /** Fills [b] from [from] to [to], and returns how far it got. */
        private fun upTo(input: InputStream, b: ByteArray, from: Int, to: Int): Int {
            var at = from
            while (at < to) {
                val n = input.read(b, at, to - at)
                if (n < 0) break
                at += n
            }
            return at
        }

        fun marked(b: ByteArray): Boolean = (0..b.size - 4).any { i -> MARK.indices.all { b[i + it] == MARK[it] } }

        /** Pages with [body], cut up as [laces] says, from [number] on. The sound is at [place] at the end of it. */
        fun of(body: ByteArray, laces: List<Int>, serial: Int, number: Int, flags: Int = 0, place: Long = 0): List<ByteArray> {
            val pages = ArrayList<ByteArray>()
            var at = 0
            for (on in laces.chunked(255)) {
                val size = on.sum()
                val b = ByteBuffer.allocate(27 + on.size + size).order(ByteOrder.LITTLE_ENDIAN)
                val goesOn = pages.isNotEmpty() && laces[pages.size * 255 - 1] == 255
                b.put(MARK).put(0).put((flags or if (goesOn) CONTINUED else 0).toByte())
                b.putLong(if (on.any { it < 255 }) place else -1L).putInt(serial).putInt(number + pages.size).putInt(0).put(on.size.toByte())
                on.forEach { b.put(it.toByte()) }
                b.put(body, at, size)
                at += size
                pages += b.array().also { page -> b.putInt(22, sum(page)) }
            }
            return pages
        }

        fun laces(packet: ByteArray): List<Int> = List(packet.size / 255) { 255 } + packet.size % 255
    }
}

/**
 * An Ogg with Vorbis sound in it. It starts with three packets: what the sound is like ([first], on a page of its own),
 * the [comments], and how to decode it ([setup]). The sound follows. If some is already on the page where [setup] ends,
 * it's in [early]; the rest is on the pages from [sound] on.
 */
internal class OggLayout private constructor(val first: OggPage, val comments: ByteArray, val setup: ByteArray, val early: Early?, val sound: Long, private val pages: Int) {
    class Early(val page: OggPage, val laces: List<Int>, val body: ByteArray)

    /** Writes [song], which has this layout, to [out] with [comments] as its comments. */
    fun write(song: File, out: OutputStream, comments: ByteArray) {
        out.write(first.raw)
        val start = first.number + 1
        val front = OggPage.of(comments + setup, OggPage.laces(comments) + OggPage.laces(setup), first.serial, start).toMutableList()
        early?.let { e -> front += OggPage.of(e.body, e.laces, first.serial, start + front.size, e.page.flags and OggPage.LAST, e.page.place) }
        front.forEach(out::write)
        val moved = front.size - pages
        open(song).use { input ->
            each(input) { page, left, ours -> out.write(if (page == null) left else if (ours && moved != 0) page.numbered(page.number + moved) else page.raw) }
        }
    }

    /** Compares all but the comments of [song], which has this layout, with [copy], which has the layout [other]. */
    fun sameSound(song: File, copy: File, other: OggLayout) {
        fun need(ok: Boolean) { if (!ok) throw TagsUnsafe("The sound wouldn't be the same") }
        need(first.raw.contentEquals(other.first.raw) && setup.contentEquals(other.setup))
        other.open(copy).use { theirs ->
            if (early != null) {
                val page = OggPage.next(theirs).first
                need(page != null && page.whole && page.serial == first.serial && page.place == (if (early.laces.any { it < 255 }) early.page.place else -1L))
                need(page!!.flags == early.page.flags and OggPage.LAST && page.laces.toList() == early.laces && page.raw.copyOfRange(page.bodyAt, page.raw.size).contentEquals(early.body))
            }
            need(other.early == null)
            val moved = other.pages + (if (early != null) 1 else 0) - pages
            open(song).use { ours ->
                each(ours) { page, left, numbered ->
                    if (page == null) need(theirs.readBytes(left.size).contentEquals(left))
                    else need(OggPage.next(theirs).first?.let { page.same(it) && it.number == page.number + if (numbered) moved else 0 } == true)
                }
            }
            need(theirs.read() < 0)
        }
    }

    private fun open(file: File): InputStream = file.inputStream().apply { channel.position(sound) }.buffered(256 * 1024)

    /**
     * Every page from here on, and then what's after them, if anything is. Each with whether it's numbered on from the
     * comments' pages: another song after this one (in the same file) has numbers of its own.
     */
    private fun each(input: InputStream, use: (OggPage?, ByteArray, Boolean) -> Unit) {
        var same = true
        while (true) {
            val (page, left) = OggPage.next(input)
            if (page != null) {
                if (page.flags and OggPage.FIRST != 0) same = false
                use(page, left, same && page.serial == first.serial)
                continue
            }
            if (left.isEmpty()) return
            val more = input.readBytes(64 * 1024 * 1024)
            // Something in the middle that isn't a page, and then more of them: which are whose can't be told.
            if (OggPage.marked(left.drop(1).toByteArray() + more)) throw TagsUnsafe("Something in the sound that isn't a page")
            use(null, left + more, false)
            return
        }
    }

    companion object {
        /** The rest, if that's at most so many bytes. */
        private fun InputStream.readBytes(most: Int): ByteArray {
            val out = ByteArrayOutputStream()
            val b = ByteArray(64 * 1024)
            while (true) {
                val n = read(b)
                if (n < 0) return out.toByteArray()
                out.write(b, 0, n)
                if (out.size() > most) throw TagsUnsafe("Something in the sound that isn't a page")
            }
        }

        fun read(f: RandomAccessFile): OggLayout {
            val input = object : InputStream() {
                override fun read() = f.read()
                override fun read(b: ByteArray, off: Int, len: Int) = f.read(b, off, len)
            }
            f.seek(0)
            fun page() = OggPage.next(input).first ?: throw TagsUnsafe("Not an Ogg, or it's cut short")
            fun kind(b: ByteArray, at: Int, n: Int) = b.size >= at + 7 && b[at].toInt() == n && String(b, at + 1, 6, Charsets.ISO_8859_1) == "vorbis"
            val first = page()
            if (first.flags and OggPage.FIRST == 0 || first.laces.size != 1 || !kind(first.raw, first.bodyAt, 1)) throw TagsUnsafe("Not only Vorbis sound")
            val packets = ArrayList<ByteArray>()
            val packet = ByteArrayOutputStream()
            var early: Early? = null
            var pages = 0
            while (packets.size < 2) {
                val p = page()
                pages++
                if (p.serial != first.serial || p.flags and OggPage.FIRST != 0) throw TagsUnsafe("Not only Vorbis sound")
                if (p.number != first.number + pages || (p.flags and OggPage.CONTINUED != 0) != (packet.size() > 0)) throw TagsUnsafe("A page is missing")
                var at = p.bodyAt
                for ((i, lace) in p.laces.withIndex()) {
                    if (packets.size == 2) {
                        early = Early(p, p.laces.drop(i), p.raw.copyOfRange(at, p.raw.size))
                        break
                    }
                    packet.write(p.raw, at, lace)
                    at += lace
                    if (packet.size() > MAX) throw TagsUnsafe("A tag too big to keep")
                    if (lace < 255) { packets += packet.toByteArray(); packet.reset() }
                }
            }
            if (!kind(packets[0], 0, 3) || !kind(packets[1], 0, 5)) throw TagsUnsafe("Not only Vorbis sound")
            return OggLayout(first, packets[0], packets[1], early, f.filePointer, pages)
        }

        private const val MAX = 128 * 1024 * 1024
    }
}

internal class OggSave private constructor(private val song: File, private val layout: OggLayout, private val seen: Seen) : TaggedSong {
    private val old = Comments.read(layout.comments.copyOfRange(KIND, layout.comments.size))
    private val change = Comments.Change(old)
    override val tag get() = change.tag
    override val unseen get() = change.unseen
    override val had = mapOf(FlacLayout.COMMENTS to old.all)

    override fun edited() = change.comments()?.let { mapOf(FlacLayout.COMMENTS to it) }.orEmpty()

    override fun save(new: Map<String, List<Piece>?>, copies: SongCopies, check: (File) -> Unit) {
        val comments = layout.comments.copyOf(KIND) + change.bytes(new[FlacLayout.COMMENTS].orEmpty())
        copies.save(song, seen, { copy -> copy.outputStream().buffered(256 * 1024).use { layout.write(song, it, comments) } }) { copy ->
            val got = RandomAccessFile(copy, "r").use(OggLayout::read)
            if (!got.comments.contentEquals(comments)) throw TagsUnsafe("The tags didn't come out right")
            layout.sameSound(song, copy, got)
            check(copy)
        }
    }

    companion object {
        /** What a comment packet starts with: its kind, and "vorbis". */
        private const val KIND = 7

        fun open(song: File): OggSave {
            val (layout, seen) = Seen.reading(song, OggLayout::read) { l, _ -> listOf(0L..l.sound) }
            return OggSave(song, layout, seen)
        }
    }
}
