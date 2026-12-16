package app.bobbee.music.data

import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.Tag
import java.io.File

/** A song of a kind whose tags this app only reads, such as a WMA. */
class TagsReadOnly(val kind: String) : java.io.IOException("Tags in $kind files can only be read")

/**
 * A song opened for its tags to be looked at, or changed: change [tag], then [commit].
 *
 * jaudiotagger knows what the tags mean, and how each is written. It doesn't find them: it gets them from here, as at
 * the first thing it doesn't understand it reads no further, and whatever came after that looked as if it weren't
 * there. Nor does it save them: it writes straight into the song, so being stopped halfway, or another app saving the
 * same song, could break the sound, and it leaves out what it doesn't know (an MP3's chapters, say). Here the song is
 * copied with everything a save doesn't change byte for byte as it was, the copy is read again and compared with the
 * song, and only then does it take the song's place ([SongCopies]). If anything else differs, if the copy wouldn't show
 * what was asked for, or the song is put together in a way that isn't understood, the save fails ([TagsUnsafe]) and the
 * song stays as it was.
 */
internal class SongSave private constructor(private val song: TaggedSong, private val seen: Seen) {
    val tag: Tag get() = song.tag

    /** The tags the song has something in that [tag] doesn't show. */
    val unseen: Set<FieldKey> get() = song.unseen

    /** Writes the tags as they are now. Returns what takes that back, or null if nothing had changed and nothing was written. */
    fun commit(copies: SongCopies): TagUndo? = seen.reading {
        val new = song.edited()
        if (new.isNotEmpty()) {
            val asked = TagValues.Said(tag)
            song.save(new, copies) { copy -> asked.check(TagValues.Said(open(copy).tag)) }
        }
        if (new.isEmpty()) null else TagUndo(new.mapValues { (kind, now) -> TagUndo.Change(song.had[kind], song.start, now) })
    }

    /** Takes back what a save of this song did, and nothing else. False, with nothing written, if that isn't as the save left it. */
    fun undo(undo: TagUndo, copies: SongCopies): Boolean = seen.reading {
        val old = undo.changes.mapValues { (kind, change) -> if (kind in song.had) change.back(song.had[kind].orEmpty()) else null }
        if (old.values.any { it == null }) false else {
            song.save(old.mapValues { it.value!!.pieces }, copies) { open(it) }
            true
        }
    }

    companion object {
        /**
         * Throws [TagsUnsafe] if [song] can't be changed safely, [TagsReadOnly] if it's a kind that's only read, and
         * [SongChanged] if another app saves it meanwhile. An MP3 is read by us and then by jaudiotagger, so what that
         * finds may be in the other app's song and not in ours: that says nothing about the song.
         */
        fun open(song: File): SongSave {
            val seen = Seen.of(song)
            return SongSave(seen.reading {
                when (val kind = song.extension.lowercase()) {
                    "mp3" -> Mp3Save.open(song)
                    "flac" -> FlacSave.open(song)
                    "ogg", "oga" -> OggSave.open(song)
                    "m4a", "mp4", "m4b", "m4p" -> Mp4Save.open(song)
                    "wav", "aif", "aiff", "aifc" -> ChunkSave.open(song)
                    else -> { AudioFileIO.read(song); throw TagsReadOnly(kind.uppercase()) }
                }
            }, seen)
        }

        private fun <T> Seen.reading(block: () -> T): T = try {
            block()
        } catch (e: Exception) {
            throw if (e is SongChanged || still()) e else SongChanged()
        }
    }
}

/** A song of one format: its tags piece by piece, and how to save it with others. */
internal interface TaggedSong {
    val tag: Tag
    val unseen: Set<FieldKey>

    /** The pieces of each kind of tag it can have, in order; null for a kind it has none of. */
    val had: Map<String, List<Piece>?>

    /** What a kind it had none of begins with, before any change: an MP3's newer tag says what its old one does. */
    val start: List<Piece> get() = emptyList()

    /** All the pieces of each kind that has changes in [tag], the unchanged ones exactly as they were. */
    fun edited(): Map<String, List<Piece>>

    /** Saves it with [new] for those kinds, null taking that kind out. [check] gets the copy once it's known to hold them. */
    fun save(new: Map<String, List<Piece>?>, copies: SongCopies, check: (File) -> Unit)
}

/**
 * What one save changed in a song's tags, to take back: the pieces it put there, and the ones they took the place of,
 * byte for byte. Nothing in a song that the save didn't change is in here, so taking it back can't touch that.
 */
