package app.bobbee.music.data

import org.jaudiotagger.audio.AudioFile
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.TagField
import org.jaudiotagger.tag.TagTextField
import org.jaudiotagger.tag.mp4.Mp4Tag
import org.jaudiotagger.tag.mp4.Mp4TagField
import org.jaudiotagger.tag.mp4.field.Mp4FieldType
import org.jaudiotagger.tag.mp4.field.Mp4TagCoverField
import org.jaudiotagger.tag.mp4.field.Mp4TagReverseDnsField
import org.jaudiotagger.tag.mp4.field.Mp4TagTextField
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer

/**
 * Saves an M4A's tags without losing or breaking anything else in the file.
 *
 * jaudiotagger reads only the first value of an item that holds several (artists, genres, MusicBrainz IDs) and writes
 * the file back with just that one, so even a rating cost a song its other artists. It also writes straight into the
 * file. Here every item a save doesn't change goes back byte for byte, into a copy beside the file. The copy is read
 * again and compared with the file ([Mp4Layout]), and takes its place only if nothing but the changed tags differs.
 * Otherwise the save fails ([TagsUnsafe]) and the file stays as it was.
 */
internal class Mp4Save private constructor(private val af: AudioFile, override val tag: Mp4Tag, private val layout: Mp4Layout, private val seen: Seen) : TaggedSong {
    private val file: File = af.file

    /** Each item as jaudiotagger would write it, before any change: what differs from this at the end was changed. */
    private val before: Map<String, ByteArray>

    init {
        // All of an item's values, so they can be seen and changed like those of any other file.
        for ((id, items) in layout.byId) {
            val values = items.flatMap { it.values ?: listOf(null) }.filterNotNull()
            if (values.size < 2 || items.any { it.values == null } || tag.getFields(id).any { it !is TagTextField }) continue
            tag.deleteField(id)
            values.forEach { tag.addField(text(id, it)) }
        }
        before = ids().associateWith(::written)
    }

    override val had = mapOf(ITEMS to layout.items.map { Piece(it.id, it.bytes) })

    /** jaudiotagger leaves out an item whose value isn't of the kind it should be: some apps wrote a BPM as kind 15, meaning 0x15. */
    override val unseen: Set<FieldKey> = TagValues.keys.filterTo(HashSet()) { key ->
        // These two are numbers in one item, with zeros for what it doesn't say.
        val none = key == FieldKey.TRACK_TOTAL || key == FieldKey.DISC_TOTAL
        !none && TagValues.all(tag, key).isEmpty() && layout.byId[Mp4Tag.getMapping()[key]?.fieldName].orEmpty().any { it.says }
    }

    private fun ids(): Set<String> = tag.fields.asSequence().mapTo(LinkedHashSet()) { it.id }

    /** The [id] item (or items) as they'd be written. Several texts or covers go into one item, as one data box each. */
    private fun written(id: String): ByteArray {
        val fields = tag.getFields(id)
        val out = ByteArrayOutputStream()
        val first = fields.firstOrNull() ?: return out.toByteArray()
        if (fields.any { it !is Mp4TagField || (it !is TagTextField && it !is Mp4TagCoverField) }) {
            fields.forEach { out.write(it.rawContent) }
            return out.toByteArray()
        }
        val head = first.rawContent
        val more = fields.drop(1).map { (it as Mp4TagField).rawContentDataOnly }
        DataOutputStream(out).run { writeInt(head.size + more.sumOf { it.size }); write(head, 4, head.size - 4); more.forEach { write(it) } }
        return out.toByteArray()
    }

    override fun edited(): Map<String, List<Piece>> {
        val changed = (before.keys + ids()).filterTo(HashSet()) { id ->
            !(before[id] ?: ByteArray(0)).contentEquals(written(id))
        }
        if (changed.isEmpty()) return emptyMap()
        // Values that couldn't be shown can't be replaced unseen.
        layout.byId.forEach { (id, items) ->
            if (id in changed && id != COVER && items.sumOf { it.data } > 1 && items.any { it.values == null }) throw TagsUnsafe("$id holds more than can be shown")
        }
        // In the order they were in, with new ones after them.
        val items = ArrayList<Piece>()
        for (i in layout.items) if (i.id !in changed) items += Piece(i.id, i.bytes) else if (items.none { it.id == i.id }) items += Piece(i.id, written(i.id))
        for (id in changed.sorted()) if (id !in layout.byId) items += Piece(id, written(id))
        return mapOf(ITEMS to items.filter { it.bytes.isNotEmpty() })
    }

    override fun save(new: Map<String, List<Piece>?>, copies: SongCopies, check: (File) -> Unit) {
        val wanted = new.getValue(ITEMS).orEmpty().groupBy { it.id }.mapValues { (_, items) -> items.fold(ByteArray(0)) { all, i -> all + i.bytes } }
        copies.save(file, seen, { write(it, wanted) }) { copy -> compare(copy, wanted); check(copy) }
    }

    private fun write(copy: File, wanted: Map<String, ByteArray>) {
        if (layout.inFragments) return layout.write(file, copy, wanted.values.toList())
        // Made up by jaudiotagger: it takes another app's item that holds a picture for a cover. The item itself is kept above.
        for (id in before.keys + ids()) tag.deleteField(id)
        for ((id, bytes) in wanted) tag.addField(Kept(id, bytes))
        file.inputStream().use { i -> copy.outputStream().use { i.copyTo(it, 256 * 1024) } }
        af.file = copy
        try { af.commit() } finally { af.file = file }
        layout.moveWideOffsets(Mp4Layout.read(copy), copy)
    }

    private fun compare(copy: File, wanted: Map<String, ByteArray>) {
        val now = Mp4Layout.read(copy)
        layout.sameButForTags(file, now, copy)
        for (id in now.byId.keys) if (id !in wanted) throw TagsUnsafe("$id wasn't there before")
        for ((id, bytes) in wanted) {
            val got = now.byId[id].orEmpty().fold(ByteArray(0)) { all, i -> all + i.bytes }
            if (!got.contentEquals(bytes)) throw TagsUnsafe("$id didn't come out right")
        }
    }

    /** An item written exactly as given. */
    private class Kept(id: String, private val bytes: ByteArray) : Mp4TagField(id) {
        override fun getRawContent(): ByteArray = bytes
        override fun getDataBytes(): ByteArray = bytes
        override fun getFieldType(): Mp4FieldType = Mp4FieldType.IMPLICIT
        override fun build(data: ByteBuffer) {}
        override fun copyContent(field: TagField) {}
        override fun isBinary() = true
        override fun isEmpty() = false
        override fun toString() = id
    }

    companion object {
        private const val COVER = "covr"
        private const val ITEMS = "ilst"

        /** Throws [TagsUnsafe] if [song] can't be changed safely. */
        fun open(song: File): Mp4Save {
            val (layout, seen) = Seen.reading(song, Mp4Layout::read) { l, _ -> listOf(l.index) }
            val af = AudioFileIO.read(song)
            return Mp4Save(af, af.tagOrCreateAndSetDefault as Mp4Tag, layout, seen)
        }

        private fun text(id: String, value: String): TagField {
            if (!id.startsWith("----:")) return Mp4TagTextField(id, value)
            val (_, issuer, name) = id.split(":", limit = 3)
            return Mp4TagReverseDnsField(id, issuer, name, value)
        }
    }
}
