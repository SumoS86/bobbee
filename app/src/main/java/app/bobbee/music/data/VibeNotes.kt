package app.bobbee.music.data

import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Changes to songs' vibes that aren't in the song files yet: the ones put on a song, and the ones taken off it. A save
 * changes only those in the file, so what another app put there stays, and what it took out stays out (see
 * [VibeTag.changed]).
 *
 * They're kept in a file until they're saved, for when the app is stopped first or a song can't be written just then (its
 * card is out, say). Forgotten, a vibe that was taken off would come back when the song's tags are next read.
 */
internal class VibeNotes(dir: File, now: Long = System.currentTimeMillis()) {
    /** [vibe] was [put] on the song at [path], or taken off it. */
    class Note(val path: String, val vibe: String, val put: Boolean, val since: Long)

    private val file = File(dir, "vibes-to-save.notes")

    /** By song, then by vibe: the last change to each. */
    private val notes: LinkedHashMap<String, LinkedHashMap<String, Note>> by lazy { load(now) }

    /** When each vibe was taken off, for as long as the app runs: tags read before then still have it. */
    private val takenOff = HashMap<Pair<String, String>, Long>()

    /** Notes the vibes put on each song. */
    @Synchronized fun put(vibes: Map<String, Collection<String>>, now: Long = System.currentTimeMillis()) {
        for ((path, some) in vibes) for (v in some) {
            note(path, v, put = true, now)
            takenOff -= path to v
        }
        save()
    }

    /** Notes that [vibe] was taken off the songs at [paths]. */
    @Synchronized fun takeOff(paths: Collection<String>, vibe: String, now: Long = System.currentTimeMillis()) {
        for (path in paths) {
            note(path, vibe, put = false, now)
            takenOff[path to vibe] = now
        }
        save()
    }

    private fun note(path: String, vibe: String, put: Boolean, now: Long) {
        notes.getOrPut(path) { LinkedHashMap() }[vibe] = Note(path, vibe, put, now)
    }

    /** What's left to save into the song at [path]. */
    @Synchronized fun of(path: String): List<Note> = notes[path]?.values?.toList().orEmpty()

    /** The songs with something left to save. */
    @Synchronized fun paths(): List<String> = notes.keys.toList()

    /** [saved] are in their files now. A vibe that's been changed again since keeps its newer note. */
    @Synchronized fun done(saved: Collection<Note>) {
        if (saved.isEmpty()) return
        for (n in saved) {
            val left = notes[n.path] ?: continue
            if (left[n.vibe] === n) left -= n.vibe
            if (left.isEmpty()) notes -= n.path
        }
        save()
    }

    /** Whether [vibe], in the song's tags when they were read at [readAt], belongs in the app: not if it's been taken off since, or that isn't saved yet. */
    @Synchronized fun takes(path: String, vibe: String, readAt: Long): Boolean =
        notes[path]?.get(vibe)?.put != false && (takenOff[path to vibe] ?: Long.MIN_VALUE) < readAt

    // A path can have any character but the one between the notes.
    private fun load(now: Long): LinkedHashMap<String, LinkedHashMap<String, Note>> {
        val all = LinkedHashMap<String, LinkedHashMap<String, Note>>()
        for (line in runCatching { file.readText() }.getOrDefault("").split('\u0000')) {
            val (kind, since, vibe, path) = line.split('\t', limit = 4).takeIf { it.size == 4 } ?: continue
            val n = Note(path, vibe, kind == "+", since.toLongOrNull() ?: continue)
            if (now - n.since > KEEP_MISSING_MS && !File(path).exists()) continue
            all.getOrPut(path) { LinkedHashMap() }[vibe] = n
        }
        return all
    }

    private fun save() {
        runCatching {
            if (notes.isEmpty()) { file.delete(); return }
            val tmp = File(file.path + ".tmp")
            tmp.writeText(notes.values.flatMap { it.values }.joinToString("\u0000") { "${if (it.put) "+" else "-"}\t${it.since}\t${it.vibe}\t${it.path}" })
            tmp.renameTo(file)
        }
    }

    companion object {
        /** What's left to save into a song that isn't there (on a card that's out, say) is kept this long. */
        val KEEP_MISSING_MS = TimeUnit.DAYS.toMillis(365)
    }
}
