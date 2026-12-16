package app.bobbee.music.data

import org.jaudiotagger.audio.mp3.MP3File
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.Tag
import org.jaudiotagger.tag.TagField
import org.jaudiotagger.tag.id3.AbstractID3v2Frame
import org.jaudiotagger.tag.id3.AbstractID3v2Tag
import org.jaudiotagger.tag.id3.ID3Tags
import org.jaudiotagger.tag.id3.ID3v1Tag
import org.jaudiotagger.tag.id3.ID3v22Frames
import org.jaudiotagger.tag.id3.ID3v22Tag
import org.jaudiotagger.tag.id3.ID3v23Frames
import org.jaudiotagger.tag.id3.ID3v23Tag
import org.jaudiotagger.tag.id3.ID3v24Frames
import org.jaudiotagger.tag.id3.ID3v24Tag
import org.jaudiotagger.tag.id3.framebody.AbstractFrameBodyNumberTotal
import org.jaudiotagger.tag.id3.framebody.AbstractFrameBodyTextInfo
import org.jaudiotagger.tag.id3.framebody.FrameBodyTXXX
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.Channels
import java.util.IdentityHashMap

/**
 * An ID3v2 tag, read strictly: its frames byte for byte, in order. Each [Piece] is a frame without its name and size:
 * its two flag bytes (version 2.2 has none) and everything after them. [size] is all of the tag, with its header.
 * [rest] is what's in the empty room after the frames, if that isn't empty: another tag's remains, or the start of the
 * sound, in a tag that says it's longer than it is. Nothing looks at it there, but it's kept where it is, at the end.
 *
 * Throws [TagsUnsafe] for one that's put together in any way not described here.
 */
internal class Id3(val version: Int, private val flags: Int, val frames: List<Piece>, val size: Int, val rest: ByteArray = ByteArray(0)) {
    private val flagged = if (version == 2) 0 else 2

