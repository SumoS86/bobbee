package app.bobbee.music.playback

import androidx.media3.common.PlaybackException

/**
 * A song file that can't be played (deleted outside the app since the last scan, on a card that was taken out, no
 * longer readable, or damaged) stops the player with an error. Rather than sit there showing Pause in silence, the queue
 * moves on to the next song, up to [LIMIT] songs in a row; after that it stops, as the rest are likely gone too.
 */
internal class PlayFailures {
    private var inARow = 0

    /** A song couldn't be played: true to move on to the next one, false to stop. */
    fun failed(hasNext: Boolean): Boolean {
        inARow++
        return hasNext && inARow < LIMIT
    }

    /** A song played, or play was pressed: the count starts again. */
    fun reset() {
        inARow = 0
    }

    companion object {
        const val LIMIT = 3

        /** Whether [code] says the file itself couldn't be read: missing, not allowed, cut short, damaged or unplayable. */
        fun unreadable(code: Int): Boolean = when (code) {
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
            PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE -> true
            // ERROR_CODE_PARSING_* and ERROR_CODE_DECODER_* / ERROR_CODE_DECODING_*.
            in 3000..3999, in 4000..4999 -> true
            else -> false
        }
    }
}
