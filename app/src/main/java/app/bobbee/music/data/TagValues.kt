package app.bobbee.music.data

import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.Tag
import org.jaudiotagger.tag.TagField
import org.jaudiotagger.tag.TagTextField
import org.jaudiotagger.tag.aiff.AiffTag
import org.jaudiotagger.tag.id3.AbstractID3v2Frame
import org.jaudiotagger.tag.id3.ID3v23Tag
import org.jaudiotagger.tag.id3.framebody.FrameBodyCOMM
import org.jaudiotagger.tag.id3.framebody.FrameBodyUSLT
import org.jaudiotagger.tag.mp4.Mp4Tag
import org.jaudiotagger.tag.mp4.field.Mp4TagTextField
import org.jaudiotagger.tag.wav.WavTag

/** A value this kind of file can't hold, such as "3/12" as the track number of an M4A. Nothing is saved then. */
class TagRefused(val key: FieldKey, val value: String, cause: Throwable? = null) : Exception("$key can't be “$value”", cause)

/**
 * A file's tags as the editor shows them, and back into the file.
 *
 * A tag can hold several values: two artists, say, each as its own value. The editor shows them in one line, with "; "
 * between them, and they go back as separate values. Only what differs from the file is written. Writing every field
 * back, as this once did with the first value of each, took a song's other artists away when only its album was changed.
 */
internal object TagValues {
    const val BETWEEN = "; "

    /** The tags the editor shows, and vibes. */
    val keys: List<FieldKey> = TagFields().entries().map { it.first } + FieldKey.MOOD

    /** Shown by their first value only; changing it leaves any others as they are. See [words]. */
    private val firstOnly = setOf(FieldKey.COMMENT, FieldKey.LYRICS)

    /** Where the tag library leaves out what isn't a number without saying so. */
    private val numbers = setOf(FieldKey.TRACK, FieldKey.TRACK_TOTAL, FieldKey.DISC_NO, FieldKey.DISC_TOTAL, FieldKey.BPM)

    /** Every value of [key] in [tag]. */
    fun all(tag: Tag, key: FieldKey): List<String> {
        if (key in firstOnly) return words(tag, key).map(::text).filter { it.isNotBlank() }
        val first = runCatching { tag.getFirst(key) }.getOrNull().orEmpty()
        if (key in numbers) return listOf(first).filter { it.isNotBlank() }
        val all = runCatching { tag.getAll(key) }.getOrNull().orEmpty().filter { it.isNotBlank() }
        return if (all.size > 1 || first.isBlank()) all else listOf(first)
    }

    fun fields(tag: Tag): TagFields = TagFields.of { key -> shown(key, all(tag, key)) }

    /** The tags that hold more than one value and show them all. */
    fun several(tag: Tag): Map<FieldKey, List<String>> =
        TagFields().entries().map { it.first }.filter { it !in firstOnly }.associateWith { all(tag, it) }.filterValues { it.size > 1 }

    /** All this app shows of a tag or writes into one: each value, the rating and the pictures. */
    class Said(tag: Tag) {
        private val values = keys.associateWith { all(tag, it) } + (FieldKey.RATING to runCatching { tag.getAll(FieldKey.RATING) }.getOrNull().orEmpty().filter { it.isNotBlank() })
        private val pictures = pictures(tag).map { it.pictureType to it.binaryData.contentHashCode() }

        /** This is what was asked for, and [read] what the new song says. Throws unless they're the same. */
        fun check(read: Said) {
            for ((key, asked) in values) {
                val got = read.values.getValue(key)
                if (asked == got || (plain(key, asked) == plain(key, got) && (got.isNotEmpty() || key in numbers))) continue
                throw if (asked.isNotEmpty()) TagRefused(key, asked.joinToString(BETWEEN)) else TagsUnsafe("$key can't be taken out")
            }
            if (pictures != read.pictures) throw TagsUnsafe("The cover wouldn't be the same")
        }

