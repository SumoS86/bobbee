package app.bobbee.music.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every way of playing (a queue tap, headphones plugged back in, a media key, the widget) comes through
 * onPlayWhenReadyChanged to loadAgain, which asks [needsPrepare] what to do.
 */
class ReloadTest {
    @Test fun `play while stopped with a song there prepares it`() {
        assertTrue(needsPrepare(items = 3, idle = true))
    }

    @Test fun `a song loading or loaded already, or no song at all, is left alone`() {
        assertFalse(needsPrepare(items = 3, idle = false))
        assertFalse(needsPrepare(items = 0, idle = true))
        assertFalse(needsPrepare(items = 0, idle = false))
    }
}
