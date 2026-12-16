package app.bobbee.music.playback

/**
 * Which of a saved queue's songs it starts on when it comes back after a restart, as an index into [kept]: the places in
 * the saved queue, in order, of the songs still there. That's the song it was on ([savedIndex]) or, if that one is gone,
 * the next one that's still there, or the last one if nothing after it is. -1 if nothing is left.
 */
internal fun restoredIndex(kept: List<Int>, savedIndex: Int): Int =
    kept.indexOfFirst { it >= savedIndex }.let { if (it >= 0) it else kept.lastIndex }

/**
 * Where in that song a saved queue starts playing: at the saved position if the song it was on ([savedPath]) is still
 * there and is where it starts ([startPath]); otherwise that song is gone (deleted, moved or left out), so it starts at
 * the beginning of the song it starts on, not part-way into a different one.
 */
internal fun restoredPositionMs(savedPath: String?, startPath: String?, positionMs: Long): Long =
    if (savedPath != null && savedPath == startPath) positionMs else 0L
