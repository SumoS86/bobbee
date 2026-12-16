package app.bobbee.music.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.Tag
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** How vibes sit in a file's MOOD tag: one value such as "chill; late-night". Anything already there reads as vibes too. */
object VibeTag {
    private val between = charArrayOf(';', ',', '/', '\u0000', '\n')

    fun parse(values: List<String>): List<String> = values.flatMap { it.split(*between) }.mapNotNull { Vibes.normalize(it) }.distinct()

    fun format(vibes: Collection<String>): String = vibes.distinct().joinToString("; ")

    /**
     * What a file's MOOD becomes when a change to its song's vibes is saved: the [values] it has now, less the vibes that
     * were [takenOff], and with those that were [put] on it. The rest stays the way it's written. [ours] are all the vibes
     * the song has in this app, and settle what's in both.
     *
     * Those of [ours] that are in neither were saved before, and something has taken them out since. With others of ours
     * still there, that was another app taking one off, so it stays out. With none, the tag was lost (the song was copied
     * over again, say), so all of them go back in.
     */
    fun changed(values: List<String>, ours: Collection<String>, put: Collection<String>, takenOff: Collection<String>): List<String> {
        val have = values.flatMap { it.split('\u0000') }.filter { it.isNotBlank() }
        val there = parse(have).toSet()
        val mine = parse(ours.toList())
        val saved = mine - parse(put.toList()).toSet()
        val new = (if (saved.isNotEmpty() && saved.none { it in there }) mine else mine - saved.toSet()).filter { it !in there }
        val gone = parse(takenOff.toList()).toSet() - mine.toSet()
        val kept = have.map { without(it, gone) }.filter { it.isNotBlank() }
        return when {
            new.isEmpty() && kept == have -> values
            new.isEmpty() -> kept
            kept.isEmpty() -> listOf(format(new))
            // In one value, as here, or each in its own, as some apps write them.
            kept.size == 1 -> listOf(kept[0].trimEnd(' ', *between) + "; " + format(new))
            else -> kept + new
        }
    }

    /** [value] without the vibes that are [gone], and otherwise as it's written. */
    private fun without(value: String, gone: Set<String>): String {
        val parts = value.split(*between)
        val left = parts.indices.filter { Vibes.normalize(parts[it]) !in gone }
        if (left.size == parts.size) return value
        val marks = value.filter { it in between }
        return left.joinToString("") { i -> (if (i == left.first()) "" else marks[i - 1]).toString() + if (i + 1 in left) parts[i] else parts[i].trimEnd() }.trim()
    }

    /** Puts what's [noted] for a song into its [tag], where [ours] are all its vibes in this app. Returns whether that changed the tag; throws if it can't have them. */
    internal fun save(tag: Tag, ours: Collection<String>, noted: List<VibeNotes.Note>): Boolean {
        val have = TagValues.all(tag, FieldKey.MOOD)
        val (put, takenOff) = noted.partition { it.put }
        val values = changed(have, ours, put.map { it.vibe }, takenOff.map { it.vibe })
        if (values == have) return false
        // All of them, where another app wrote each as its own value: one left behind came back as a vibe.
        runCatching { tag.deleteField(FieldKey.MOOD) }
        if (values.size == 1) TagWriter.set(tag, FieldKey.MOOD, values[0]) else values.forEach { tag.addField(FieldKey.MOOD, it) }
        if (parse(TagValues.all(tag, FieldKey.MOOD)) != parse(values)) throw TagRefused(FieldKey.MOOD, values.joinToString("; "))
        return true
    }
}

/**
 * Star ratings in files. MP3, WAV and AIFF keep them in ID3's POPM frame, where Windows Media Player's steps
 * (1, 64, 128, 196, 255) are what other players read; FLAC, Ogg, Opus and M4A get 0–100 (20 per star).
 */
object RatingTag {
    private val popm = intArrayOf(0, 1, 64, 128, 196, 255)

    fun usesId3(path: String) = path.substringAfterLast('.').lowercase() in setOf("mp3", "wav", "aif", "aiff")

    /** The tag value for [stars] (blank for none). */
    fun toFile(stars: Int, id3: Boolean): String {
        val s = stars.coerceIn(0, 5)
        return when {
            s == 0 -> ""
            id3 -> popm[s].toString()
            else -> (s * 20).toString()
        }
    }
}

/** What saving tags into files is doing, or last did, for Settings to show. */
data class FileTagsStatus(val working: String? = null, val note: String? = null)

/**
 * Vibes and ratings in the song files themselves, so they survive a reinstall and show in other apps.
 *
 * Vibes: while "Save vibes in song files" is on, every change to a song's vibes is written to its MOOD tag, and
 * vibes found in MOOD tags of new or changed files are added. Turning it on reads every file's MOOD tag once and
 * adds the vibes you already have. Only the change is written, into what the tag has at that moment, as another app may
 * keep vibes there too. A change that can't be saved stays noted ([VibeNotes]) and is tried again at the next start.
 * Ratings are only written when asked. Writing needs [TagWriter.hasFileAccess].
 */