        /** Without what's written another way and means the same: no track number is 0 where there's a number of tracks, and half of an emoji comes out as a question mark or not at all. */
        private fun plain(key: FieldKey, values: List<String>) =
            if (key in numbers) values.map { v -> v.trim().let { it.toIntOrNull()?.toString() ?: it } }.filter { it != "0" } else values.map { it.replace(unwritable, "") }
    }

    /**
     * [tag]'s pictures, none if they can't be read. Running out of memory isn't the same: taken for no cover, that read as
     * a cover that wouldn't be the same, and the song as one that can't be changed safely.
     */
    fun pictures(tag: Tag): List<org.jaudiotagger.tag.images.Artwork> =
        runCatching { tag.artworkList }.onFailure { if (it is OutOfMemoryError) throw it }.getOrNull().orEmpty()

    private val unwritable = Regex("[\\p{Cs}\uFEFF\uFFFE\uFFFD?]")

    private fun shown(key: FieldKey, values: List<String>) = if (key in firstOnly) values.firstOrNull().orEmpty() else values.joinToString(BETWEEN)

    /**
     * Writes what differs between [tag] and [fields] into [tag]. Throws [TagRefused], to be taken as the whole save
     * failing, for a value the tag can't hold.
     */
    fun apply(tag: Tag, fields: TagFields) {
        // All read first: setting a track number can set the number of tracks as well ("3/12").
        val before = fields.entries().associate { (key, _) -> key to all(tag, key) }
        for ((key, value) in fields.entries()) {
            val have = before.getValue(key)
            if (value == shown(key, have)) continue
            if (key in firstOnly) {
                putFirst(tag, key, value.trim())
                continue
            }
            val want = when {
                have.size > 1 -> value.split(BETWEEN.trim()).map { it.trim() }
                else -> listOf(value.trim())
            }.filter { it.isNotEmpty() }
            if (want != have) put(tag, key, have, want)
        }
        for ((key, value) in fields.entries()) if (value.isNotBlank() && value != shown(key, before.getValue(key)) && all(tag, key).isEmpty()) throw TagRefused(key, value)
    }

    private fun put(tag: Tag, key: FieldKey, have: List<String>, want: List<String>) {
        try {
            when {
                want.isEmpty() -> {
                    tag.deleteField(key)
                    // Shown where there's no other, by the name some apps have for it.
                    if (key == FieldKey.ALBUM_ARTIST && all(tag, key).isNotEmpty()) tag.deleteField("ALBUM ARTIST")
                }
                have.size <= 1 && want.size == 1 && key != FieldKey.GENRE -> {
                    if (key == FieldKey.YEAR) takeOutDate(tag)
                    tag.setField(key, want[0])
                }
                else -> {
                    tag.deleteField(key)
                    // Given a genre it has a number for, an M4A's tag would hold that one apart from the others.
                    if (key == FieldKey.GENRE && want.size > 1 && tag is Mp4Tag) want.forEach { tag.addField(Mp4TagTextField("©gen", it)) }
                    else want.forEach { tag.addField(key, it) }
                }
            }
        } catch (e: Exception) {
            throw TagRefused(key, want.joinToString(BETWEEN), e)
        }
        if (want.isEmpty() && key !in numbers && all(tag, key).isNotEmpty()) throw TagsUnsafe("$key can't be taken out")
        if (key in numbers && want.isNotEmpty() && !holds(tag, key, want[0])) throw TagRefused(key, want[0])
        if (key == FieldKey.YEAR && want.isNotEmpty() && all(tag, key).none { sameDate(it, want[0]) }) throw TagRefused(key, want[0])
    }

