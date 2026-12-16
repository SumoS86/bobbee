package app.bobbee.music.data

import android.content.Context
import android.system.Os
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Something else (another app, say) changed the song while it was being saved. It's as that left it. */
class SongChanged : IOException("The song was changed while it was being saved")

/** There isn't enough room on the phone for the copy a save is made in. The song is as it was. */
class NoRoom(cause: Throwable? = null) : IOException("No room for a copy of the song", cause) {
    companion object {
        /** [e] as it is, or as [NoRoom] if that's what's behind it. */
        fun orSame(e: Throwable): Throwable =
            if (e !is NoRoom && generateSequence(e) { it.cause }.take(8).any { it.message.orEmpty().let { m -> "ENOSPC" in m || "No space left" in m } }) NoRoom(e) else e
    }
}

/**
 * The copies songs are saved in. A save never writes into the song: it writes a copy beside it, checks that, and only
 * then lets it take the song's place, in one step.
 *
 * Each save has a copy of its own, hidden, named for this [app] (its application ID) and with a random part. Bobbee,
 * Bobbee+ and the Nightly may all be saving in one folder, and with one name for all a song could be replaced by
 * another app's copy of a different song. A copy is noted in [notes] before it's made, so that one left by a save that
 * was cut off is removed at the next start ([clear]). [notes] is null where something else tidies up.
 *
 * From Android 11 on, a song that was replaced is blank in Android's list of media (no title, no length) until it's
 * scanned. So the note of a save that worked stays until then ([scanned]), and one the app didn't get to is scanned at
 * the next start.
 *
 * [date] is the one the song is to have afterwards, if not the time it's saved. The copy has it before it takes the
 * song's place: put on the song afterwards, it looked to another app saving it like one more change ([Seen]). [ready]
 * gets the copy right before that, all done.
 */
internal class SongCopies(private val app: String, private val notes: File?, private val date: Long? = null, private val ready: (File) -> Unit = {}) {
    /** Whether the storage wouldn't set [date]. */
    var dateRefused = false
        private set

    private val named = Regex(Regex.escape(".$app-saving-") + "([0-9a-f]{32})\\.[A-Za-z0-9]{1,5}")

    /**
     * Saves [song], as it was when it was [seen]: [write] fills a copy, [check] throws if that isn't right, and then the
     * copy takes the song's place. Whatever goes wrong, the song is left alone.
     */
    fun save(song: File, seen: Seen, write: (File) -> Unit, check: (File) -> Unit) = of(song).use { copy ->
        try {
            write(copy.file)
            copy.replace(seen, {
                if (date != null && !it.setLastModified(date)) dateRefused = true
                ready(it)
            }) { check(copy.file) }
            if (notes != null) unscanned[copy.id] = song.path
        } catch (e: Exception) {
            // With another song there halfway through, the copy can't come out right.
            throw if (e is SongChanged || seen.still()) e else SongChanged()
        }
    }

    /** An empty copy for [song]. Close it when the save is over, whichever way it went. */
    internal fun of(song: File): SongCopy {
        val folder = song.absoluteFile.parentFile ?: throw IOException("Not in a folder")
        // 0 is also what a folder says that doesn't know.
        if (folder.usableSpace in 1 until song.length()) throw NoRoom()
        val id = UUID.randomUUID().toString().replace("-", "")
        val file = File(folder, ".$app-saving-$id.${song.extension}")
        val note = notes?.let { File(it, id) }
        live += id
        val copy = SongCopy(id, song, file) {
            if (!unscanned.containsKey(id)) {
                // The note goes last: without it nothing would look for the copy again.
                if (file.delete() || !file.exists()) note?.delete()
                live -= id
            }
        }
        try {
            if (note != null) {
                note.parentFile?.mkdirs()
                note.outputStream().use { it.write("${file.path}\n${song.path}".toByteArray()); it.fd.sync() }
            }
            // Fails if there's already a file of this name.
            Files.createFile(file.toPath())
        } catch (e: Throwable) {
            copy.close()
            throw e
        }
        return copy
    }

    /**
     * Removes copies this app left behind when it was stopped in the middle of a save; their songs are as they were.
     * Only ones it noted, and only if they're named as its copies are, so never another app's or anything a person
     * named. One being made now is left alone. Returns the songs those saves were of, which are still to be scanned:
     * the app may have been stopped just after the copy took the song's place.
     */
    fun clear(): List<String> {
        val songs = ArrayList<String>()
        for (note in notes?.listFiles().orEmpty()) {
            if (!live.add(note.name)) continue
            val lines = runCatching { note.readText().split('\n', limit = 2) }.getOrNull().orEmpty()
            val file = lines.firstOrNull()?.let(::File)
            if (file != null && named.matchEntire(file.name)?.groupValues?.get(1) == note.name) {
                // On a card that's out, say: looked for again at the next start, for a while.
                val later = file.parentFile?.isDirectory != true && System.currentTimeMillis() - note.lastModified() < DateJournal.KEEP_MISSING_MS
                if ((file.exists() && !file.delete()) || later) { live -= note.name; continue }
                val song = lines.getOrNull(1)
                if (song != null && File(song).exists()) { unscanned[note.name] = song; songs += song; continue }
            }
            note.delete()
            live -= note.name
        }
        return songs
    }

