package app.bobbee.music.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Knowing when the audio output really starts sounding, and where the song is meanwhile (see OutputStart). */
class OutputStartTest {
    private val ms = 1_000_000L

    @Test fun `the output has started once two fresh timestamps show it moving`() {
        val w = StartWatch()
        val restart = 1_000 * ms
        // A stopped output keeps its last timestamp (from before the restart): it doesn't count.
        assertEquals(StartWatch.NOT_YET, w.see(restart, ok = true, frame = 40_000, stampNanos = 990 * ms, nowNanos = 1_020 * ms))
        assertEquals(StartWatch.NOT_YET, w.see(restart, ok = false, frame = 0, stampNanos = 0, nowNanos = 1_050 * ms))
        // The first fresh one: frame 40 000 heard at 1 105 ms. Not moving yet as far as can be told.
        assertEquals(StartWatch.NOT_YET, w.see(restart, ok = true, frame = 40_000, stampNanos = 1_105 * ms, nowNanos = 1_110 * ms))
        assertEquals(StartWatch.NOT_YET, w.see(restart, ok = true, frame = 40_000, stampNanos = 1_120 * ms, nowNanos = 1_125 * ms))
        // Moving on (its rate not known here): it began no later than the first fresh timestamp.
        assertEquals(1_105 * ms, w.see(restart, ok = true, frame = 41_400, stampNanos = 1_140 * ms, nowNanos = 1_142 * ms))
        assertEquals(1_105 * ms, w.known(restart, 1_800 * ms))
        // A new restart starts over.
        assertNull(w.known(2_000 * ms, 2_001 * ms))
        assertEquals(StartWatch.NOT_YET, w.see(2_000 * ms, ok = true, frame = 99_000, stampNanos = 1_900 * ms, nowNanos = 2_010 * ms))
    }

    @Test fun `it began when the frames heard since the restart say, from where the sound already is`() {
        // As on the phone: restarted at 1 000 ms on a fresh track (frame 0); 48 frames a ms.
        val w = StartWatch()
        val restart = 1_000 * ms
        val sr = 48_000
        fun see(frame: Long, at: Long) = w.see(restart, ok = true, frame = frame, stampNanos = at * ms, nowNanos = (at + 2) * ms, baseFrame = 0, sampleRate = sr)
        assertEquals(StartWatch.NOT_YET, see(11 * 48, 1_180)) // 11 ms heard by 1 180
        // 65 ms heard by 1 235: it began at 1 170 ms.
        assertEquals(1_170 * ms, see(65 * 48, 1_235))
        // A later, steadier timestamp says 139 ms heard by 1 285: it began earlier, at 1 146 ms.
        assertEquals(1_146 * ms, see(139 * 48, 1_285))
        // One saying it began later doesn't move it back.
        assertEquals(1_146 * ms, see(150 * 48, 1_335))
        // Nor can later ones move it more than 50 ms earlier in all (nor before the restart).
        assertEquals(1_120 * ms, see(400 * 48, 1_400))
        // Settled after a while: no need to look again.
        assertNull(w.known(restart, 1_700 * ms))
        assertEquals(1_120 * ms, w.known(restart, 1_900 * ms))
    }

    @Test fun `started again after a pause, the sound heard is counted from the frame it stopped at`() {
        val w = StartWatch()
        val restart = 5_000 * ms
        val sr = 48_000
        // The output had played 960 000 frames (20 s) when paused; resumed at 5 000 ms.
        assertEquals(StartWatch.NOT_YET, w.see(restart, true, 960_000, 4_200 * ms, 5_010 * ms, 960_000, sr)) // the old timestamp
        assertEquals(StartWatch.NOT_YET, w.see(restart, true, 960_480, 5_160 * ms, 5_162 * ms, 960_000, sr))
        // 2 400 frames (50 ms) heard by 5 200: it began at 5 150.
        assertEquals(5_150 * ms, w.see(restart, true, 962_400, 5_200 * ms, 5_202 * ms, 960_000, sr))
        // A track made anew since (fewer frames than at the restart): its first timestamp's time is kept.
        val v = StartWatch()
        assertEquals(StartWatch.NOT_YET, v.see(restart, true, 100, 5_100 * ms, 5_101 * ms, 960_000, sr))
        assertEquals(5_100 * ms, v.see(restart, true, 2_500, 5_150 * ms, 5_151 * ms, 960_000, sr))
    }

