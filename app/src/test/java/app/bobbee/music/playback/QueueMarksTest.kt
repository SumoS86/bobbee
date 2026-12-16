package app.bobbee.music.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueMarksTest {
    @Test
    fun `only a real change to the marks counts as one`() {
        val m = QueueMarks()
        m.clear()
        m -= 4
        m -= listOf(5, 6)
        assertEquals(0, m.changes)

        m += 1
        m += listOf(2, 3)
        assertEquals(2, m.changes)
        m += 1
        m += listOf(2, 3)
        assertEquals(2, m.changes)

        m -= 2
        m -= listOf(3, 9)
        assertEquals(4, m.changes)
        assertTrue(1 in m)
        assertFalse(2 in m)
        assertFalse(3 in m)

        m.clear()
        assertEquals(5, m.changes)
        assertFalse(1 in m)
    }
}
