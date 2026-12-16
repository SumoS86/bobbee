package app.bobbee.music.playback

import app.bobbee.music.data.ReplayGainMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundGainTest {
    private val eps = 1e-3f

    @Test fun `fade curve runs smoothly from silent to full`() {
        assertEquals(0f, SoundMath.fade(0.0), eps)
        assertEquals(0.5f, SoundMath.fade(0.5), eps)
        assertEquals(1f, SoundMath.fade(1.0), eps)
        assertEquals(1f, SoundMath.fade(3.0), eps)
    }

    @Test fun `songs fade in at the start and out at the end only`() {
        val p = ItemPlan(gain = 1f, durationUs = 40_000_000, fadeInUs = 4_000_000, fadeOutUs = 4_000_000)
        assertEquals(0f, p.gainAt(0), eps)
        assertEquals(0.5f, p.gainAt(2_000_000), eps)
        assertEquals(1f, p.gainAt(20_000_000), eps)
        assertEquals(0.5f, p.gainAt(38_000_000), eps)
        assertEquals(0f, p.gainAt(40_000_000), eps)
        assertTrue(p.isUnity(5_000_000, 1_000_000))
        assertFalse(p.isUnity(35_500_000, 1_000_000))
        assertFalse(p.isUnity(3_000_000, 100_000))
    }

    @Test fun `a crossfade hand-over passes the song from one player to the other without a dip`() {
        val main = ItemPlan(1f, 200_000_000, 0, 6_000_000, cutAtUs = 194_000_000, handoffUs = 120_000)
        val tail = ItemPlan(1f, 200_000_000, 0, 6_000_000, joinAtUs = 194_000_000, handoffUs = 120_000)
        assertEquals(1f, main.gainAt(193_000_000), 0f)
        assertEquals(0f, tail.gainAt(193_000_000), 0f)
        // Within the hand-over the two copies of the same audio add up to the whole.
        for (us in 193_880_000L..194_000_000L step 10_000) assertEquals(1f, main.gainAt(us) + tail.gainAt(us), 1e-4f)
        assertEquals(0f, main.gainAt(194_000_000), 0f)
        assertEquals(0f, main.gainAt(199_000_000), 0f)
        // Then the tail carries the song's own fade-out to silence at the end.
        assertEquals(1f, tail.gainAt(194_000_000), 1e-4f)
        assertEquals(0.5f, tail.gainAt(197_000_000), 1e-4f)
        assertEquals(0f, tail.gainAt(200_000_000), 1e-4f)
        assertTrue(!main.isUnity(193_800_000, 100_000) && main.isUnity(190_000_000, 100_000))
        assertTrue(!tail.isUnity(194_000_000, 100_000))
    }

    @Test fun `ReplayGain tags in their usual spellings`() {
        val rg = ReplayGain.fromTags(mapOf("REPLAYGAIN_TRACK_GAIN" to "-4.94 dB", "REPLAYGAIN_ALBUM_GAIN" to "-6,10 dB", "REPLAYGAIN_TRACK_PEAK" to "0.988"))
        assertEquals(-4.94f, rg.trackGainDb!!, eps)
        assertEquals(-6.10f, rg.albumGainDb!!, eps)
        assertEquals(0.988f, rg.trackPeak!!, eps)
        assertNull(rg.albumPeak)
    }

    @Test fun `Opus R128 gains are moved from -23 to -18 LUFS`() {
        val rg = ReplayGain.fromTags(mapOf("R128_TRACK_GAIN" to "-512"))
        assertEquals(-2f + 5f, rg.trackGainDb!!, eps)
    }

    @Test fun `steady gain follows the mode, pre-amp, fallback, clipping and EQ headroom`() {
        val rg = ReplayGain(trackGainDb = -6f, albumGainDb = -3f, trackPeak = 0.5f, albumPeak = null)
        // Off: only the EQ headroom applies.
        assertEquals(SoundMath.dbToGain(-4f), SoundMath.steadyGain(rg, ReplayGainMode.Off, false, 0f, 0f, true, 4f), eps)
        assertEquals(SoundMath.dbToGain(-6f), SoundMath.steadyGain(rg, ReplayGainMode.Track, false, 0f, 0f, true, 0f), eps)
        assertEquals(SoundMath.dbToGain(-3f), SoundMath.steadyGain(rg, ReplayGainMode.Album, false, 0f, 0f, false, 0f), eps)
        // Auto uses the album level when the neighbours are from the same album.
        assertEquals(SoundMath.dbToGain(-3f), SoundMath.steadyGain(rg, ReplayGainMode.Auto, true, 0f, 0f, false, 0f), eps)
        assertEquals(SoundMath.dbToGain(-6f), SoundMath.steadyGain(rg, ReplayGainMode.Auto, false, 0f, 0f, false, 0f), eps)
        // A big pre-amp is held below the peak (0.5 means at most 2x): -6 + 18 = +12 dB would be about 4x.
        assertEquals(2f, SoundMath.steadyGain(rg, ReplayGainMode.Track, false, 18f, 0f, true, 0f), eps)
        assertEquals(SoundMath.dbToGain(12f), SoundMath.steadyGain(rg, ReplayGainMode.Track, false, 18f, 0f, false, 0f), eps)
        // Untagged songs use the fallback.
        assertEquals(SoundMath.dbToGain(-5f), SoundMath.steadyGain(ReplayGain.NONE, ReplayGainMode.Track, false, 0f, -5f, true, 0f), eps)
    }
}

class EqCurveTest {
    @Test fun `the precise bands follow the five sliders as a smooth curve`() {
        val bands = listOf(6f, 4f, 0f, -1f, 1f)
        // On a slider's own frequency, its value; beyond the ends, level.
        org.junit.Assert.assertEquals(6f, EqCurve.at(60.0, bands), 1e-4f)
        org.junit.Assert.assertEquals(6f, EqCurve.at(31.0, bands), 1e-4f)
        org.junit.Assert.assertEquals(1f, EqCurve.at(16000.0, bands), 1e-4f)
        // Between two sliders, in between (halfway on a log scale is the halfway value).
        org.junit.Assert.assertEquals(5f, EqCurve.at(kotlin.math.sqrt(60.0 * 230.0), bands), 1e-3f)
        val v = EqCurve.at(500.0, bands)
        org.junit.Assert.assertTrue(v in 0f..4f)
        // Band edges rise from bottom to top and end at 20 kHz.
        org.junit.Assert.assertTrue(EqCurve.PreciseCutoffs.zipWithNext().all { (a, b) -> a < b })
        org.junit.Assert.assertEquals(20000f, EqCurve.PreciseCutoffs.last(), 0f)
        org.junit.Assert.assertEquals(4, EqCurve.nearest(12000.0))
    }
}
