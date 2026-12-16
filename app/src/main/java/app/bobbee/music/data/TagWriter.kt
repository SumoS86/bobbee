package app.bobbee.music.data

import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.Tag
import org.jaudiotagger.tag.TagOptionSingleton
import org.jaudiotagger.tag.images.ArtworkFactory
import java.io.File
import java.util.logging.Level
import java.util.logging.Logger
import kotlin.coroutines.resume

/** The tags the editor shows. Empty means "not set" (and clears the tag when saved). */
data class TagFields(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val albumArtist: String = "",
    val genre: String = "",
    val year: String = "",
    val track: String = "",
    val trackTotal: String = "",
    val disc: String = "",
    val discTotal: String = "",
    val composer: String = "",
    val bpm: String = "",
    val comment: String = "",
    val lyrics: String = "",
    val titleSort: String = "",
    val artistSort: String = "",
    val albumSort: String = "",
    val albumArtistSort: String = "",
) {
    /** Each field, with the tag it's written to. */
    fun entries(): List<Pair<FieldKey, String>> = listOf(
        FieldKey.TITLE to title, FieldKey.ARTIST to artist, FieldKey.ALBUM to album, FieldKey.ALBUM_ARTIST to albumArtist,
        FieldKey.GENRE to genre, FieldKey.YEAR to year, FieldKey.TRACK to track, FieldKey.TRACK_TOTAL to trackTotal,
        FieldKey.DISC_NO to disc, FieldKey.DISC_TOTAL to discTotal, FieldKey.COMPOSER to composer, FieldKey.BPM to bpm,
        FieldKey.COMMENT to comment, FieldKey.LYRICS to lyrics, FieldKey.TITLE_SORT to titleSort, FieldKey.ARTIST_SORT to artistSort,
        FieldKey.ALBUM_SORT to albumSort, FieldKey.ALBUM_ARTIST_SORT to albumArtistSort,
    )

    companion object {
        /** Each field from [value]. */
        fun of(value: (FieldKey) -> String) = TagFields(
            title = value(FieldKey.TITLE), artist = value(FieldKey.ARTIST), album = value(FieldKey.ALBUM), albumArtist = value(FieldKey.ALBUM_ARTIST),
            genre = value(FieldKey.GENRE), year = value(FieldKey.YEAR), track = value(FieldKey.TRACK), trackTotal = value(FieldKey.TRACK_TOTAL),
            disc = value(FieldKey.DISC_NO), discTotal = value(FieldKey.DISC_TOTAL), composer = value(FieldKey.COMPOSER), bpm = value(FieldKey.BPM),
            comment = value(FieldKey.COMMENT), lyrics = value(FieldKey.LYRICS), titleSort = value(FieldKey.TITLE_SORT),
            artistSort = value(FieldKey.ARTIST_SORT), albumSort = value(FieldKey.ALBUM_SORT), albumArtistSort = value(FieldKey.ALBUM_ARTIST_SORT),
        )
    }
}

/** Embedded artwork: the image bytes and their type ("image/jpeg", "image/png"), and what the picture is of (3 is the front cover). */
class ArtworkData(val bytes: ByteArray, val mimeType: String, val pictureType: Int = 3, val description: String = "")

/** What saving does to a file's embedded artwork. */
sealed interface ArtworkChange {
    data object Keep : ArtworkChange
    data object Remove : ArtworkChange
    class Set(val art: ArtworkData) : ArtworkChange
}

/**
 * A file's tags for the editor, and which of them hold [several] values (two artists, say), shown in one line. [unseen]
 * are those it has something in that can't be shown. [locked] says why its tags can't be changed, if they can't: some
 * may then be missing here.
 */
class TagsShown(val fields: TagFields, val several: Set<FieldKey>, val unseen: Set<FieldKey>, val locked: Throwable?)

/** Android doesn't let apps change the file: one on an SD card in Android 10, for example. */
class NotWritable(cause: Throwable) : java.io.IOException(cause)

/**
 * Reads and writes the tags in song files. A song is never written into: every save goes through [SongSave]. Needs
 * [hasFileAccess], because it works with the files directly.
 */
object TagWriter {
    init {
        prepareLibrary()
    }

    /** How this app uses jaudiotagger. */
    internal fun prepareLibrary() {
        Logger.getLogger("org.jaudiotagger").level = Level.OFF
        // Given numbers for the genres that have one, it ran several together in an MP3: "Dream Pop; Rock" became "Dream Pop17".
        TagOptionSingleton.getInstance().isWriteMp3GenresAsText = true
    }