    /**
     * This tag with [frames] instead, taking up as much room as it did if they fit, with some to spare if not. Its
     * version stays. What was said of the whole tag (its checksum, its order) isn't written again.
     */
    fun with(frames: List<Piece>): ByteArray {
        val out = ByteArrayOutputStream()
        for (f in frames) {
            val size = f.bytes.size - flagged
            out.write(f.id.toByteArray(Charsets.ISO_8859_1))
            when (version) {
                2 -> { if (size >= 1 shl 24) throw TagsUnsafe("More than a frame can hold"); out.write(byteArrayOf((size shr 16).toByte(), (size shr 8).toByte(), size.toByte())) }
                3 -> out.write(ByteBuffer.allocate(4).putInt(size).array())
                else -> out.write(sevenBits(size))
            }
            out.write(f.bytes)
        }
        val needed = 10 + out.size() + if (rest.isEmpty()) 0 else 10 + rest.size
        val whole = if (needed <= size) size else needed + SPARE
        if (whole - 10 >= 1 shl 28) throw TagsUnsafe("More than a tag can hold")
        return ByteArray(whole).also { all ->
            // The marks of a tag that was still being tried out, and (2.4) whose frames say themselves how they're written.
            val kept = flags and when (version) { 4 -> 0xA0; 3 -> 0x20; else -> 0 }
            byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), version.toByte(), 0, kept.toByte()).copyInto(all)
            sevenBits(whole - 10).copyInto(all, 6)
            out.toByteArray().copyInto(all, 10)
            rest.copyInto(all, whole - rest.size)
        }
    }

    /**
     * [frame] as it has to be in this tag. A 2.4 tag can say that all its frames are written with nothing in them that
     * looks like sound, and then a new one has to be too.
     */
    fun fitted(frame: Piece): Piece {
        val bytes = frame.bytes
        if (version != 4 || flags and WITHOUT_SYNC == 0 || frames.any { it === frame } || !needsStuffing(bytes)) return frame
        return Piece(frame.id, byteArrayOf(bytes[0], (bytes[1].toInt() or 2).toByte()) + stuffed(bytes.copyOfRange(2, bytes.size)))
    }

    private fun needsStuffing(b: ByteArray) = (2 until b.size).any { b[it] == FF && (it == b.size - 1 || b[it + 1] == ZERO || b[it + 1].toInt() and 0xE0 == 0xE0) }

    companion object {
        private const val SPARE = 1024
        private const val WITHOUT_SYNC = 0x80
        private const val FF = 0xFF.toByte()
        private const val ZERO = 0.toByte()

        /** How long the tag is whose first ten bytes are [head], or 0 if they aren't one's. */
        fun sizeOf(head: ByteArray): Int {
            if (head.size < 10 || head[0] != 'I'.code.toByte() || head[1] != 'D'.code.toByte() || head[2] != '3'.code.toByte()) return 0
            if (head[3] !in 2..4 || head[4] != ZERO || (6..9).any { head[it] < 0 }) throw TagsUnsafe("A tag of an unknown kind")
            val end = head[3].toInt() == 4 && head[5].toInt() and 0x10 != 0
            return 10 + sevenBits(head, 6) + if (end) 10 else 0
        }

        /** [tag] is all of the tag, as long as [sizeOf] says. */
        fun read(tag: ByteArray): Id3 {
            val version = tag[3].toInt()
            val flags = tag[5].toInt() and 0xFF
            val end = 10 + sevenBits(tag, 6)
            if (tag.size > end && String(tag, end, 3, Charsets.ISO_8859_1) != "3DI") throw TagsUnsafe("A tag without the end it says it has")
            var all = tag.copyOfRange(10, end)
            if (version < 4 && flags and WITHOUT_SYNC != 0) all = unstuffed(all)
            if (version == 2 && flags and 0x40 != 0) throw TagsUnsafe("A compressed tag")
            var at = 0
            if (version > 2 && flags and 0x40 != 0) {
                if (all.size < 4) throw TagsUnsafe("It's cut short")
                at = if (version == 4) sevenBits(all, 0) else 4 + ByteBuffer.wrap(all).int
                if (at !in 6..all.size) throw TagsUnsafe("A tag with a broken header")
            }
            val idSize = if (version == 2) 3 else 4
            val head = if (version == 2) 6 else 10
            fun named(i: Int) = i + head <= all.size && (0 until idSize).all { n ->
                val c = all[i + n].toInt().toChar()
                // Some apps put a 2.2 name of three letters into a 2.3 tag.
                c in 'A'..'Z' || (n > 0 && c in '0'..'9') || (n == 3 && (c == ' ' || c == '\u0000'))
            }
            fun over(i: Int) = i == all.size || (i < all.size && all[i] == ZERO)
            val frames = ArrayList<Piece>()
            while (!over(at)) {
                if (!named(at)) throw TagsUnsafe("Something in the tag that isn't a frame")
                val plain = if (version == 2) (ByteBuffer.wrap(all, at + 2, 4).int and 0xFFFFFF).toLong() else ByteBuffer.wrap(all, at + 4, 4).int.toLong() and 0xFFFFFFFFL
                val seven = if (version > 2 && (4..7).all { all[at + it] >= 0 }) sevenBits(all, at + 4).toLong() else -1L
                // Some apps write 2.4's sizes as 2.3 has them, and the other way round: the one that leads to another frame is meant.
                val size = (if (version == 4) listOf(seven, plain) else listOf(plain, seven)).firstOrNull {
                    it >= 0 && at + head + it <= all.size && (at + head + it).toInt().let { next -> over(next) || named(next) }
                } ?: throw TagsUnsafe("A frame that doesn't fit the tag")
                val next = (at + head + size).toInt()
                frames += Piece(String(all, at, idSize, Charsets.ISO_8859_1), all.copyOfRange(at + if (version == 2) 6 else 8, next))
                at = next
            }
            val rest = (at until all.size).firstOrNull { all[it] != ZERO }?.let { all.copyOfRange(it, all.size) } ?: ByteArray(0)
            if (rest.isNotEmpty() && version < 4 && flags and WITHOUT_SYNC != 0) throw TagsUnsafe("Something in the tag that isn't a frame")
            return Id3(version, flags, frames, tag.size, rest)
        }

        /** The frames of [tag] as jaudiotagger writes them. */
        fun written(tag: AbstractID3v2Tag): List<Piece> {
            val out = ByteArrayOutputStream()
            tag.write(Channels.newChannel(out), 0)
            return read(out.toByteArray()).frames
        }

        private fun sevenBits(b: ByteArray, at: Int): Int = (0..3).fold(0) { n, i -> (n shl 7) or (b[at + i].toInt() and 0x7F) }
        private fun sevenBits(n: Int) = ByteArray(4) { ((n ushr (21 - 7 * it)) and 0x7F).toByte() }

        /** Takes out the zeros put after each FF, so that nothing in the tag looks like sound. */
        private fun unstuffed(b: ByteArray): ByteArray {
            val out = ByteArray(b.size)
            var n = 0
            for (i in b.indices) if (b[i] != ZERO || i == 0 || b[i - 1] != FF) out[n++] = b[i]
            return out.copyOf(n)
        }

        private fun stuffed(b: ByteArray): ByteArray {
            val out = ByteArrayOutputStream(b.size + b.size / 64)
            for (i in b.indices) {
                out.write(b[i].toInt())
                if (b[i] == FF && (i == b.size - 1 || b[i + 1] == ZERO || b[i + 1].toInt() and 0xE0 == 0xE0)) out.write(0)
            }
            return out.toByteArray()
        }
    }
}

