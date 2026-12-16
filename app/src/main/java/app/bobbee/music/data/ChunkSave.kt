package app.bobbee.music.data

import org.jaudiotagger.audio.wav.WavTagWriter
import org.jaudiotagger.audio.wav.chunk.WavInfoChunk
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.Tag
import org.jaudiotagger.tag.TagOptionSingleton
import org.jaudiotagger.tag.aiff.AiffTag
import org.jaudiotagger.tag.wav.WavTag
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * A WAV or an AIFF: a [head] of 12 bytes that says which, then [chunks], one after the other: the sound, what it's
 * like, the tags… Anything after the [end] isn't part of it.
 */
internal class Chunks(private val head: ByteArray, val chunks: List<Chunk>, val end: Long) {
    /**
     * [from]..[to] is what's in it, and [next] is where the next one starts: an odd number of bytes has one more after
     * it. [tag] is what's in it, if it's one of the kinds that hold tags.
     */
    class Chunk(val id: String, val from: Long, val to: Long, val next: Long, val tag: ByteArray?) {
        fun with(tag: ByteArray) = Chunk(id, from, to, next, tag)
    }

    val wav = head[3] == 'F'.code.toByte() && head[0] == 'R'.code.toByte()
    private val order = if (wav) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN

    /** Writes [f], which has this layout, to [to] with [chunks] instead. */
    fun write(f: RandomAccessFile, to: File, chunks: List<Chunk>) {
        to.outputStream().buffered(256 * 1024).use { out ->
            fun size(c: Chunk) = c.tag?.size?.toLong() ?: (c.to - c.from)
            val all = 4 + chunks.sumOf { 8 + size(it) + size(it) % 2 }
            if (all > Int.MAX_VALUE) throw TagsUnsafe("Too big")
            fun number(n: Long) = ByteBuffer.allocate(4).order(order).putInt(n.toInt()).array()
            out.write(head, 0, 4)
            out.write(number(all))
            out.write(head, 8, 4)
            for (c in chunks) {
                out.write(c.id.toByteArray(Charsets.ISO_8859_1))
                out.write(number(size(c)))
                if (c.tag != null) out.write(c.tag) else FileParts.copy(f, c.from, c.next, out)
                if (size(c) % 2 == 1L && (c.tag != null || c.next == c.to)) out.write(0)
            }
            FileParts.copy(f, end, f.length(), out)
        }
    }

    fun check(f: RandomAccessFile, copy: RandomAccessFile, wanted: List<Chunk>) {
        val got = read(copy)
        if (!got.head.copyOfRange(8, 12).contentEquals(head.copyOfRange(8, 12)) || got.chunks.map { it.id } != wanted.map { it.id }) throw TagsUnsafe("The parts wouldn't be the same")
        for ((now, want) in got.chunks.zip(wanted)) {
            if (want.tag != null) { if (!want.tag.contentEquals(now.tag)) throw TagsUnsafe("The tags didn't come out right") }
            else if (now.to - now.from != want.to - want.from || !FileParts.same(f, want.from, want.next, copy, now.from, now.from + want.next - want.from)) throw TagsUnsafe("The sound wouldn't be the same")
        }
        if (!FileParts.same(f, end, f.length(), copy, got.end, copy.length())) throw TagsUnsafe("What's after the sound wouldn't be the same")
    }

