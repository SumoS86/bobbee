package app.bobbee.music.playback

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayFailuresTest {
    @Test
    fun `a song that can't be played moves the queue on, until a few fail in a row`() {
        val f = PlayFailures()
        val moves = (1..5).map { f.failed(hasNext = true) }
        assertEquals(listOf(true, true, false, false, false), moves)
    }

    @Test
    fun `a song that plays, or a press of play, starts the count again`() {
        val f = PlayFailures()
        f.failed(hasNext = true)
        f.failed(hasNext = true)
        f.reset()
        assertTrue(f.failed(hasNext = true))
        assertTrue(f.failed(hasNext = true))
    }

    @Test
    fun `the last song failing stops the queue`() {
        assertFalse(PlayFailures().failed(hasNext = false))
    }

    @Test
    fun `only a file that can't be read counts`() {
        for (code in listOf(
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
            PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        )) assertTrue("$code", PlayFailures.unreadable(code))
        for (code in listOf(
            PlaybackException.ERROR_CODE_UNSPECIFIED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            PlaybackException.ERROR_CODE_DRM_UNSPECIFIED,
        )) assertFalse("$code", PlayFailures.unreadable(code))
    }
}