/**
 * jaudiotagger's [tag] for an ID3v2 tag, made from [now], the song's own (null if it has none), and what's changed in it
 * since.
 *
 * It's given our frames, so it can't see fewer of them than we do. Left to read the song itself, it stops at a name it
 * doesn't know ("TS2 ", which iTunes wrote), at a short or broken frame, and at one whose size is written the other
 * version's way. It gets the frames with their sizes right, under the names it knows, and without those it can't read.
 * Those stay in the song, and if one belongs to a tag the editor shows, that tag is [unseen].
 */
internal class Id3Change(val now: Id3?, old: ID3v1Tag? = null) {
    private val version = now?.version ?: 3

    /** Each frame of the song as jaudiotagger gets it; null for one it can't read. */
    private val given = IdentityHashMap<Piece, Piece?>()
    private val hidden = HashSet<String>()
    val tag: AbstractID3v2Tag

    /** [tag] before any change. */
    private val written: List<Piece>

    init {
        val all = now?.frames.orEmpty()
        all.forEach { given[it] = runCatching { named(it) }.getOrNull() }
        fun ids(frames: List<Piece>) = frames.groupingBy { it.id }.eachCount()
        val known = all.mapNotNull(given::get)
        // Nearly always it can read them all, at once.
        val whole = if (now == null) null else runCatching { read(version, known).let { it to Id3.written(it) } }.getOrNull()?.takeIf { ids(it.second) == ids(known) }
        if (whole == null) all.forEach { f -> given[f] = given[f]?.takeIf { alone(it) != null } }
        for (f in all) if (given[f] == null && f.says(if (version == 2) 1 else 3)) hidden += nameOf(f)
        val (first, more) = all.mapNotNull(given::get).let { g -> g.partition { f -> !together(f.id) || f.id in PICTURES || g.first { it.id == f.id } === f } }
        tag = if (now == null) started(old) else whole?.first?.takeIf { more.isEmpty() } ?: read(version, first)
        more.forEach(::join)
        written = whole?.second?.takeIf { more.isEmpty() } ?: Id3.written(tag)
    }

    /** The tag a song without one gets: it says what its [old] tag does, as once it's there, that one isn't looked at. */
    private fun started(old: ID3v1Tag?): AbstractID3v2Tag = if (old == null) ID3v23Tag() else ID3v23Tag(old).also { new ->
        // It made "(17) Rock" of one, which is two genres.
        old.getFirst(FieldKey.GENRE).takeIf { it.isNotBlank() }?.let { new.setField(FieldKey.GENRE, it) }
    }

    /** What the tag says before any change, if the song had none. */
    val start: List<Piece> = if (now == null) written else emptyList()

    private val pieces = Pieces(now?.frames.orEmpty().map { (given[it]?.id ?: it.id) to it }, if (now == null) emptyList() else written, { given[it]?.let(::alone) }, ::together)

    val unseen: Set<FieldKey> = TagValues.keys.filterTo(HashSet()) { key ->
        val id = frameOf(key)
        // One with a name of its own: which it is can't be told of one that can't be read.
        if (id.startsWith("TXX")) return@filterTo false
        if (id in hidden) return@filterTo key != FieldKey.TRACK_TOTAL && key != FieldKey.DISC_TOTAL
        if (TagValues.all(tag, key).isNotEmpty() || !id.startsWith("T")) return@filterTo false
        val says = text(tag.getFirstField(id))
        when (key) {
            FieldKey.TRACK, FieldKey.DISC_NO -> says.substringBefore('/')
            FieldKey.TRACK_TOTAL, FieldKey.DISC_TOTAL -> says.substringAfter('/', "")
            else -> says
        }.any { it > ' ' }
    }.apply { if (hidden.any { it in PICTURES }) add(FieldKey.COVER_ART) }

