package app.bobbee.music.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** Undo puts a song back where it was, even after the playlist was rearranged in the meantime. */
class PlaylistOrderTest {
    private fun undo(now: List<Long>, item: Long, after: Long?, oldIndex: Int) =
        now.toMutableList().apply { add(PlaylistOrder.restoreIndex(now, after, oldIndex), item) }

    @Test fun theReviewersExample() {
        // [A,B,C]; C dragged to the top: [C,A,B]; C swiped away (it was first): [A,B]; B dragged to the top: [B,A].
        val (a, b, c) = listOf(1L, 2L, 3L)
        assertEquals(listOf(c, b, a), undo(listOf(b, a), item = c, after = null, oldIndex = 0))
    }

    @Test fun itGoesBackAfterTheSongThatWasBeforeIt() {
        // [A,B,C,D]: C swiped (after B, place 2); then D dragged to the top: [D,A,B].
        assertEquals(listOf(4L, 1L, 2L, 3L), undo(listOf(4L, 1L, 2L), item = 3, after = 2, oldIndex = 2))
    }

    @Test fun ifThatSongHasGoneItTakesItsOldPlaceAsNearAsItCan() {
        assertEquals(listOf(1L, 9L, 5L), undo(listOf(1L, 5L), item = 9, after = 7, oldIndex = 1))
        assertEquals(listOf(1L, 5L, 9L), undo(listOf(1L, 5L), item = 9, after = 7, oldIndex = 6))
    }
}
