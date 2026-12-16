package app.bobbee.music.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class RestorePositionTest {
    @Test fun `the saved song still there starts where it was`() {
        assertEquals(95_000L, restoredPositionMs("/m/b.mp3", "/m/b.mp3", 95_000L))
    }

    @Test fun `the saved song gone starts the song after it from its beginning`() {
        // It was on b.mp3, which is gone, so the queue starts on c.mp3: not 95 s into it.
        assertEquals(0L, restoredPositionMs("/m/b.mp3", "/m/c.mp3", 95_000L))
        // A saved index past the end of the saved list.
        assertEquals(0L, restoredPositionMs(null, "/m/a.mp3", 95_000L))
    }

    @Test fun `the queue starts on the song it was on, wherever that is now`() {
        assertEquals(2, restoredIndex(listOf(0, 1, 2, 3, 4), savedIndex = 2))
        // Two songs before it are gone.
        assertEquals(0, restoredIndex(listOf(2, 3, 4), savedIndex = 2))
    }

    @Test fun `with that song gone it starts on the next one still there`() {
        // A B [C] D E, with C gone: D, not A.
        assertEquals(2, restoredIndex(listOf(0, 1, 3, 4), savedIndex = 2))
        // C and D gone: E.
        assertEquals(2, restoredIndex(listOf(0, 1, 4), savedIndex = 2))
    }

    @Test fun `with nothing left after it, it starts on the last song still there`() {
        assertEquals(1, restoredIndex(listOf(0, 1), savedIndex = 2))
        assertEquals(-1, restoredIndex(emptyList(), savedIndex = 2))
    }
}
