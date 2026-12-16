package app.bobbee.music.data

import org.jaudiotagger.audio.flac.metadatablock.MetadataBlockDataPicture
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.flac.FlacTag
import org.jaudiotagger.tag.vorbiscomment.VorbisCommentCreator
import org.jaudiotagger.tag.vorbiscomment.VorbisCommentTag
import org.jaudiotagger.tag.vorbiscomment.VorbisCommentTagField
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The comments of a FLAC or an Ogg ("TITLE=…"), byte for byte: who wrote them, each one, and anything after them. */
internal class Comments(private val vendor: ByteArray, val all: List<Piece>, private val rest: ByteArray) {
    fun with(comments: List<Piece>): ByteArray {
        val parts = listOf(vendor) + comments.map { it.bytes }
        val out = ByteBuffer.allocate(4 + parts.sumOf { 4 + it.size } + rest.size).order(ByteOrder.LITTLE_ENDIAN)
        parts.forEachIndexed { i, p -> out.putInt(p.size).put(p); if (i == 0) out.putInt(comments.size) }
        return out.put(rest).array()
    }

    companion object {
        private val otherNames = mapOf(
            FieldKey.TRACK_TOTAL to setOf("TOTALTRACKS"), FieldKey.DISC_TOTAL to setOf("TOTALDISCS"), FieldKey.YEAR to setOf("YEAR"),
            FieldKey.ALBUM_ARTIST to setOf("ALBUM_ARTIST"), FieldKey.COMMENT to setOf("DESCRIPTION"), FieldKey.LYRICS to setOf("UNSYNCEDLYRICS", "UNSYNCED LYRICS"),
        )

        fun read(bytes: ByteArray): Comments {
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            fun next(): ByteArray {
                val size = if (b.remaining() >= 4) b.int else -1
                if (size !in 0..b.remaining()) throw TagsUnsafe("Comments that are cut short")
                return ByteArray(size).also { b.get(it) }
            }
            val vendor = next()
            val count = if (b.remaining() >= 4) b.int else -1
            if (count < 0) throw TagsUnsafe("Comments that are cut short")
            val all = ArrayList<Piece>()
            repeat(count) { next().let { all += Piece(name(it), it) } }
            return Comments(vendor, all, ByteArray(b.remaining()).also { b.get(it) })
        }

        private fun name(comment: ByteArray): String = String(comment, Charsets.UTF_8).substringBefore('=', "").uppercase()

        /** As jaudiotagger writes them. */
        private fun written(tag: VorbisCommentTag) = read(VorbisCommentCreator().convertMetadata(tag, false).array())
        private fun alone(comment: Piece): Piece? = runCatching { VorbisCommentTagField(comment.bytes).rawContent.let { raw -> raw.copyOfRange(4, raw.size).let { Piece(name(it), it) } } }.getOrNull()
    }

    /**
     * jaudiotagger's [tag] for the comments in [now] (null if there are none), and what's changed in it since. It's given
     * all of them: left to read the song itself, it stops at one over 10 MB, which a big cover in an Ogg is.
     */
    class Change(private val now: Comments?) {
        val tag: VorbisCommentTag = VorbisCommentTag.createNewTag().apply { now?.all?.forEach { addField(VorbisCommentTagField(it.bytes)) } }
        private val pieces = Pieces(now?.all.orEmpty().map { (alone(it)?.id ?: it.id) to it }, if (now == null) emptyList() else written(tag).all, ::alone)

        /** Tags the song has only under another app's name for them, which the editor doesn't show. */
        val unseen: Set<FieldKey> = otherNames.filterTo(HashMap()) { (key, names) ->
            TagValues.all(tag, key).isEmpty() && now?.all.orEmpty().any { c -> c.id in names && String(c.bytes).substringAfter('=').isNotBlank() }
        }.keys

        /** All the comments with the changes, or null if there are none. */
        fun comments(): List<Piece>? = pieces.with(written(tag).all)

        fun bytes(comments: List<Piece>): ByteArray = (now ?: written(tag)).with(comments)
    }
}

/**
 * A FLAC: perhaps another kind of tag, then blocks (what the sound is like, comments, pictures, places to seek to…),
 * then the sound, which starts at [sound]. [blocks] has all but the empty ones, each with its kind as its id.
 */
internal class FlacLayout(val start: Long, val blocks: List<Piece>, val sound: Long) {
    /** The front of the file again with [blocks], taking up as much room as before if they fit. */
    fun with(blocks: List<Piece>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(MARK)
        val spare = sound - start - 4 - blocks.sumOf { 4L + it.bytes.size }
        // An empty block is at least its own four bytes.
        val empty = if (spare == 0L) -1 else if (spare >= 4) minOf(spare - 4, BIGGEST.toLong()).toInt() else SPARE
        blocks.forEachIndexed { i, b -> block(out, b.id.toInt(), b.bytes, last = empty < 0 && i == blocks.lastIndex) }
        if (empty >= 0) block(out, PADDING, ByteArray(empty), last = true)
        return out.toByteArray()
    }

    private fun block(out: ByteArrayOutputStream, kind: Int, bytes: ByteArray, last: Boolean) {
        if (bytes.size > BIGGEST) throw TagsUnsafe("More than a block can hold")
        DataOutputStream(out).writeInt((if (last) 1 shl 31 else 0) or (kind shl 24) or bytes.size)
        out.write(bytes)
    }