    /** The whole tag with the changes, and all else byte for byte: what jaudiotagger doesn't know or leaves out (chapters, say) stays. Null if there are none. */
    fun frames(): List<Piece>? = Id3.written(tag).takeIf { now != null || it != start }?.let(pieces::with)?.map(base()::fitted)

    fun base(): Id3 = now ?: Id3(version, 0, emptyList(), 0)

    /** What this kind of tag is called in a [TagUndo]: frames of one version don't fit another. */
    val kind = "ID3v2.$version"

    private fun read(version: Int, frames: List<Piece>): AbstractID3v2Tag {
        val bytes = ByteBuffer.wrap(Id3(version, 0, emptyList(), 0).with(frames))
        return when (version) { 2 -> ID3v22Tag(bytes, ""); 3 -> ID3v23Tag(bytes, ""); else -> ID3v24Tag(bytes, "") }
    }

    /** [frame] as jaudiotagger writes it after reading it, or null if it doesn't keep it. */
    private fun alone(frame: Piece): Piece? = runCatching { Id3.written(read(version, listOf(frame))).single() }.getOrNull()

    /** A text has all its values in one frame, and a song's pictures are changed all at once. */
    private fun together(id: String) = id in PICTURES || (id.startsWith("T") && !id.startsWith("TXX"))

    /**
     * [frame] under the name jaudiotagger knows it by in this version of tag. Other apps leave names of an older one (of
     * three letters) or a newer one in a tag, and read them; so does this app where it looks for vibes.
     */
    private fun named(frame: Piece): Piece? {
        if (version == 2) return frame
        // A locked one. jaudiotagger can't read it, and writes it so that nothing after it can be read either.
        if (frame.bytes[1].toInt() and (if (version == 3) 0x40 else 4) != 0) return null
        if (frame.id == "TXXX") return moodOf(frame) ?: frame
        // Packed ones only under their own names.
        if (frame.bytes[1].toInt() != 0) return frame
        val short = frame.id.take(3)
        return when {
            frame.id[3] == ' ' || frame.id[3] == '\u0000' -> {
                if (short == "PIC" && String(frame.bytes, 3, 3, Charsets.ISO_8859_1).uppercase() !in setOf("JPG", "PNG")) return null
                // 2.4 has a date in one frame: it can't be made of only the day or the time.
                if (version == 4 && (short == "TDA" || short == "TIM")) return null
                val old = read(2, listOf(Piece(short, frame.bytes.copyOfRange(2, frame.bytes.size))))
                Id3.written(if (version == 3) ID3v23Tag(old) else ID3v24Tag(old)).single()
            }
            frame.id == "TDRC" && version == 3 -> Id3.written(ID3v23Tag(read(4, listOf(frame)))).first { it.id == "TYER" }
            frame.id == "TYER" && version == 4 -> Id3.written(ID3v24Tag(read(3, listOf(frame)))).single()
            frame.id == "TMOO" && version == 3 -> mood(values(read(4, listOf(frame)).getFirstField(frame.id)), ID3v23Tag())
            else -> frame
        }
    }

    /** What [frame] is called in this version of tag, as far as that can be told without reading it. */
    private fun nameOf(frame: Piece): String = when {
        version > 2 && frame.id[3] !in '0'..'Z' -> frame.id.take(3).let { if (version == 3) ID3Tags.convertFrameID22To23(it) else if (it == "TYE") "TDRC" else ID3Tags.convertFrameID22To24(it) } ?: frame.id
        version == 3 && frame.id == "TDRC" -> "TYER"
        version == 4 && frame.id == "TYER" -> "TDRC"
        else -> frame.id
    }

    /** [frame] as a vibe, if it's one by a name jaudiotagger doesn't know: in 2.4 they have a frame of their own, and in 2.3 it only knows "MOOD" in capitals. */
    private fun moodOf(frame: Piece): Piece? {
        if (!String(frame.bytes, 0, minOf(24, frame.bytes.size), Charsets.ISO_8859_1).filter { it in 'A'..'z' }.startsWith("MOOD", ignoreCase = true)) return null
        val field = read(version, listOf(frame)).getFirstField(frame.id)
        val name = (body(field) as FrameBodyTXXX).description
        if (!name.equals("MOOD", ignoreCase = true) || (version == 3 && name == "MOOD")) return null
        return mood(values(field), if (version == 3) ID3v23Tag() else ID3v24Tag())
    }

