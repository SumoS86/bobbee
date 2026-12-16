package app.bobbee.music.ui

import app.bobbee.music.ui.components.SlideTracker
import app.bobbee.music.ui.components.slidesForward
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which way a track change slides: on to a later song from the right, back to an earlier one from the left, and on
 * whenever the song we were on has left the queue (a new queue, or the playing song removed).
 */
class SlideDirectionTest {
    @Test fun nextMovesOnAndPreviousGoesBack() {
        assertTrue(slidesForward(from = 2, to = 3, size = 5, repeatAll = false))
        assertFalse(slidesForward(from = 3, to = 2, size = 5, repeatAll = false))
    }

    @Test fun eachChangeGoesItsOwnWayWhateverCameBefore() {
        // Next, Previous, Next, Previous: the direction depends only on this change.
        val steps = listOf(0 to 1, 1 to 0, 0 to 1, 1 to 0)
        assertTrue(steps.map { (a, b) -> slidesForward(a, b, size = 5, repeatAll = false) } == listOf(true, false, true, false))
    }

    @Test fun jumpingAcrossTheQueueGoesByPosition() {
        assertTrue(slidesForward(from = 1, to = 4, size = 6, repeatAll = false))
        assertFalse(slidesForward(from = 4, to = 1, size = 6, repeatAll = true))
    }

    @Test fun repeatAllWrapsOnFromTheEndAndBackFromTheStart() {
        assertTrue(slidesForward(from = 4, to = 0, size = 5, repeatAll = true))
        assertFalse(slidesForward(from = 0, to = 4, size = 5, repeatAll = true))
    }

    @Test fun withoutRepeatAllTheSameJumpsGoByPosition() {
        // Without repeat, last to first can only be a jump back (the queue screen), and first to last a jump on.
        assertFalse(slidesForward(from = 4, to = 0, size = 5, repeatAll = false))
        assertTrue(slidesForward(from = 0, to = 4, size = 5, repeatAll = false))
    }

    @Test fun twoSongsGoByPositionEvenWithRepeatAll() {
        assertTrue(slidesForward(from = 0, to = 1, size = 2, repeatAll = true))
        assertFalse(slidesForward(from = 1, to = 0, size = 2, repeatAll = true))
    }

    @Test fun aNewSongInThePlaceOfTheOldOneMovesOn() {
        // The playing song removed (or the queue replaced from the same spot): the next one takes its position.
        assertTrue(slidesForward(from = 3, to = 3, size = 5, repeatAll = false))
    }

    // A queue as its entries' uids; the tracker starts on [index] of it.
    private fun on(queue: List<Int>, index: Int) = SlideTracker(index, queue[index])
    private fun SlideTracker.to(queue: List<Int>, index: Int, repeatAll: Boolean = false) =
        step(index, queue[index], queue.size, repeatAll) { it in queue }

    @Test fun aNewQueueStartingLowerMovesOn() {
        // At 4 of 4, an album played from its first song: new entries, new positions.
        assertTrue(on(listOf(1, 2, 3, 4), 3).to(listOf(5, 6, 7, 8), 0))
        // Shuffle all from a later song starts the new queue at 0 too.
        assertTrue(on(listOf(1, 2, 3, 4, 5, 6), 4).to(listOf(7, 8, 9, 10, 11, 12), 0))
    }

    @Test fun aNewQueueStartingHigherMovesOn() {
        assertTrue(on(listOf(1, 2, 3), 0).to(listOf(4, 5, 6, 7), 2))
    }

    @Test fun removingThePlayingSongMovesOn() {
        // In the middle: the next song takes its place.
        assertTrue(on(listOf(1, 2, 3, 4), 1).to(listOf(1, 3, 4), 1))
        // The last song: whichever song the player lands on, it moves on.
        assertTrue(on(listOf(1, 2, 3, 4), 3).to(listOf(1, 2, 3), 2))
        assertTrue(on(listOf(1, 2, 3, 4), 3).to(listOf(1, 2, 3), 0))
    }

    @Test fun skipsInTheSameQueueStillGoByPosition() {
        val q = listOf(1, 2, 3, 4, 5)
        val t = on(q, 1)
        assertTrue(t.to(q, 2))
        assertFalse(t.to(q, 1))
        assertTrue(t.to(q, 2))
        assertFalse(t.to(q, 1))
        // and the wrap with repeat-all
        assertFalse(t.to(q, 0))
        assertFalse(t.to(q, 4, repeatAll = true))
        assertTrue(t.to(q, 0, repeatAll = true))
    }

    @Test fun aSongPlayedNextKeepsTheQueueSoBackStillGoesBack() {
        // Songs added after the playing one (Play next) keep it queued, so going back from the new one goes back.
        val q = listOf(1, 9, 2, 3)
        val t = on(q, 0)
        assertTrue(t.to(q, 1))
        assertFalse(t.to(q, 0))
    }
}