    companion object {
        const val PADDING = 1
        const val COMMENTS = "4"
        const val PICTURE = "6"
        private const val BIGGEST = 0xFFFFFF
        private const val SPARE = 4096
        private val MARK = "fLaC".toByteArray()

        fun read(f: RandomAccessFile): FlacLayout {
            val start = Id3.sizeOf(FileParts.bytes(f, 0, minOf(10, f.length()))).toLong()
            if (!FileParts.bytes(f, start, start + 4).contentEquals(MARK)) throw TagsUnsafe("Not a FLAC")
            var at = start + 4
            val blocks = ArrayList<Piece>()
            do {
                val head = ByteBuffer.wrap(FileParts.bytes(f, at, at + 4)).int
                val kind = (head ushr 24) and 0x7F
                val end = at + 4 + (head and BIGGEST)
                if (kind == 127) throw TagsUnsafe("A broken block")
                if (kind != PADDING) blocks += Piece(kind.toString(), FileParts.bytes(f, at + 4, end))
                at = end
            } while (head >= 0)
            if (blocks.firstOrNull()?.id != "0" || blocks.count { it.id == "0" } > 1) throw TagsUnsafe("It doesn't say what the sound is like")
            if (blocks.count { it.id == COMMENTS } > 1) throw TagsUnsafe("Two lists of comments")
            val sound = FileParts.bytes(f, at, at + 2)
            if (sound[0].toInt() != -1 || sound[1].toInt() and 0xFE != 0xF8) throw TagsUnsafe("The sound isn't after the blocks")
            return FlacLayout(start, blocks, at)
        }
    }
}

internal class FlacSave private constructor(private val song: File, private val layout: FlacLayout, private val seen: Seen) : TaggedSong {
    private val old = layout.blocks.find { it.id == FlacLayout.COMMENTS }?.let { Comments.read(it.bytes) }
    private val comments = Comments.Change(old)
    private val was = layout.blocks.filter { it.id == FlacLayout.PICTURE }
    override val tag = FlacTag(comments.tag, was.mapNotNull { runCatching { picture(it) }.getOrNull() })
    private val pictures = Pieces(was.map { it.id to it }, pictures(), ::alone, together = { true })
    override val unseen = if (tag.images.size < was.size) comments.unseen + FieldKey.COVER_ART else comments.unseen

    /** The comments are a kind of their own: [HERE] is where they go among the blocks. */
    override val had = mapOf(BLOCKS to layout.blocks.map { if (it.id == FlacLayout.COMMENTS) HERE else it }, FlacLayout.COMMENTS to old?.all)

    private fun pictures() = tag.images.map { Piece(FlacLayout.PICTURE, it.rawContent) }
    private fun picture(p: Piece) = MetadataBlockDataPicture(ByteBuffer.wrap(p.bytes))
    private fun alone(p: Piece): Piece? = runCatching { Piece(p.id, picture(p).rawContent) }.getOrNull()

    override fun edited(): Map<String, List<Piece>> {
        val new = HashMap<String, List<Piece>>()
        comments.comments()?.let { new[FlacLayout.COMMENTS] = it }
        pictures.with(pictures())?.let { now ->
            // Where the first one was, or after the rest.
            val blocks = had.getValue(BLOCKS)!!
            val at = blocks.indexOfFirst { it.id == FlacLayout.PICTURE }.let { if (it < 0) blocks.size else it }
            new[BLOCKS] = blocks.take(at) + now + blocks.drop(at).filter { it.id != FlacLayout.PICTURE }
        }
        return new
    }

    override fun save(new: Map<String, List<Piece>?>, copies: SongCopies, check: (File) -> Unit) {
        val text = (if (FlacLayout.COMMENTS in new) new[FlacLayout.COMMENTS] else old?.all)?.let { Piece(FlacLayout.COMMENTS, comments.bytes(it)) }
        val all = new[BLOCKS] ?: had.getValue(BLOCKS)!!
        val blocks = (if (HERE in all) all else all + HERE).mapNotNull { if (it === HERE) text else it }

        val front = layout.with(blocks)
        copies.save(song, seen, { copy ->
            RandomAccessFile(song, "r").use { f -> copy.outputStream().use { out ->
                FileParts.copy(f, 0, layout.start, out)
                out.write(front)
                FileParts.copy(f, layout.sound, f.length(), out)
            } }
        }) { copy ->
            RandomAccessFile(song, "r").use { was -> RandomAccessFile(copy, "r").use { f ->
                val got = FlacLayout.read(f)
                if (got.blocks != blocks || got.start != layout.start || !FileParts.same(was, 0, layout.start, f, 0, got.start)) throw TagsUnsafe("The tags didn't come out right")
                if (!FileParts.same(was, layout.sound, was.length(), f, got.sound, f.length())) throw TagsUnsafe("The sound wouldn't be the same")
            } }
            check(copy)
        }
    }

    companion object {
        private const val BLOCKS = "blocks"
        private val HERE = Piece(FlacLayout.COMMENTS, ByteArray(0))

        fun open(song: File): FlacSave {
            val (layout, seen) = Seen.reading(song, FlacLayout::read) { l, _ -> listOf(0L..l.sound) }
            return FlacSave(song, layout, seen)
        }
    }
}