    companion object {
        const val INFO = "LIST"
        val ID3 = setOf("id3 ", "ID3 ")

        fun read(f: RandomAccessFile): Chunks {
            val head = FileParts.bytes(f, 0, 12)
            val kind = String(head, Charsets.ISO_8859_1).removeRange(4, 8)
            val order = when (kind) { "RIFFWAVE" -> ByteOrder.LITTLE_ENDIAN; "FORMAIFF", "FORMAIFC" -> ByteOrder.BIG_ENDIAN; else -> throw TagsUnsafe("Not a plain WAV or AIFF") }
            val size = ByteBuffer.wrap(head).order(order).getInt(4).toLong() and 0xFFFFFFFFL
            val end = 8 + size
            if (end > f.length() || size < 4) throw TagsUnsafe("It's cut short, or its size is wrong")
            val chunks = ArrayList<Chunk>()
            var at = 12L
            while (at < end) {
                val b = ByteBuffer.wrap(FileParts.bytes(f, at, at + 8)).order(order)
                val id = String(b.array(), 0, 4, Charsets.ISO_8859_1)
                val from = at + 8
                val to = from + (b.getInt(4).toLong() and 0xFFFFFFFFL)
                if (to > end || id.any { it !in ' '..'~' }) throw TagsUnsafe("It's cut short, or a size in it is wrong")
                val tagged = id in ID3 || (id == INFO && order == ByteOrder.LITTLE_ENDIAN && to - from >= 4 && String(FileParts.bytes(f, from, from + 4), Charsets.ISO_8859_1) == "INFO")
                // The last one can do without the byte after it.
                at = minOf(end, to + (to - from) % 2)
                chunks += Chunk(id, from, to, at, if (tagged) FileParts.bytes(f, from, to) else null)
            }
            return Chunks(head, chunks, end)
        }
    }
}

internal class ChunkSave private constructor(private val song: File, private val layout: Chunks, private val seen: Seen) : TaggedSong {
    private val id3 = layout.chunks.filter { it.id in Chunks.ID3 }.also { if (it.size > 1) throw TagsUnsafe("Two tags") }.firstOrNull()
    private val info = layout.chunks.filter { it.id == Chunks.INFO && it.tag != null }.also { if (it.size > 1) throw TagsUnsafe("Two lists of tags") }.firstOrNull()

    private val frames = Id3Change(id3?.tag?.let { t -> if (t.isEmpty() || (Id3.sizeOf(t) != t.size && Id3.sizeOf(t) + 1 != t.size)) throw TagsUnsafe("A tag with something after it"); Id3.read(t) })
    private val listed: List<Piece>? = info?.tag?.let { texts(it) }

    /** Made from what we read here, as jaudiotagger goes no further in a list than a name with a number in it. */
    override val tag: Tag = if (!layout.wav) AiffTag().apply { iD3Tag = frames.tag; isExistingId3Tag = id3 != null } else {
        WavTag(TagOptionSingleton.getInstance().wavOptions).apply {
            iD3Tag = frames.tag
            isExistingId3Tag = id3 != null
            val list = WavInfoChunk(this, "")
            isExistingInfoTag = info != null
            listed.orEmpty().forEach { runCatching { list.readChunks(one(it)) } }
        }
    }
    private val texts = (tag as? WavTag)?.let { t -> Pieces(listed.orEmpty().map { (alone(it)?.id ?: it.id) to it }, if (info == null) emptyList() else written(t), ::alone) }

    override val had = mapOf(frames.kind to frames.now?.frames) + if (layout.wav) mapOf(Chunks.INFO to listed) else emptyMap()

    /** Also what's only in the other places a WAV or an AIFF has for tags: where there's an ID3 tag, that's the one shown. */
    override val unseen: Set<FieldKey> = (if (id3 != null || info == null) frames.unseen else emptySet()) + elsewhere.filter { (key, ids) ->
        TagValues.all(tag, key).isEmpty() && (listed.orEmpty().any { it.id in ids && it.says() } || (!layout.wav && layout.chunks.any { it.id in ids && it.to > it.from }))
    }.keys

    override fun edited(): Map<String, List<Piece>> = listOfNotNull(
        frames.frames()?.let { frames.kind to it },
        texts?.with(written(tag as WavTag))?.let { Chunks.INFO to it },
    ).toMap()