    /**
     * Every write takes this, so no two writes run at once: the editor's saves, their Undo, lyrics, and vibes and ratings
     * written into files would otherwise read a file at the same time and the later one undo the other.
     */
    private val writing = kotlinx.coroutines.sync.Mutex()

    /**
     * Whether song files can be changed: with all-files access on Android 11 and newer. Android 10 has no such thing, so
     * there it's the storage permission, asked for together with the one to read music (see MainActivity).
     */
    fun hasFileAccess(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
        else ContextCompat.checkSelfPermission(context, WRITE_PERMISSION) == PackageManager.PERMISSION_GRANTED && Environment.isExternalStorageLegacy()

    /** What's missing when there's no [hasFileAccess], and where to allow it. */
    val accessNeeded: String
        get() = accessName + if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) " (Settings › Library)" else " (Android's settings for this app)"

    val accessName: String
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) "all-files access" else "storage access"

    /** Android 10's permission to change files; newer versions have all-files access instead. */
    const val WRITE_PERMISSION = android.Manifest.permission.WRITE_EXTERNAL_STORAGE

    suspend fun read(path: String): TagFields? = show(path)?.fields

    /** [path]'s tags, for the editor; null if they can't be read. */
    suspend fun show(path: String): TagsShown? = withContext(Dispatchers.IO) {
        runCatching { look(path) { tag, unseen, locked -> TagsShown(TagValues.fields(tag), TagValues.several(tag).keys, unseen - FieldKey.MOOD - FieldKey.COVER_ART, locked) } }.getOrNull()
    }

    /**
     * [path]'s tags as a save would find them, so that what's shown is what there is to change. The tags of a file that
     * can't be saved can still be looked at, as jaudiotagger reads them, which may not be all of them.
     */
    private fun <T> look(path: String, at: (tag: Tag, unseen: Set<FieldKey>, locked: Throwable?) -> T): T {
        val file = File(path)
        val song = try {
            try { SongSave.open(file) } catch (_: SongChanged) { SongSave.open(file) }
        } catch (e: Exception) {
            return at(AudioFileIO.read(file).tagOrCreateAndSetDefault, emptySet(), e)
        }
        return at(song.tag, song.unseen, null)
    }

    suspend fun readArtwork(path: String): ArtworkData? = withContext(Dispatchers.IO) {
        runCatching {
            look(path) { tag, _, _ -> tag.firstArtwork?.let { a -> a.binaryData?.let { ArtworkData(it, a.mimeType ?: "image/jpeg") } } }
        }.getOrNull()
    }

    /**
     * What an editor save did to one file: what takes it back (null if nothing had changed), and the date to put back on
     * it ([settle]; 0 when it isn't kept).
     */
    class Saved internal constructor(val path: String, internal val undo: TagUndo?, val date: Long) {
        val canUndo get() = undo != null
    }

    /**
     * [write], for an edit that can be undone, and without telling MediaStore: pass what this returns to [settle], once
     * for a whole batch.
     */
    suspend fun writeForUndo(
        context: Context,
        path: String,
        fields: TagFields,
        keepFileDate: Boolean,
        artwork: ArtworkChange = ArtworkChange.Keep,
    ): Result<Saved> = writing.withLock {
        writeNow(context, path, keepFileDate) { song ->
            TagValues.apply(song.tag, fields)
            put(song, artwork)
            song::commit
        }.map { Saved(path, it?.first, it?.second ?: 0L) }
    }

    /**
     * Takes back a save: every piece of the tags it changed goes back to what it was, byte for byte, and nothing else is
     * touched. Returns the date to pass to [settle] (0 when it isn't kept), or null when what it changed has been
     * changed again since, and the file was left alone.
     */
    suspend fun undo(context: Context, saved: Saved, keepFileDate: Boolean): Result<Long?> = writing.withLock {
        val undo = saved.undo ?: return@withLock Result.success(null)
        writeNow(context, saved.path, keepFileDate) { song -> { copies -> song.undo(undo, copies).takeIf { it } } }.map { it?.second }
    }

    /** Writes [fields] (and the artwork change); when [keepFileDate] is on, the file keeps its modified time. */
    suspend fun write(
        context: Context,
        path: String,
        fields: TagFields,
        keepFileDate: Boolean,
        artwork: ArtworkChange = ArtworkChange.Keep,
    ): Result<Unit> = writeForUndo(context, path, fields, keepFileDate, artwork).map { settle(context, listOf(path to it.date)) }

    /**
     * Saves a file, under the write lock: [change] gets it opened, and what that returns saves it. A file whose date is
     * kept is noted in the [DateJournal] first; its date is left as the write made it (today's) for [settle] to put back.
     * Returns what the save did with that date (0 when it isn't kept), or null if there was nothing to write. A file an
     * earlier write hasn't settled yet keeps the date noted then, its original, not the one that write gave it.
     */
    private suspend fun <T : Any> writeNow(
        context: Context,
        path: String,
        keepFileDate: Boolean,
        change: (SongSave) -> (SongCopies) -> T?,
    ): Result<Pair<T, Long>?> = withContext(Dispatchers.IO) {
        val file = File(path)
        val keep = keepFileDate && file.lastModified() > 0
        val modified = if (keep) DateJournal.hold(context, path) else 0L
        runCatching {
            val save = change(SongSave.open(file))
            // With the old date only once MediaStore has read the new tags ([settle]). Setting today's shows whether it can be.
            val (done, back) = commit(context, path, if (keep) System.currentTimeMillis() else null, save)
            if (keep && (done == null || !back)) DateJournal.release(context, listOf(path))
            if (done == null) return@runCatching null
            // At once, for a long batch: until then the song is blank in Android's list of media. [settle] does the rest.
            scan(context, listOf(path))
            done to if (back) modified else 0L
        }.onFailure {
            // Nothing to settle: the song is as it was, with the date it had.
            if (keep) DateJournal.release(context, listOf(path))
        }.explained(file)
    }

    private fun put(song: SongSave, artwork: ArtworkChange) {
        if (artwork == ArtworkChange.Keep) return
        val tag = song.tag
        fun pictures() = TagValues.pictures(tag).map { it.binaryData }
        if (artwork == ArtworkChange.Remove && FieldKey.COVER_ART in song.unseen && pictures().isEmpty()) throw TagsUnsafe("It has a cover that can't be read")
        runCatching { tag.deleteArtworkField() }
        if (artwork is ArtworkChange.Set) tag.setField(coverField(tag, artwork.art))
        val now = pictures()
        if (now.size != (if (artwork is ArtworkChange.Set) 1 else 0) || (artwork is ArtworkChange.Set && !now[0].contentEquals(artwork.art.bytes))) throw TagsUnsafe("The cover can't be changed")
    }

    /**
     * Runs [save], which returns null if it wrote nothing. The file then has the [date], if given; the second value is
     * whether it took it (see [datesRefused]). Its note in the [DateJournal] (see [DateJournal.hold]) is right from the
     * moment the copy takes the song's place.
     */
    private fun <T : Any> commit(context: Context, path: String, date: Long?, save: (SongCopies) -> T?): Pair<T?, Boolean> {
        var before: DateJournal.Note? = null
        val copies = SongCopies.of(context, date) { if (date != null) before = DateJournal.stamp(context, path, it) }
        val done = try {
            save(copies)
        } catch (e: Throwable) {
            // The song is as it was, so an earlier save's note has to be as well.
            before?.let { DateJournal.restamp(context, path, it) }
            throw e
        }
        if (copies.dateRefused) datesRefused.value = true
        return done to (date != null && !copies.dateRefused)
    }

    private fun <T> Result<T>.explained(file: File): Result<T> = recoverCatching { e ->
        val why = NoRoom.orSame(e)
        throw if (why !== e || e is TagRefused || e is TagsUnsafe || e is TagsReadOnly || e is NoRoom || !file.exists() || file.canWrite()) why else NotWritable(e)
    }

    /**
     * Set when a file's date couldn't be kept: some volumes won't set dates. The file takes today's then, as with any
     * edit; see [takeDatesNotice].
     */
    private val datesRefused = kotlinx.coroutines.flow.MutableStateFlow(false)
    @Volatile private var datesTold = false

    /** True once, the first time a file's date couldn't be kept, so the editor can say so (once per run). */
    fun takeDatesNotice(): Boolean {
        if (!datesRefused.value || datesTold) return false
        datesTold = true
        return true
    }

    /** Test hook: runs in [settle] between the scan with today's dates and putting the old dates back. */
    internal var beforeDatesBack: (suspend () -> Unit)? = null

    /**
     * Tells MediaStore about new tags in the [written] files (path to the date to put back, 0 when the date isn't kept),
     * outside the write lock and in batches. MediaStore only reads a file again when its date or size changed, and new
     * tags often fit the file's padding, so with the date already put back it kept the old title (and so did the
     * library, which takes it from there). So: one scan of every file while they have today's date, then the dates go
     * back and the files whose dates are kept are scanned once more, which puts the old dates in MediaStore too. The
     * [DateJournal] covers the time in between, should the app be stopped there.
     *
     * A rating or vibe written to one of the files meanwhile puts its old date straight back ([edit]), before MediaStore
     * has read these tags: such a file is given today's date again first, so the scan reads it.
     */
    suspend fun settle(context: Context, written: List<Pair<String, Long>>) = withContext(Dispatchers.IO) {
        if (written.isEmpty()) return@withContext
        val kept = written.filter { it.second > 0 }
        if (kept.isNotEmpty()) writing.withLock {
            val now = System.currentTimeMillis()
            for ((path, date) in kept) {
                val file = File(path)
                if (file.lastModified() == date && file.setLastModified(now)) DateJournal.stamp(context, path)
            }
        }
        scanAndWait(context, written.map { it.first })
        if (kept.isEmpty()) return@withContext
        beforeDatesBack?.invoke()
        for ((path, date) in kept) if (!File(path).setLastModified(date)) datesRefused.value = true
        scanAndWait(context, kept.map { it.first })
        // Each write let go of its own hold: a note another write still holds stays for that write.
        DateJournal.release(context, kept.map { it.first })
    }

    /**
     * At app start: finishes what the app was stopped in the middle of. It puts back the dates of files an edit changed
     * and didn't get to put back ([DateJournal]), removes copies of songs, and tells MediaStore ([SongCopies.clear]).
     * Under the write lock, so a vibe or rating written as the app starts can't change a file between the check and the
     * date going back.
     */
    suspend fun replayDates(context: Context) = withContext(Dispatchers.IO) {
        // First MediaStore reads them while they still have the date the write gave them: stopped before its first scan,
        // a write left MediaStore with the old tags, and once the old date is back it wouldn't read the file again.
        val due = DateJournal.due(context)
        if (due.isNotEmpty()) scanAndWait(context, due)
        val again = writing.withLock { SongCopies.of(context).clear() + DateJournal.replay(context) }
        if (again.isNotEmpty()) scanAndWait(context, again.distinct())
    }

    /**
     * Changes a file's tags through [block], which returns whether it changed anything; if not, the file isn't
     * written. Returns whether it was. For tags MediaStore doesn't show (ratings, vibes), so the file never has another
     * date than its old one.
     */
    suspend fun edit(context: Context, path: String, keepFileDate: Boolean = true, block: (Tag) -> Boolean): Result<Boolean> =
        writing.withLock { withContext(Dispatchers.IO) {
            val file = File(path)
            runCatching {
                try {
                    editNow(context, file, keepFileDate, block)
                } catch (e: SongChanged) {
                    // Another app saved the song first. It has that app's change now, and gets this one as well.
                    editNow(context, file, keepFileDate, block)
                }
            }.explained(file)
        } }

    private fun editNow(context: Context, file: File, keepFileDate: Boolean, block: (Tag) -> Boolean): Boolean {
        val path = file.path
        val keep = keepFileDate && file.lastModified() > 0
        val song = SongSave.open(file)
        val moods = TagValues.all(song.tag, FieldKey.MOOD)
        if (!block(song.tag)) return false
        // These have no Undo: what can't be shown isn't replaced.
        if (FieldKey.MOOD in song.unseen && TagValues.all(song.tag, FieldKey.MOOD) != moods) throw TagsUnsafe("It has vibes that can't be read")
        // A file a tag save hasn't settled yet goes back to the date noted then (its own is the save's, today's).
        val date = if (keep) DateJournal.hold(context, path) else null
        try {
            if (commit(context, path, date, song::commit).first == null) return false
        } finally {
            if (keep) DateJournal.release(context, listOf(path))
        }
        // One by one, so that a song is blank in Android's list of media only for a moment, however long the batch.
        scan(context, listOf(path))
        return true
    }

    /**
     * [art] as a picture in [tag]. FLAC and Ogg get it as a picture block with its size filled in here: given it the
     * usual way, jaudiotagger measures the image with javax.imageio, which Android doesn't have, so saving a cover to a
     * FLAC or Ogg file failed.
     */
    private fun coverField(tag: Tag, art: ArtworkData): org.jaudiotagger.tag.TagField {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(art.bytes, 0, art.bytes.size, bounds)
        val w = bounds.outWidth.coerceAtLeast(0)
        val h = bounds.outHeight.coerceAtLeast(0)
        return when (tag) {
            is org.jaudiotagger.tag.flac.FlacTag -> tag.createArtworkField(art.bytes, art.pictureType, art.mimeType, art.description, w, h, 24, 0)
            is org.jaudiotagger.tag.vorbiscomment.VorbisCommentTag -> {
                val block = org.jaudiotagger.audio.flac.metadatablock.MetadataBlockDataPicture(art.bytes, art.pictureType, art.mimeType, art.description, w, h, 24, 0)
                tag.createField(
                    org.jaudiotagger.tag.vorbiscomment.VorbisCommentFieldKey.METADATA_BLOCK_PICTURE,
                    String(org.jaudiotagger.tag.vorbiscomment.util.Base64Coder.encode(block.rawContent)),
                )
            }
            else -> tag.createField(ArtworkFactory.getNew().apply { binaryData = art.bytes; mimeType = art.mimeType; pictureType = art.pictureType; description = art.description })
        }
    }

    /** Sets [key] to [value], or removes it when [value] is blank. Throws for a kind of tag that can't hold it. */
    fun set(tag: Tag, key: FieldKey, value: String) {
        if (value.isBlank()) runCatching { tag.deleteField(key) } else {
            tag.setField(key, value.trim())
            if (tag.getFirst(key).isNullOrBlank()) throw TagRefused(key, value)
        }
    }

    /** Tells MediaStore about [paths] in one go, and waits until it has read them all (or a while has passed). */
    private suspend fun scanAndWait(context: Context, paths: List<String>) {
        if (paths.isEmpty()) return
        kotlinx.coroutines.withTimeoutOrNull(10_000L + 200L * paths.size) {
            suspendCancellableCoroutine { cont ->
                val left = java.util.concurrent.atomic.AtomicInteger(paths.size)
                scan(context, paths) { if (left.decrementAndGet() == 0 && cont.isActive) cont.resume(Unit) }
            }
        }
    }

    /**
     * Has MediaStore read [paths] again, without waiting; [each] is called as it gets through them. A save is noted until
     * then ([SongCopies]), so if the app is stopped before, its next start sees to it ([replayDates]).
     */
    internal fun scan(context: Context, paths: List<String>, each: () -> Unit = {}) {
        if (paths.isEmpty()) return
        val copies = SongCopies.of(context)
        // Not the saves made while it reads: those need reading again.
        val saves = copies.unscanned(paths).entries.groupBy({ it.value }, { it.key })
        MediaScannerConnection.scanFile(context, paths.toTypedArray(), null) { path, _ ->
            copies.scanned(saves[path].orEmpty())
            each()
        }
    }
}

