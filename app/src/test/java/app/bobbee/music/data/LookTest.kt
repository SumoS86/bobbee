package app.bobbee.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LookTest {
    /** Installed copies must look exactly the same after the update. */
    @Test fun prettyIsTheDefaultAndHowTheAppAlwaysLooked() {
        assertEquals(LookPresets.Pretty, Settings().look)
        assertEquals(LookMode.Pretty, LookPresets.modeOf(Settings().look))
        assertEquals(Look.EFFECTS, LookPresets.Pretty.effectsOn)
        assertTrue(Settings().lookAuto)
    }

    @Test fun theModeIsWorkedOutFromTheFlags() {
        assertEquals(LookMode.Performance, LookPresets.modeOf(LookPresets.Performance))
        assertEquals(LookMode.Balanced, LookPresets.modeOf(LookPresets.Balanced))
        val tuned = LookPresets.Pretty.copy(playingBars = false)
        assertEquals(LookMode.Custom, LookPresets.modeOf(tuned))
        assertEquals(6, tuned.effectsOn)
        // Tuning back to a preset's values shows that preset again.
        assertEquals(LookMode.Pretty, LookPresets.modeOf(tuned.copy(playingBars = true)))
        assertEquals(0, LookPresets.Performance.effectsOn)
    }

    @Test fun choosingAPresetWritesEveryFlag() {
        val s = Settings().withLook(LookPresets.Balanced)
        assertEquals(LookPresets.Balanced, s.look)
        assertEquals(VelvetFinish.Sheen, s.lookVelvet)
        assertFalse(s.lookWarp)
    }

    @Test fun batterySaverLimitsToPerformanceOnlyWhenAllowed() {
        val saver = DeviceLimits(powerSave = true)
        assertEquals(LookPresets.Performance, effectiveLook(LookPresets.Pretty, auto = true, device = saver))
        assertEquals(LookPresets.Pretty, effectiveLook(LookPresets.Pretty, auto = false, device = saver))
        assertEquals(LookPresets.Performance, effectiveLook(LookPresets.Balanced, auto = true, device = DeviceLimits(hot = true)))
        assertEquals(LookPresets.Pretty, effectiveLook(LookPresets.Pretty, auto = true, device = DeviceLimits()))
    }

    @Test fun limitingNeverSwitchesSomethingOn() {
        val cap = LookPresets.Balanced
        val chosen = LookPresets.Performance.copy(warpShader = false, playingBars = true)
        val limited = chosen.limitedTo(cap)
        assertEquals(VelvetFinish.Off, limited.velvet)
        assertEquals(MotionStyle.Reduced, limited.motion)
        assertTrue(limited.playingBars)
        assertFalse(limited.warpShader)
    }

    /** Remove animations is accessibility: it wins whatever was chosen, but leaves the finish alone. */
    @Test fun removeAnimationsAlwaysStopsMotion() {
        val l = effectiveLook(LookPresets.Pretty, auto = false, device = DeviceLimits(animationsOff = true))
        assertEquals(MotionStyle.Reduced, l.motion)
        assertFalse(l.waveAnimation || l.playingBars || l.artworkMotion || l.entrances || l.warpShader)
        assertEquals(VelvetFinish.Full, l.velvet)
    }
}