    /** Whether [now] is the date [asked] for, as far as the tag has room for it. An older MP3's has a year and a day: of "May 2004" it made the year "May ". */
    private fun sameDate(now: String, asked: String): Boolean {
        fun digits(s: String) = s.filter { it.isDigit() }.trimStart('0')
        val (a, b) = digits(now) to digits(asked)
        return now == asked || (a.isNotEmpty() && b.isNotEmpty() && (a.startsWith(b) || b.startsWith(a)))
    }

    /** An older MP3's tag has the year and the day apart, and a new date's were put beside the old ones: 1580, changed to 2004-05-06, became 1580-05-06. */
    private fun takeOutDate(tag: Tag) {
        tag.deleteField(FieldKey.YEAR)
        val id3 = when (tag) { is WavTag -> tag.iD3Tag; is AiffTag -> tag.iD3Tag; else -> tag }
        if (id3 is ID3v23Tag) id3.deleteField("TDAT")
    }

    /**
     * The comments or lyrics in [tag]. Not an MP3's comments with a name: those are other apps' notes, such as the
     * volume iTunes measured ("iTunNORM"), and are never shown or changed.
     */
    private fun words(tag: Tag, key: FieldKey): List<TagField> = fieldsOf(tag, key).filter { mine(it) }

    private fun fieldsOf(tag: Tag, key: FieldKey): List<TagField> = runCatching { tag.getFields(key) }.getOrNull().orEmpty().toList()

    private fun body(field: TagField) = (field as? AbstractID3v2Frame)?.body

    private fun mine(field: TagField) = (body(field) as? FrameBodyCOMM)?.description.isNullOrEmpty()

    private fun text(field: TagField): String = (body(field)?.userFriendlyValue ?: (field as? TagTextField)?.content).orEmpty()

    /** Changes, adds or takes out the first of the comments or lyrics. One that's changed keeps its language and name. */
    private fun putFirst(tag: Tag, key: FieldKey, value: String) {
        val words = words(tag, key)
        val first = words.firstOrNull { text(it).isNotBlank() } ?: words.firstOrNull()
        val new = listOf(value).filter { it.isNotEmpty() }.map { made(tag, key, it, first) }
        put(tag, key, fieldsOf(tag, key), first?.let(::listOf).orEmpty(), new)
    }

    /** [all] of [tag]'s fields for [key], with [new] where the first of [old] was (or before the rest). */
    private fun put(tag: Tag, key: FieldKey, all: List<TagField>, old: List<TagField>, new: List<TagField>) {
        val at = all.indexOfFirst { a -> old.any { it === a } }.coerceAtLeast(0)
        tag.deleteField(key)
        (all.take(at) + new + all.drop(at).filter { a -> old.none { it === a } }).forEach { tag.addField(it) }
    }

    /** A comment or lyrics for [tag], with the language and name of [like]. */
    private fun made(tag: Tag, key: FieldKey, value: String, like: TagField?): TagField {
        val field = try { tag.createField(key, value) } catch (e: Exception) { throw TagRefused(key, value, e) }
        val (language, name) = like?.let(::language) ?: return field
        when (val b = body(field)) {
            is FrameBodyCOMM -> { b.language = language; b.description = name }
            is FrameBodyUSLT -> { b.language = language; b.description = name }
        }
        return field
    }

    /** The language and the name of an MP3's comment or lyrics; other formats have neither. */
    private fun language(field: TagField): List<String>? = when (val b = body(field)) {
        is FrameBodyCOMM -> listOf(b.language.orEmpty(), b.description.orEmpty())
        is FrameBodyUSLT -> listOf(b.language.orEmpty(), b.description.orEmpty())
        else -> null
    }

    /** Whether [tag] took the number [value], perhaps written its own way ("03" as 3, "3/12" as 3 of 12). */
    private fun holds(tag: Tag, key: FieldKey, value: String): Boolean {
        val now = runCatching { tag.getFirst(key) }.getOrNull().orEmpty().trim()
        fun number(s: String) = s.substringBefore('/').trim().toIntOrNull()
        return now == value || (number(value) != null && number(now) == number(value))
    }
}
