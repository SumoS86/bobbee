package app.bobbee.music.ui

import androidx.media3.common.Player
import app.bobbee.music.ui.screens.upNextOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** "Nothing up next" only when playback really stops: repeat brings the same or the first song round again. */
class UpNextTest {
    private val q = listOf("a", "b", "c")

    @Test fun theNextSongComesNext() {
        assertEquals("b", upNextOf(q, 0, Player.REPEAT_MODE_OFF))
        assertEquals("b", upNextOf(q, 0, Player.REPEAT_MODE_ALL))
    }

    @Test fun theLastSongEndsItWithoutRepeat() {
        assertNull(upNextOf(q, 2, Player.REPEAT_MODE_OFF))
        assertNull(upNextOf(listOf("a"), 0, Player.REPEAT_MODE_OFF))
    }

    @Test fun repeatAllGoesBackToTheStartEvenForOneSong() {
        assertEquals("a", upNextOf(q, 2, Player.REPEAT_MODE_ALL))
        assertEquals("a", upNextOf(listOf("a"), 0, Player.REPEAT_MODE_ALL))
    }

    @Test fun repeatOnePlaysTheSameSongAgain() {
        assertEquals("c", upNextOf(q, 2, Player.REPEAT_MODE_ONE))
        assertEquals("a", upNextOf(q, 0, Player.REPEAT_MODE_ONE))
    }

    @Test fun anEmptyQueueHasNothing() {
        assertNull(upNextOf(emptyList<String>(), 0, Player.REPEAT_MODE_ALL))
    }
}