/**
 * Fills tags from a file name with a pattern such as "%artist% - %title%" or "%track%. %title%". Fields are
 * %title%, %artist%, %album%, %albumartist%, %genre%, %year%, %track% and %disc%; anything else must match exactly.
 */
object FileNamePattern {
    private val token = Regex("%(title|artist|album|albumartist|genre|year|track|disc)%")

    fun parse(fileName: String, pattern: String): Map<String, String>? {
        val name = fileName.substringBeforeLast('.')
        val fields = ArrayList<String>()
        val regex = StringBuilder("^")
        var last = 0
        for (m in token.findAll(pattern)) {
            regex.append(Regex.escape(pattern.substring(last, m.range.first)))
            val field = m.groupValues[1]
            fields += field
            regex.append(if (field == "track" || field == "disc" || field == "year") "\\s*(\\d+)\\s*" else "(.+?)")
            last = m.range.last + 1
        }
        if (fields.isEmpty()) return null
        regex.append(Regex.escape(pattern.substring(last))).append("$")
        val match = Regex(regex.toString()).find(name) ?: return null
        return fields.mapIndexed { i, f -> f to match.groupValues[i + 1].trim() }.toMap()
    }

    /** [fields] with the values found in [fileName] by [pattern] filled in, or null if the name doesn't fit the pattern. */
    fun apply(fields: TagFields, fileName: String, pattern: String): TagFields? {
        val found = parse(fileName, pattern) ?: return null
        var f = fields
        found.forEach { (k, v) ->
            f = when (k) {
                "title" -> f.copy(title = v)
                "artist" -> f.copy(artist = v)
                "album" -> f.copy(album = v)
                "albumartist" -> f.copy(albumArtist = v)
                "genre" -> f.copy(genre = v)
                "year" -> f.copy(year = v)
                "track" -> f.copy(track = v.trimStart('0').ifEmpty { "0" })
                "disc" -> f.copy(disc = v.trimStart('0').ifEmpty { "0" })
                else -> f
            }
        }
        return f
    }
}