    private fun mood(values: List<String>, into: AbstractID3v2Tag): Piece {
        val field = into.createField(FieldKey.MOOD, values.first())
        values.drop(1).forEach((body(field) as AbstractFrameBodyTextInfo)::addTextValue)
        return Id3.written(into.apply { setField(field) }).single()
    }

    private fun body(field: TagField?) = (field as? AbstractID3v2Frame)?.body
    private fun values(field: TagField?): List<String> = (body(field) as? AbstractFrameBodyTextInfo)?.values.orEmpty()

    /** What's written in [field]; of a track number, all of it ("3/12"). */
    private fun text(field: TagField?): String = body(field).let { (it as? AbstractFrameBodyNumberTotal)?.text ?: it?.userFriendlyValue }.orEmpty()

    /** [more] is another frame of an id that should only have one. Its values go with those of the first, so that they're all shown. */
    private fun join(more: Piece) {
        val into = tag.getFirstField(more.id)
        val from = read(version, listOf(more)).getFirstField(more.id)
        val have = body(into) as? AbstractFrameBodyTextInfo
        when {
            more.id == "TYER" || more.id == "TDRC" -> if (text(from).take(4) != text(into).take(4)) hidden += more.id
            have == null -> if (text(from) != text(into)) hidden += more.id
            else -> values(from).filter { it.isNotBlank() && it !in values(into) }.forEach(have::addTextValue)
        }
    }

    /** The frame [key] is in. */
    private fun frameOf(key: FieldKey): String = when (version) {
        2 -> ID3v22Frames.getInstanceOf().getId3KeyFromGenericKey(key).frameId
        3 -> ID3v23Frames.getInstanceOf().getId3KeyFromGenericKey(key).frameId
        else -> ID3v24Frames.getInstanceOf().getId3KeyFromGenericKey(key).frameId
    }

    private companion object { val PICTURES = setOf("APIC", "PIC") }
}

/** An MP3: its ID3v2 tag, then the sound and whatever else there is, none of which changes. */
internal class Mp3Save private constructor(private val song: File, old: ID3v1Tag?, private val now: Id3?, private val seen: Seen) : TaggedSong {
    private val change = Id3Change(now, old)
    override val tag: Tag = change.tag
    override val unseen = change.unseen
    override val had = mapOf(change.kind to now?.frames)
    override val start = change.start

    override fun edited() = change.frames()?.let { mapOf(change.kind to it) }.orEmpty()

    override fun save(new: Map<String, List<Piece>?>, copies: SongCopies, check: (File) -> Unit) {
        val frames = new.getValue(change.kind)
        val base = change.base()
        val tag = if (frames == null && base.rest.isEmpty()) ByteArray(0) else base.with(frames.orEmpty())
        val start = (now?.size ?: 0).toLong()
        copies.save(song, seen, { copy ->
            RandomAccessFile(song, "r").use { f -> copy.outputStream().use { out -> out.write(tag); FileParts.copy(f, start, f.length(), out) } }
        }) { copy ->
            RandomAccessFile(song, "r").use { was -> RandomAccessFile(copy, "r").use { f ->
                val got = read(f)
                if (tag.isEmpty() != (got == null)) throw TagsUnsafe("The tag didn't come out right")
                if (got != null && (got.version != base.version || got.frames != frames.orEmpty() || !got.rest.contentEquals(base.rest))) throw TagsUnsafe("The tag didn't come out right")
                if (!FileParts.same(was, start, was.length(), f, tag.size.toLong(), f.length())) throw TagsUnsafe("The sound wouldn't be the same")
            } }
            check(copy)
        }
    }

    companion object {
        fun open(song: File): Mp3Save {
            val (tag, seen) = Seen.reading(song, ::read) { tag, end ->
                val start = (tag?.size ?: 0).toLong()
                // The end too, where the older kinds of tags are.
                listOf(0L..start, maxOf(start, end - 4096)..end)
            }
            // It also checks that this is an MP3. The other tag one can have is short, and at its end.
            val af = MP3File(song, MP3File.LOAD_IDV1TAG, true)
            return Mp3Save(song, af.iD3v1Tag.takeIf { af.hasID3v1Tag() }, tag, seen)
        }

        private fun read(f: RandomAccessFile): Id3? {
            val size = Id3.sizeOf(FileParts.bytes(f, 0, minOf(10, f.length())))
            return if (size == 0) null else Id3.read(FileParts.bytes(f, 0, size.toLong()))
        }
    }
}