internal class TagUndo(val changes: Map<String, Change>) {
    /** What a save did to one kind of tag: it [had] these pieces (null: there was no such tag, and [start] is what it began with), and has these [now]. */
    class Change(had: List<Piece>?, start: List<Piece>, now: List<Piece>) {
        // Worked out without keeping every piece: a batch keeps each song's Undo, and with every cover in it a few hundred ran out of memory.
        private val ids = (had ?: start).groupBy { it.id }.let { was -> now.groupBy { it.id }.let { new -> (was.keys + new.keys).filterTo(HashSet()) { was[it] != new[it] } } }

        /** In order, null being one the save didn't change. */
        private val before = (had ?: start).map { p -> p.takeIf { it.id in ids } }
        private val after = now.filter { it.id in ids }.groupBy { it.id }
        private val made = if (had == null) start else null

        /** The song's pieces with the change taken back, or null [pieces] if the tag goes altogether. */
        class Back(val pieces: List<Piece>?)

        /** Null if what the save put there isn't what the [song] has now. */
        fun back(song: List<Piece>): Back? {
            if (song.filter { it.id in ids }.groupBy { it.id } != after) return null
            val others = song.filterTo(ArrayDeque()) { it.id !in ids }
            val old = before.mapNotNull { it ?: others.removeFirstOrNull() } + others
            return Back(old.takeIf { it != made })
        }
    }
}

/** One thing in a tag, as it's written: an MP3's frame, a comment, a picture. [id] says which tag it is. */
internal class Piece(val id: String, val bytes: ByteArray) {
    override fun equals(other: Any?) = other is Piece && other.id == id && other.bytes.contentEquals(bytes)
    override fun hashCode() = 31 * id.hashCode() + bytes.contentHashCode()
    override fun toString() = "$id (${bytes.size})"

    /** Whether there's anything in it from [start] on but zeros, spaces and the marks in front of wide text. */
    fun says(start: Int = 0) = (start until bytes.size).any { bytes[it].toInt() !in setOf(0, 32, -1, -2) }
}

/**
 * A tag's pieces as the song [had] them, each with the id jaudiotagger has for it, and [before]: as jaudiotagger would
 * write them back, unchanged, which can be fewer or different. [written] gives one piece as jaudiotagger would write it,
 * or null if it doesn't understand it. The pieces of an id that's [together] change together: they're all one thing (the
 * title, the pictures), so a change to it is to all of them, the ones jaudiotagger doesn't understand included.
 */
internal class Pieces(
    private val had: List<Pair<String, Piece>>,
    before: List<Piece>,
    private val written: (Piece) -> Piece?,
    private val together: (String) -> Boolean = { false },
) {
    private val was = before.groupBy { it.id }

    init {
        // It found something that isn't there for us: the tag isn't understood.
        for ((id, pieces) in was) if (had.count { it.first == id } < pieces.size) throw TagsUnsafe("$id isn't in the tag")
    }

    /**
     * The pieces to write when jaudiotagger would now write [after]: those it changed as it has them, and all others
     * exactly as they were, the ones it doesn't know included. Null if nothing changed.
     */
    fun with(after: List<Piece>): List<Piece>? {
        val now = after.groupBy { it.id }
        val changed = (was.keys + now.keys).filterTo(HashSet()) { was[it] != now[it] }
        if (changed.isEmpty()) return null
        val out = ArrayList<Piece>()
        val done = HashSet<String>()
        for ((id, piece) in had) if (id !in changed) out += piece else if (done.add(id)) out += changed(id, now)
        for (id in now.keys) if (id in changed && done.add(id)) out += changed(id, now)
        return out
    }

    private fun changed(id: String, now: Map<String, List<Piece>>): List<Piece> {
        val known = was[id].orEmpty().toMutableList()
        val kept = ArrayList<Pair<Piece, Piece>>()
        val unknown = ArrayList<Piece>()
        for ((its, piece) in had) if (its == id) {
            val same = written(piece)
            if (same != null && known.remove(same)) kept += piece to same
            // It would have understood this one, but keeps only one of this id: it can't be replaced unseen.
            else if (same != null && !together(id)) throw TagsUnsafe("$id holds more than can be shown")
            else unknown += piece
        }
        if (known.isNotEmpty() && !together(id)) throw TagsUnsafe("$id isn't read the same way twice")
        // In their new order, each as the song had it if it's one that was there.
        val out = now[id].orEmpty().mapTo(ArrayList()) { new ->
            val i = kept.indexOfFirst { it.second == new }
            if (i < 0) new else kept.removeAt(i).first
        }
        // What couldn't be shown isn't what was changed, unless it's all one thing.
        if (!together(id)) out += unknown
        return out
    }
}