/**
 * Files whose modified time an edit has changed and not yet put back, with the time to put back: noted before the
 * change, cleared once the date is back. If the app is stopped in between, [replay] puts the dates back at the next
 * start, so a file isn't left with today's date when "keep the file's date" was on.
 *
 * Each note also has the size and date the latest write left the file with, and the date goes back only on a file
 * that still has them: a file replaced or edited since (by another app, or by Bobbee+ with its own notes) is left
 * alone. The notes aren't backed up (see res/xml), as they mean nothing on another phone.
 */
internal object DateJournal {
    /** A note for a file that isn't there (on a card that's out, say) is kept this long, then given up. */
    const val KEEP_MISSING_MS = 30L * 24 * 60 * 60 * 1000

    /** At most this many notes are kept for missing files. */
    const val MAX_KEPT = 2000

    /**
     * One file's note: the [date] to put back; the [size] and [written] date the latest write left (-1 and 0 until that
     * write is done); how many writes, not yet settled, hold it; when it was first made; and the run of the app it was
     * made in.
     */
    data class Note(
        val date: Long,
        val size: Long = -1L,
        val written: Long = 0L,
        val holders: Int = 1,
        val since: Long = 0L,
        val run: Long = 0L,
    ) {
        /** [file] is as the latest write left it, or as it left it with the date already back. */
        fun matches(file: File): Boolean =
            size >= 0 && file.exists() && file.length() == size && file.lastModified().let { it == written || it == date }
    }