    @Test fun `the sound that ran on after a pause is counted from the frame heard at the pause`() {
        val sr = 48_000
        // Paused at 10 000 ms, its timestamp (taken since the last start) saying frame 480 000 was heard at 9 990.
        val heard = heardFrame(true, 480_000, 9_990 * ms, 10_000 * ms, sr, sinceNanos = 2_000 * ms)
        assertEquals(480_480L, heard)
        // Played again with 5 760 frames more taken in by then: 120 ms ran on.
        assertEquals(120_000L, ranOnUs(heard, 486_240, sr))
        // Never more than 200 ms, never less than nothing.
        assertEquals(RAN_ON_CAP_US, ranOnUs(heard, 480_480L + sr, sr))
        assertEquals(0L, ranOnUs(heard, 480_000, sr))
        // Not known: no timestamp, one from before the last start, or no rate.
        assertEquals(-1L, heardFrame(false, 480_000, 9_990 * ms, 10_000 * ms, sr, 2_000 * ms))
        assertEquals(-1L, heardFrame(true, 480_000, 1_990 * ms, 10_000 * ms, sr, 2_000 * ms))
        assertEquals(-1L, heardFrame(true, 480_000, 9_990 * ms, 10_000 * ms, 0, 2_000 * ms))
        assertEquals(0L, ranOnUs(-1, 486_240, sr))
    }

    @Test fun `paused only a moment, the sound ran on no further than the time since`() {
        val sr = 48_000
        // 120 ms of sound taken in, but played again 50 ms after the pause: the rest is still coming out from there.
        assertEquals(50_000L, ranOnUs(480_480, 486_240, sr, sincePauseUs = 50_000))
        assertEquals(120_000L, ranOnUs(480_480, 486_240, sr, sincePauseUs = 4_000_000))
        assertEquals(0L, ranOnUs(480_480, 486_240, sr, sincePauseUs = -5))
    }

    @Test fun `the sound that ran on is song at the speed it was played at`() {
        // 120 ms of sound at 2x was 240 ms of song, whatever the speed is when it's played again.
        assertEquals(240L, songMs(120_000, 2f))
        assertEquals(60L, songMs(120_000, 0.5f))
        assertEquals(120L, songMs(120_000, 1f))
    }

    @Test fun `without timestamps it gives up after half a second and goes on as before`() {
        val w = StartWatch()
        val restart = 1_000 * ms
        assertEquals(StartWatch.NOT_YET, w.see(restart, ok = false, frame = 0, stampNanos = 0, nowNanos = 1_400 * ms))
        assertEquals(StartWatch.UNKNOWN, w.see(restart, ok = false, frame = 0, stampNanos = 0, nowNanos = 1_501 * ms))
        assertEquals(StartWatch.UNKNOWN, w.known(restart, 1_502 * ms))
    }

    private fun at(reported: Long, now: Long, askedAt: Long = 5_000, resetAt: Long = 5_000, soundingAt: Long, startFrom: Long = 34_620, speed: Float = 1f) =
        carriedOn(reported, true, askedAt, resetAt, now, speed, 0, 454, soundingAt, startFrom)

    @Test fun `until it sounds, the song holds where it is`() {
        assertEquals(PlaybackNow(34_620, true, false, 1f), at(34_620, now = 5_090, soundingAt = StartWatch.NOT_YET))
    }

    @Test fun `once it sounds, the song is on by the time since, while the player's position is late to move`() {
        // Started sounding at 5 100 (restart at 5 000): at 5 166 the song is 66 ms on, though the player says 34 620.
        assertEquals(PlaybackNow(34_686, true, true, 1f), at(34_620, now = 5_166, soundingAt = 5_100))
        // The player asked at 5 216 and says 34 673 (late): the song is still taken as 116 ms on.
        assertEquals(PlaybackNow(34_736, true, true, 1f), at(34_673, now = 5_216, askedAt = 5_216, soundingAt = 5_100))
        // At twice the speed, twice as far.
        assertEquals(PlaybackNow(34_752, true, true, 2f), at(34_620, now = 5_166, soundingAt = 5_100, speed = 2f))
        // Once the player has caught up (or is ahead), it's the player's position.
        assertEquals(PlaybackNow(35_890, true, true, 1f), at(35_850, now = 6_340, askedAt = 6_300, soundingAt = 5_100))
        // After a couple of seconds, or a speed change since, only the player's.
        assertEquals(PlaybackNow(36_000, true, true, 1f), at(35_900, now = 7_200, askedAt = 7_100, soundingAt = 5_100))
        assertEquals(PlaybackNow(34_683, true, true, 1f), at(34_673, now = 5_226, askedAt = 5_216, resetAt = 5_200, soundingAt = 5_100))
        // Where it started wasn't known (the player had moved before it was seen sounding): the player's position.
        assertEquals(PlaybackNow(34_683, true, true, 1f), at(34_673, now = 5_226, askedAt = 5_216, soundingAt = 5_100, startFrom = -1))
    }

    @Test fun `when it can't tell, it's as before`() {
        assertEquals(PlaybackNow(34_620, true, true, 1f), at(34_620, now = 5_090, soundingAt = StartWatch.UNKNOWN, startFrom = -1))
    }
}
