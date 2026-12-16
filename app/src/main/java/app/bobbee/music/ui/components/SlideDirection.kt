package app.bobbee.music.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.media3.common.Player
import app.bobbee.music.playback.PlaybackState

/**
 * Whether a track change from queue position [from] to [to] moves on (the new song slides in from the right) rather
 * than going back. With repeat-all, stepping from the last song to the first moves on and the reverse goes back, as
 * long as the queue holds more than two songs: with two, a step either way looks the same, so it goes by position.
 * Shuffle reorders the queue itself, so positions are the play order there too.
 */
internal fun slidesForward(from: Int, to: Int, size: Int, repeatAll: Boolean): Boolean = when {
    repeatAll && size > 2 && from == size - 1 && to == 0 -> true
    repeatAll && size > 2 && from == 0 && to == size - 1 -> false
    else -> to >= from
}

/** No queue entry (nothing queued). Entry ids are the queue's uids, which start at 1 (0 for very old saved queues). */
internal const val NoEntry = Int.MIN_VALUE

/**
 * Follows the song on screen from one change to the next and says which way each change slides. Within one queue it
 * goes by position ([slidesForward]). When the entry it was on has left the queue (a new queue, which always gets new
 * entries, or the playing song removed), the change moves on, wherever the new song sits: positions in a different
 * queue say nothing about direction.
 */
internal class SlideTracker(private var index: Int, private var entry: Int) {
    fun step(index: Int, entry: Int, size: Int, repeatAll: Boolean, queued: (Int) -> Boolean): Boolean {
        val gone = this.entry != NoEntry && entry != this.entry && !queued(this.entry)
        val forward = gone || slidesForward(this.index, index, size, repeatAll)
        this.index = index
        this.entry = entry
        return forward
    }
}

/**
 * Which way the change to the song now playing slides, worked out in the same composition that first shows it, so the
 * slide starting there already goes the right way. (Set from an effect, it came a frame late, and each change slid the
 * way the one before it had gone.) Only a change of song or position works it out again, and only a change of entry
 * looks through the queue, so ordinary recompositions cost nothing.
 */
@Composable
internal fun rememberSlidesForward(state: PlaybackState): Boolean {
    val entry = state.currentEntry?.uid ?: NoEntry
    val tracker = remember { SlideTracker(state.index, entry) }
    return remember(state.index, entry) {
        tracker.step(state.index, entry, state.queue.size, state.repeatMode == Player.REPEAT_MODE_ALL) { uid -> state.queue.any { it.uid == uid } }
    }
}