    private val lock = Any()
    private fun file(dir: File) = File(dir, "file-dates.journal")

    /** This run of the app: [replay] leaves notes from this run to the writes that hold them. */
    @Volatile var run: Long = System.currentTimeMillis() xor System.nanoTime()
        private set

    /** For tests: as if the app had been stopped and started again. */
    fun newRun() { run = run + 1 }

    private fun load(dir: File): MutableMap<String, Note> {
        val f = file(dir)
        if (!f.exists()) return LinkedHashMap()
        return runCatching {
            f.readLines().mapNotNull { line ->
                val parts = line.split('\t', limit = 7)
                when {
                    parts.size == 7 -> {
                        val n = parts.take(6).map { it.toLongOrNull() ?: return@mapNotNull null }
                        parts[6] to Note(n[0], n[1], n[2], n[3].toInt(), n[4], n[5])
                    }
                    // A note from before the sizes were kept: it can't be checked, so it won't be put back.
                    parts.size == 2 -> parts[1] to Note(parts[0].toLongOrNull() ?: return@mapNotNull null, holders = 0)
                    else -> null
                }
            }.toMap(LinkedHashMap())
        }.getOrElse { LinkedHashMap() }
    }

    private fun save(dir: File, notes: Map<String, Note>) {
        runCatching {
            val f = file(dir)
            if (notes.isEmpty()) { f.delete(); return }
            val tmp = File(f.path + ".tmp")
            tmp.writeText(notes.entries.joinToString("\n") { (path, n) -> "${n.date}\t${n.size}\t${n.written}\t${n.holders}\t${n.since}\t${n.run}\t$path" })
            tmp.renameTo(f)
        }
    }

