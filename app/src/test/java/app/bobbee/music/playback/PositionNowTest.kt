package app.bobbee.music.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The player's position carried on from when it was worked out (see PlayerHub.playbackNow). */
class PositionNowTest {
    private fun at(reported: Long, playing: Boolean = true, askedAt: Long = 5_000, resetAt: Long = 0, now: Long, speed: Float = 1f, durationMs: Long = 0, capMs: Long = 454) =
        carriedOn(reported, playing, askedAt, resetAt, now, speed, durationMs, capMs)

    @Test fun carriedOnFromWhenItWasWorkedOut() {
        assertEquals(PlaybackNow(1_100, true, true, 1f), at(1_000, now = 5_100))
        assertEquals(PlaybackNow(1_150, true, true, 1.5f), at(1_000, now = 5_100, speed = 1.5f))
        assertEquals(PlaybackNow(1_050, true, true, 0.5f), at(1_000, now = 5_100, speed = 0.5f))
    }

    @Test fun takenAsItIsWhenNotPlaying() {
        assertEquals(PlaybackNow(1_000, false, false, 1f), at(1_000, playing = false, now = 5_100))
    }

    @Test fun takenAsItIsUntilWorkedOutAgainAfterASeekOrPlay() {
        // Seeked (or started) at 5_050: the reported position is the new one, and nothing's been worked out since.
        assertEquals(PlaybackNow(30_000, true, true, 1f), at(30_000, askedAt = 5_000, resetAt = 5_050, now = 5_100))
        assertEquals(PlaybackNow(30_000, true, true, 1f), at(30_000, askedAt = 5_050, resetAt = 5_050, now = 5_100))
        assertEquals(PlaybackNow(30_040, true, true, 1f), at(30_000, askedAt = 5_060, resetAt = 5_050, now = 5_100))
        assertEquals(PlaybackNow(1_000, true, true, 1f), at(1_000, now = 4_990))
    }

    @Test fun holdsWhenThePlayerIsLateToWake() {
        // Up to the cap it's carried on; past it the player has stalled: it holds there, and isn't moving.
        assertEquals(PlaybackNow(1_454, true, true, 1f), at(1_000, now = 5_454))
        assertEquals(PlaybackNow(1_454, true, false, 1f), at(1_000, now = 5_455))
        assertEquals(PlaybackNow(1_454, true, false, 1f), at(1_000, now = 9_000))
        assertEquals(PlaybackNow(1_908, true, false, 2f), at(1_000, now = 9_000, speed = 2f))
    }

    @Test fun theCapFollowsTheBufferAndTheSpeed() {
        // The player wakes every half of the buffer at the speed; a little leeway on top.
        assertEquals(254L + CARRY_LEEWAY_MS, carryCapMs(508_000, 1f))
        assertEquals(375L + CARRY_LEEWAY_MS, carryCapMs(750_000, 1f))
        assertEquals(750L + CARRY_LEEWAY_MS, carryCapMs(750_000, 0.5f))
        assertEquals(187L + CARRY_LEEWAY_MS, carryCapMs(750_000, 2f))
        // Not known yet: Android's usual largest buffer.
        assertEquals(375L + CARRY_LEEWAY_MS, carryCapMs(-1, 1f))
        assertEquals(375L + CARRY_LEEWAY_MS, carryCapMs(Long.MIN_VALUE + 1, 1f))
    }

    @Test fun neverPastTheEnd() {
        assertEquals(180_000L, at(179_950, now = 5_200, durationMs = 180_000).positionMs)
        assertTrue(at(179_950, now = 5_200, durationMs = 180_000).moving)
        assertFalse(at(179_950, now = 9_200, durationMs = 180_000).moving)
    }
}
