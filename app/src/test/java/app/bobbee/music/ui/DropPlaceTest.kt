package app.bobbee.music.ui

import app.bobbee.music.ui.screens.dropPlace
import org.junit.Assert.assertEquals
import org.junit.Test

/** A song let go in the queue lands after the song shown before it, in the queue as it is now. */
class DropPlaceTest {
    private fun place(queue: List<Int>, shown: List<Int>, uid: Int) = dropPlace(queue, shown, uid) { it }
    private fun move(queue: List<Int>, from: Int, to: Int) = queue.toMutableList().apply { add(to, removeAt(from)) }

    @Test fun anUnchangedQueueTakesTheShownOrder() {
        val queue = listOf(1, 2, 3, 4, 5)
        val shown = listOf(1, 4, 2, 3, 5) // 4 dragged up after 1
        val to = place(queue, shown, 4)
        assertEquals(shown, move(queue, queue.indexOf(4), to))
        val down = listOf(2, 3, 1, 4, 5) // 1 dragged down after 3
        assertEquals(down, move(queue, 0, place(queue, down, 1)))
        assertEquals(0, place(queue, listOf(5, 1, 2, 3, 4), 5)) // to the top
    }

    @Test fun aShuffleDuringTheDragKeepsItAfterTheSameNeighbour() {
        val shown = listOf(1, 4, 2, 3, 5) // dragged against the old order
        val now = listOf(5, 3, 1, 2, 4) // shuffled meanwhile
        val result = move(now, now.indexOf(4), place(now, shown, 4))
        assertEquals(result.indexOf(1) + 1, result.indexOf(4))
    }

    @Test fun aShrunkQueueStillGetsAPlaceInside() {
        val shown = listOf(1, 2, 3, 4, 9) // 9 dropped last, after 4
        val now = listOf(1, 9) // 2, 3, 4 removed meanwhile
        val to = place(now, shown, 9)
        assertEquals(true, to in now.indices)
        assertEquals(-1, place(listOf(1, 2), shown, 9)) // the song itself has gone
    }
}