@OptIn(FlowPreview::class)
class FileTags internal constructor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val db: BobbeeDatabase,
    private val settings: SettingsRepository,
    private val library: LibraryRepository,
    private val notes: VibeNotes,
) {
    private val _status = MutableStateFlow(FileTagsStatus())
    val status: StateFlow<FileTagsStatus> = _status.asStateFlow()

    /** Vibes that couldn't be saved into a file after a change to them, for a snackbar: [status] only shows in Settings. */
    private val _failed = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val failed: SharedFlow<String> = _failed

    private val syncOnStart = AtomicBoolean(false)
    private val work = Mutex()

    fun start() {
        scope.launch {
            settings.settings.map { it.vibesInFiles }.distinctUntilChanged().collectLatest { on ->
                if (!on) return@collectLatest
                watch(if (syncOnStart.getAndSet(false)) sync() else null)
            }
        }
    }

    /** Turns saving vibes into files on (reading and writing everything once) or off (files are left as they are). */
    fun setVibesInFiles(on: Boolean) {
        if (on) syncOnStart.set(true)
        _status.value = FileTagsStatus()
        settings.update { it.copy(vibesInFiles = on) }
    }

    /**
     * Follows vibe changes into files, and vibes in newly read files into the app, until turned off. [seen] are the vibes
     * [sync] has just seen to, by song; without them it first saves what's left from before the app was last stopped.
     */
    private suspend fun watch(seen: Map<String, Set<String>>?) = coroutineScope {
        var base = seen
        // Changes are gathered and written a moment after the last one, so tagging many songs writes once each.
        val pending = HashSet<String>()
        val dirty = MutableStateFlow(0)
        /** Vibes on their way from a file into the app: those aren't changes to save. */
        val fromFiles = HashSet<Pair<String, String>>()
        launch {
            library.tagsRead.collect { rows ->
                val now = System.currentTimeMillis()
                val found = rows.flatMap { r -> news(r.path, r.moodTag?.split('\n').orEmpty(), r.tagsReadAt, base?.get(r.path).orEmpty()).map { VibeEntity(r.path, it, now) } }
                if (base != null) found.mapTo(fromFiles) { it.path to it.vibe }
                if (found.isNotEmpty()) db.vibes().insert(found)
                // Back, or changed: what couldn't be saved before may work now.
                if (pending.addAll(rows.map { it.path }.filter { notes.of(it).isNotEmpty() })) dirty.value++
            }
        }
        launch {
            if (seen == null) writeVibes(withContext(Dispatchers.IO) { notes.paths() }, progress = true)
            dirty.debounce(1500).collect {
                if (pending.isEmpty()) return@collect
                val batch = pending.toList()
                pending.clear()
                writeVibes(batch, progress = false)
            }
        }
        byPath().collect { now ->
            val before = base
            base = now
            if (before == null) return@collect
            val changed = (before.keys + now.keys).filter { before[it] != now[it] }
            val put = changed.associateWith { path -> (now[path].orEmpty() - before[path].orEmpty()).filterNot { fromFiles.remove(path to it) } }.filterValues { it.isNotEmpty() }
            if (put.isNotEmpty()) withContext(Dispatchers.IO) { notes.put(put) }
            pending += changed.filter { notes.of(it).isNotEmpty() }
            if (pending.isNotEmpty()) dirty.value++
        }
    }

    private fun byPath() = db.vibes().all().map { rows -> rows.groupBy({ it.path }, { it.vibe }).mapValues { (_, v) -> v.toSet() } }

    /** The vibes in [moods], a song's MOOD as it was at [readAt], that the app should take: not the ones it [has], or that were taken off in it since. */
    private fun news(path: String, moods: List<String>, readAt: Long, has: Collection<String>): List<String> =
        (VibeTag.parse(moods) - VibeTag.parse(has.toList()).toSet()).filter { notes.takes(path, it, readAt) }

    /**
     * Reads every file's MOOD tag into vibes, then puts each song's vibes that aren't in its file there. Returns the vibes
     * it has seen to, by song.
     */
    private suspend fun sync(): Map<String, Set<String>>? {
        val tracks = library.library.value.tracks
        if (tracks.isEmpty()) return null
        val found = ConcurrentHashMap<String, List<String>>()
        val done = AtomicInteger()
        _status.value = FileTagsStatus(working = "Reading vibes from ${tracks.size} files…")
        withContext(Dispatchers.IO) {
            val gate = Semaphore(4)
            val had = byPath().first()
            val news = ConcurrentHashMap<String, List<String>>()
            coroutineScope {
                tracks.map { t ->
                    async {
                        gate.withPermit {
                            val now = System.currentTimeMillis()
                            TagReader.readMoods(context, t.id)?.takeIf { VibeTag.parse(it).isNotEmpty() }?.let {
                                found[t.path] = VibeTag.parse(it)
                                news[t.path] = news(t.path, it, now, had[t.path].orEmpty())
                            }
                            val n = done.incrementAndGet()
                            if (n % 50 == 0) _status.value = FileTagsStatus(working = "Reading vibes: $n of ${tracks.size} files…")
                        }
                    }
                }.awaitAll()
            }
            val now = System.currentTimeMillis()
            // Asked again: one can be taken off while the rest are read.
            news.entries.flatMap { (path, vibes) -> vibes.filter { notes.takes(path, it, now) }.map { VibeEntity(path, it, now) } }.chunked(500).forEach { db.vibes().insert(it) }
        }
        val lib = library.library.value
        val all = byPath().first()
        val missing = all.filterKeys { lib.byPath[it] != null }.mapValues { (path, vibes) -> vibes.filter { Vibes.normalize(it) !in found[path].orEmpty() } }.filterValues { it.isNotEmpty() }
        if (missing.isNotEmpty()) withContext(Dispatchers.IO) { notes.put(missing) }
        val picked = if (found.isEmpty()) "" else "Found vibes in ${found.size} ${if (found.size == 1) "file" else "files"}. "
        writeVibes(notes.paths(), progress = true, prefix = picked)
        if (_status.value.working != null) _status.value = FileTagsStatus(note = picked + "Every song's vibes are in its file.")
        return all
    }

    /** Saves what's noted for the songs at [paths] into their files, with [progress] in Settings, or else a word if it doesn't work. */
    private suspend fun writeVibes(paths: List<String>, progress: Boolean, prefix: String = "") = work.withLock {
        // One that isn't there (on a card that's out, say) keeps its notes.
        val songs = withContext(Dispatchers.IO) { paths.filter { File(it).exists() } }
        if (songs.isEmpty()) return@withLock
        if (!TagWriter.hasFileAccess(context)) {
            val needs = "Saving vibes into files needs ${TagWriter.accessNeeded}"
            _status.value = FileTagsStatus(note = "$prefix$needs.")
            if (!progress) _failed.tryEmit(needs)
            return@withLock
        }
        val written = ArrayList<String>()
        val failed = ArrayList<Throwable>()
        val saved = ArrayList<VibeNotes.Note>()
        try {
            for ((i, path) in songs.withIndex()) {
                if (progress && i % 20 == 0) _status.value = FileTagsStatus(working = "Saving vibes: ${i + 1} of ${songs.size} files…")
                val noted = notes.of(path)
                val ours = db.vibes().of(path)
                // Noted as taken off and still here: it's on its way out, or was put back and the note is an old one.
                val due = noted.filterNot { !it.put && it.vibe in ours && System.currentTimeMillis() - it.since < 10_000 }
                TagWriter.edit(context, path, keepFileDate = true) { VibeTag.save(it, ours, due) }.onSuccess {
                    if (it) written += path
                    saved += due
                }.onFailure { failed += it }
                if (saved.size >= 200) withContext(Dispatchers.IO) { notes.done(saved) }.also { saved.clear() }
            }
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { notes.done(saved) }
        }
        if (failed.isNotEmpty() && !progress) _failed.tryEmit(TagMessages.vibes(failed))
        if (progress || failed.isNotEmpty()) {
            val wrote = if (written.isEmpty()) "" else "Saved vibes into ${written.size} ${if (written.size == 1) "file" else "files"}. "
            val bad = if (failed.isEmpty()) "" else "Couldn't write to ${failed.size} ${if (failed.size == 1) "file" else "files"}."
            _status.value = FileTagsStatus(note = (prefix + wrote + bad).trim().ifEmpty { "Every song's vibes are in its file." })
        }
    }

    /** Writes every rated song's stars into its file. Returns how many files changed and how many couldn't be written. */
    suspend fun writeRatings(): Pair<Int, Int> = work.withLock {
        val lib = library.library.value
        val rated = db.keeping().meta().filter { it.rating > 0 && lib.byPath[it.path] != null }
        val written = ArrayList<String>()
        var failed = 0
        for ((i, m) in rated.withIndex()) {
            if (i % 20 == 0) _status.value = FileTagsStatus(working = "Saving ratings: ${i + 1} of ${rated.size} files…")
            val value = RatingTag.toFile(m.rating, RatingTag.usesId3(m.path))
            TagWriter.edit(context, m.path, keepFileDate = true) { tag ->
                if (runCatching { tag.getFirst(FieldKey.RATING) }.getOrNull() == value) false else {
                    TagWriter.set(tag, FieldKey.RATING, value)
                    true
                }
            }.onSuccess { if (it) written += m.path }.onFailure { failed++ }
        }
        _status.value = FileTagsStatus()
        written.size to failed
    }
}