    /** The saves of [songs] that Android hasn't been told about yet, for [scanned] once it has read the songs again. */
    fun unscanned(songs: Collection<String>): Map<String, String> = songs.toHashSet().let { s -> unscanned.filterValues { it in s } }

    /** Android has read the songs of these [saves] (from [unscanned]) since they were saved. */
    fun scanned(saves: Collection<String>) {
        for (id in saves) if (unscanned.remove(id) != null) {
            notes?.let { File(it, id).delete() }
            live -= id
        }
    }

    companion object {
        /** The saves this run of the app looks after now: those going on, and those in [unscanned]. */
        private val live: MutableSet<String> = ConcurrentHashMap.newKeySet()

        /** Saves that are done, with their songs, until Android has read those again. */
        private val unscanned = ConcurrentHashMap<String, String>()

        /** For tests: as if the app had been stopped, or only while it made [copy]. */
        internal fun forget(copy: File? = null) {
            live.removeAll { copy == null || it in copy.name }
            unscanned.keys.removeAll { copy == null || it in copy.name }
        }

        /** This app's, noted where they're never backed up. */
        fun of(context: Context, date: Long? = null, ready: (File) -> Unit = {}) =
            SongCopies(context.packageName, File(context.noBackupFilesDir, "saving"), date, ready)
    }
}

/** One save's copy of [song]: [file], empty at first. See [SongCopies]. */
internal class SongCopy(val id: String, private val song: File, val file: File, private val remove: () -> Unit) : AutoCloseable {
    /**
     * Puts the copy in the song's place, if [check] (which throws if it isn't right) passes and the song is still as it
     * was when it was [seen]. Anything else leaves the song alone. [last] gets the copy once it's safely written.
     */
    fun replace(seen: Seen, last: (File) -> Unit = {}, check: () -> Unit) {
        val size = file.length()
        check()
        // Only ever opened, not made: if something removed the copy, an empty one mustn't take its place.
        FileChannel.open(file.toPath(), StandardOpenOption.WRITE).use { it.force(true) }
        last(file)
        if (!seen.still()) throw SongChanged()
        if (size == 0L || file.length() != size) throw IOException("The copy isn't what was checked")
        Files.move(file.toPath(), song.toPath(), StandardCopyOption.ATOMIC_MOVE)
    }

    override fun close() = remove()
}

/**
 * A song as it was when it was read: its size, its dates, and what was in [parts] of it, where its tags are. The date it
 * was modified can't tell alone, since a save that keeps the file's date puts it back. Nobody can put back [changed],
 * when anything about the file last changed, its dates included: so nothing of ours may touch the song between reading
 * it and replacing it. It's null where the storage doesn't say.
 */
internal class Seen private constructor(
    private val song: File, private val size: Long, private val date: Long, private val changed: Any?,
    private val parts: List<LongRange>, private val was: ByteArray,
) {
    fun still(): Boolean = song.length() == size && song.lastModified() == date && sameChange() &&
        runCatching { RandomAccessFile(song, "r").use { digest(it, parts) } }.getOrNull().contentEquals(was)

    private fun sameChange(): Boolean {
        val now = changed(song) ?: return true
        return changed == null || now.javaClass != changed.javaClass || now == changed
    }

    companion object {
        /**
         * Reads [song] with [read], and notes it as it was then. [parts] says where in the song (which is so long) what
         * was read is. Both are of one and the same file, even if another takes its place meanwhile; the size and dates
         * are from before that, so then it isn't [still] the same.
         */
        fun <T> reading(song: File, read: (RandomAccessFile) -> T, parts: (T, Long) -> List<LongRange>): Pair<T, Seen> {
            val size = song.length()
            val date = song.lastModified()
            val changed = changed(song)
            return RandomAccessFile(song, "r").use { f ->
                val found = try { read(f) } catch (e: EOFException) { throw TagsUnsafe("It's cut short") }
                found to parts(found, f.length()).let { Seen(song, size, date, changed, it, digest(f, it)) }
            }
        }

        /** [song] as it is now, going by its size and dates alone. */
        fun of(song: File): Seen = Seen(song, song.length(), song.lastModified(), changed(song), emptyList(), MessageDigest.getInstance("SHA-256").digest())

        internal fun changed(song: File): Any? =
            runCatching { Os.stat(song.path).st_ctim.let { it.tv_sec to it.tv_nsec } }.getOrNull()
                // For tests on a computer. On a phone this has whole seconds only.
                ?: runCatching { Files.getAttribute(song.toPath(), "unix:ctime") }.getOrNull()

        private fun digest(f: RandomAccessFile, parts: List<LongRange>): ByteArray {
            val d = MessageDigest.getInstance("SHA-256")
            for (p in parts) FileParts.each(f, p.first, p.last) { b, n -> d.update(b, 0, n) }
            return d.digest()
        }
    }
}
