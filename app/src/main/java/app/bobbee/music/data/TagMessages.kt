package app.bobbee.music.data

import org.jaudiotagger.tag.FieldKey

/** What the screen says once tags are saved, put back, or couldn't be: a file that didn't change is never passed over. */
object TagMessages {
    /** After saving [files] files, with what went wrong for each that [failed]. */
    fun saved(files: Int, failed: List<Throwable>): String = when {
        failed.isEmpty() -> if (files > 1) "Tags saved to $files files" else "Tags saved"
        failed.size == files -> why(failed, files > 1)?.let { "Not saved. ${if (files == 1) "This file" else "These files"} $it" } ?: "Couldn't save the tags"
        else -> "Saved ${files - failed.size} of $files files. " + (if (failed.size == 1) "The other one " else "The other ${failed.size} ") +
            (why(failed, failed.size > 1) ?: "couldn't be changed")
    }

    /** After undoing a save of [files] files: those something else [changedSince] stay as they are. Null if there's nothing to say. */
    fun undone(files: Int, changedSince: Int, failed: Int): String? {
        fun n(count: Int) = "$count ${if (count == 1) "file" else "files"}"
        return when {
            changedSince == 0 && failed == 0 -> null
            failed == files -> "Couldn't undo it. The tags are as you saved them"
            changedSince == files -> if (files == 1) "Not undone: the file has changed since" else "Not undone: the files have changed since"
            else -> "Undone, except " + listOfNotNull(
                if (changedSince > 0) "${n(changedSince)} changed since" else null,
                if (failed > 0) "${n(failed)} that couldn't be changed back" else null,
            ).joinToString(" and ")
        }
    }

    /** In the editor, about the [locked] ones of [files] files: why each can't be changed. Null if they all can. */
    fun locked(files: Int, locked: List<Throwable>): String? = when {
        locked.isEmpty() -> null
        files > 1 -> "${if (locked.size == files) "None of these files" else "${locked.size} of these files"} can${if (locked.size == files) "" else "'t"} be changed, and some of their tags may be missing here."
        locked[0] is TagsReadOnly -> "Tags in ${(locked[0] as TagsReadOnly).kind} files can only be read, and some may be missing here."
        else -> "These tags can't be changed safely, and some may be missing here."
    }

    /** In the editor, under a tag that some of [files] files have, but not in a way that can be shown. */
    fun unseen(files: Int): String = if (files > 1) "Some of these files have something here that can't be shown" else "The file has something here that can't be shown"

    /** Lyrics that couldn't be saved into a song's tags. */
    fun lyrics(e: Throwable): String = "Couldn't save into the tags" + why(e, false)?.let { ". This file $it" }.orEmpty()

    /** Vibes that couldn't be saved into some files, with what went wrong for each. */
    fun vibes(failed: List<Throwable>): String {
        val why = if (failed.all { it is NoRoom }) ": there isn't enough room on the phone" else ""
        return "Couldn't save vibes into ${if (failed.size == 1) "the file" else "${failed.size} files"}$why. They're kept in the app"
    }

    /** The one reason for all of [failed], or null if there are several or none worth saying. */
    private fun why(failed: List<Throwable>, many: Boolean): String? = failed.map { why(it, many) }.distinct().singleOrNull()

    private fun why(e: Throwable, many: Boolean): String? = when (e) {
        is TagRefused -> "can't have “${if (e.value.length > 24) e.value.take(23) + "…" else e.value}” as ${name(e.key)}"
        is TagsUnsafe -> "can't be changed safely, so ${if (many) "they were" else "it was"} left alone"
        is TagsReadOnly -> "can't be changed: tags in ${e.kind} files can only be read"
        is SongChanged -> "changed while ${if (many) "they were" else "it was"} being saved, so ${if (many) "they were" else "it was"} left alone. Try again"
        is NoRoom -> "can't be saved: there isn't enough room on the phone"
        is NotWritable -> "can't be changed: Android doesn't let apps write there"
        is OutOfMemoryError -> "couldn't be saved: the app ran out of memory. Try fewer at a time"
        else -> null
    }

    private fun name(key: FieldKey): String = when (key) {
        FieldKey.TRACK -> "the track number"
        FieldKey.TRACK_TOTAL -> "the number of tracks"
        FieldKey.DISC_NO -> "the disc number"
        FieldKey.DISC_TOTAL -> "the number of discs"
        FieldKey.BPM -> "the BPM"
        FieldKey.YEAR -> "the year"
        else -> "the " + key.name.lowercase().replace('_', ' ')
    }
}