    override fun save(new: Map<String, List<Piece>?>, copies: SongCopies, check: (File) -> Unit) {
        val chunks = layout.chunks.toMutableList()
        fun put(old: Chunks.Chunk?, id: String, bytes: ByteArray?) {
            if (old != null) { val at = chunks.indexOf(old); if (bytes == null) chunks.removeAt(at) else chunks[at] = old.with(bytes) }
            else if (bytes != null) chunks += Chunks.Chunk(id, 0, 0, 0, bytes)
        }
        for ((kind, pieces) in new) {
            if (kind == Chunks.INFO) put(info, Chunks.INFO, pieces?.let { "INFO".toByteArray() + it.fold(ByteArrayOutputStream()) { out, p -> out.also { text(it, p) } }.toByteArray() })
            else put(id3, if (layout.wav) "id3 " else "ID3 ", pieces?.let(frames.base()::with))
        }
        copies.save(song, seen, { copy -> RandomAccessFile(song, "r").use { layout.write(it, copy, chunks) } }) { copy ->
            RandomAccessFile(song, "r").use { was -> RandomAccessFile(copy, "r").use { layout.check(was, it, chunks) } }
            check(copy)
        }
    }

    companion object {
        /** Other places for tags: the texts of a WAV's list (some have two names, or one jaudiotagger doesn't show), and an AIFF's own chunks. */
        private val elsewhere = mapOf(
            FieldKey.TITLE to setOf("INAM", "NAME"), FieldKey.ARTIST to setOf("IART", "AUTH"), FieldKey.ALBUM to setOf("IPRD"), FieldKey.ALBUM_ARTIST to setOf("iaar", "ISTR"),
            FieldKey.TRACK to setOf("ITRK", "itrk", "IPRT"), FieldKey.TRACK_TOTAL to setOf("IFRM"), FieldKey.YEAR to setOf("ICRD"), FieldKey.GENRE to setOf("IGNR"),
            FieldKey.COMPOSER to setOf("IMUS"), FieldKey.COMMENT to setOf("ICMT", "ANNO", "COMT"),
        )

        fun open(song: File): ChunkSave {
            val (layout, seen) = Seen.reading(song, Chunks::read) { l, _ ->
                listOf(0L..12L) + l.chunks.filter { it.tag != null }.map { it.from..it.to }
            }
            return ChunkSave(song, layout, seen)
        }

        /** The texts of an INFO list, each with its name. */
        private fun texts(info: ByteArray): List<Piece> {
            val b = ByteBuffer.wrap(info).order(ByteOrder.LITTLE_ENDIAN)
            b.position(4)
            val all = ArrayList<Piece>()
            while (b.remaining() >= 8) {
                val id = ByteArray(4).also { b.get(it) }
                val size = b.int
                if (size !in 0..b.remaining() || id.any { it.toInt().toChar() !in ' '..'~' }) throw TagsUnsafe("A broken list of tags")
                all += Piece(String(id, Charsets.ISO_8859_1), ByteArray(size).also { b.get(it) })
                if (size % 2 == 1 && b.hasRemaining()) b.get()
            }
            while (b.hasRemaining()) if (b.get() != 0.toByte()) throw TagsUnsafe("A broken list of tags")
            return all
        }

        private fun text(out: ByteArrayOutputStream, p: Piece) {
            out.write(p.id.toByteArray(Charsets.ISO_8859_1))
            out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(p.bytes.size).array())
            out.write(p.bytes)
            if (p.bytes.size % 2 == 1) out.write(0)
        }

        private fun written(tag: WavTag): List<Piece> = WavTagWriter("").convertInfoChunk(tag).let { b -> texts(ByteArray(b.remaining()).also { b.get(it) }) }

        private fun one(p: Piece): ByteBuffer = ByteBuffer.wrap(ByteArrayOutputStream().also { text(it, p) }.toByteArray()).order(ByteOrder.LITTLE_ENDIAN)

        private fun alone(p: Piece): Piece? = runCatching {
            val tag = WavTag(TagOptionSingleton.getInstance().wavOptions)
            WavInfoChunk(tag, "").readChunks(one(p))
            written(tag).single()
        }.getOrNull()
    }
}
