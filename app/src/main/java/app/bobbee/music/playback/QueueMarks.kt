package app.bobbee.music.playback

/**
 * The uids of the queued songs marked "inserted" (added with Play next), and a count of the changes to them. The
 * queue's state copies the marks onto its songs only after a change, not at every player event: with a whole library
 * queued, a copy of every song at each event was slow, and fast skipping could run the app out of memory.
 */
internal class QueueMarks {
    private val uids = HashSet<Int>()

    /** Goes up with every change to the marks. */
    var changes = 0
        private set

    operator fun contains(uid: Int) = uid in uids

    operator fun plusAssign(uid: Int) {
        if (uids.add(uid)) changes++
    }

    operator fun plusAssign(more: Collection<Int>) {
        if (uids.addAll(more)) changes++
    }

    operator fun minusAssign(uid: Int) {
        if (uids.remove(uid)) changes++
    }

    operator fun minusAssign(gone: Collection<Int>) {
        if (uids.removeAll(gone.toSet())) changes++
    }

    fun clear() {
        if (uids.isEmpty()) return
        uids.clear()
        changes++
    }
}