    /**
     * Before a write to [path] that keeps its date: notes the file, and returns the date to keep. When a write that
     * hasn't settled yet left a note, and the file is as it left it, that note's date stays: it's the file's original
     * date (the file's own is the earlier write's, today's). Each call holds the note until it [release]s it.
     */
    fun hold(dir: File, path: String, now: Long = System.currentTimeMillis()): Long = synchronized(lock) {
        val all = load(dir)
        val f = File(path)
        val old = all[path]
        val note = if (old != null && old.matches(f)) old.copy(holders = if (old.run == run) old.holders + 1 else 1, run = run)
        else Note(f.lastModified(), holders = 1, since = now, run = run)
        all[path] = note
        save(dir, all)
        note.date
    }

    /**
     * The size and date a write that [hold]s [path]'s note left the file with. [f] is the file, or right before a copy of
     * it takes its place, that copy: should the app be stopped just then, the note fits whichever of them is there, as a
     * file with its old date still isn't touched. Returns the note as it was, for [restamp].
     */
    fun stamp(dir: File, path: String, f: File = File(path)): Note? = synchronized(lock) {
        val all = load(dir)
        val n = all[path] ?: return@synchronized null
        all[path] = n.copy(size = f.length(), written = f.lastModified())
        save(dir, all)
        n
    }

