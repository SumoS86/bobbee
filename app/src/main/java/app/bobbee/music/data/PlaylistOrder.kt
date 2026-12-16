package app.bobbee.music.data

/** Where things go back in a list after being taken out, when the list may have been rearranged since. */
object PlaylistOrder {
    /**
     * The place in [ids] (the list as it is now, without the one coming back) for an item that was taken out from
     * just after [after] (null when it was first) and from place [oldIndex]. It goes back after that same neighbour if
     * it's still there, to the top if it was first, or else to its old place, as near as the list allows.
     */
    fun restoreIndex(ids: List<Long>, after: Long?, oldIndex: Int): Int {
        if (after == null) return 0
        val i = ids.indexOf(after)
        return if (i >= 0) i + 1 else oldIndex.coerceIn(0, ids.size)
    }
}