    /** After a write that failed once it had its [stamp]: the size and date of the write before it, as in [was]. */
    fun restamp(dir: File, path: String, was: Note) = synchronized(lock) {
        val all = load(dir)
        val n = all[path] ?: return@synchronized
        all[path] = n.copy(size = was.size, written = was.written)
        save(dir, all)
    }

    /** Lets go of one hold on each of [paths]: a note is cleared once nothing holds it. */
    fun release(dir: File, paths: Collection<String>) = synchronized(lock) {
        val all = load(dir)
        var changed = false
        for (p in paths) {
            val n = all[p] ?: continue
            changed = true
            if (n.holders <= 1) all.remove(p) else all[p] = n.copy(holders = n.holders - 1)
        }
        if (changed) save(dir, all)
    }

    /** The noted dates (for tests). */
    fun entries(dir: File): Map<String, Long> = synchronized(lock) { load(dir).mapValues { it.value.date } }

    /** The notes (for tests). */
    fun notes(dir: File): Map<String, Note> = synchronized(lock) { load(dir) }

    /** The files [replay] would put back now: still as the write that noted them left them, today's date and all. */
    fun due(dir: File): List<String> = synchronized(lock) {
        load(dir).filter { (path, n) -> n.run != run && File(path).let { f -> n.matches(f) && f.lastModified() == n.written } }.keys.toList()
    }

    /**
     * At start: puts back the date of each file a write left and didn't settle, if the file is still as that write left
     * it, and clears its note. A file that has changed since, or whose write didn't finish, is left as it is. A missing
     * file's note is kept while its volume isn't there ([volumeThere]), for up to [KEEP_MISSING_MS]; once the volume is
     * there and the file isn't, the note goes. Notes from this run are left to the writes that hold them. Returns the
     * files whose dates went back.
     */
    fun replay(dir: File, now: Long = System.currentTimeMillis(), volumeThere: (File) -> Boolean = { true }): List<String> = synchronized(lock) {
        val all = load(dir)
        val back = ArrayList<String>()
        val kept = LinkedHashMap<String, Note>()
        for ((path, n) in all) {
            val f = File(path)
            when {
                n.run == run -> kept[path] = n
                f.exists() -> if (n.matches(f) && f.lastModified() == n.written && f.setLastModified(n.date)) back += path
                !volumeThere(f) && now - n.since < KEEP_MISSING_MS -> kept[path] = n.copy(holders = 0)
            }
        }
        // Only the notes waiting for missing files are bounded (the newest stay); this run's are held by writes.
        val waiting = kept.filterValues { it.run != run }
        val bounded = if (waiting.size <= MAX_KEPT) kept else {
            val newest = waiting.entries.sortedByDescending { it.value.since }.take(MAX_KEPT).mapTo(HashSet()) { it.key }
            kept.filterTo(LinkedHashMap()) { (path, n) -> n.run == run || path in newest }
        }
        save(dir, bounded)
        back
    }

    fun hold(context: Context, path: String): Long = hold(context.filesDir, path)
    fun stamp(context: Context, path: String, f: File = File(path)): Note? = stamp(context.filesDir, path, f)
    fun restamp(context: Context, path: String, was: Note) = restamp(context.filesDir, path, was)
    fun release(context: Context, paths: Collection<String>) = release(context.filesDir, paths)
    fun replay(context: Context): List<String> = replay(context.filesDir, volumeThere = ::volumeThere)
    fun due(context: Context): List<String> = due(context.filesDir)

    /** Whether the volume [file] is on is there: shared storage's volumes (a card) can be out; the app's own storage is always there. */
    private fun volumeThere(file: File): Boolean =
        !file.path.startsWith("/storage/") || android.os.Environment.getExternalStorageState(file) == android.os.Environment.MEDIA_MOUNTED
}
