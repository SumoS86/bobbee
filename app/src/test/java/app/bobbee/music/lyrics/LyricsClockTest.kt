package app.bobbee.music.lyrics

import app.bobbee.music.playback.PlaybackNow
import app.bobbee.music.playback.StartWatch
import app.bobbee.music.playback.carriedOn
import app.bobbee.music.playback.carryCapMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * The lyrics clock: small differences from the player are made up gradually, so while playing it never steps back or
 * jumps; seeks, pauses, a new song and the timing nudged are taken at once.
 */
class LyricsClockTest {
    private fun playing(base: Long, start: Long = 0L, speed: Float = 1f, offset: Long = 0L) = LyricsClock(base, start, true, speed, offset)

    @Test fun runsAtThePlaybackSpeed() {
        assertEquals(1_500L, playing(1_000).at(500))
        assertEquals(1_750L, playing(1_000, speed = 1.5f).at(500))
        assertEquals(1_000L, LyricsClock(1_000, 0, false, 1f, 0).at(500))
    }

    @Test fun aLittleOffIsLeftAlone() {
        val c = playing(1_000)
        assertNull(c.follow(1_500 + CLOCK_TOLERANCE_MS, 500, true, 1f, 0))
        assertNull(c.follow(1_500 - CLOCK_TOLERANCE_MS, 500, true, 1f, 0))
    }

    @Test fun behindIsMadeUpWithoutAJump() {
        val c = playing(1_000)
        val f = must(c.follow(1_560, 500, true, 1f, 0))
        // Carries on from where it was, then catches up within about CLOCK_SLEW_MS, and runs on with the player.
        assertEquals(1_500L, f.at(500))
        assertEquals(1_560L + 1_000, f.at(1_500), 1.0)
        assertSteady(f, 500, 3_000, 1f)
    }

    @Test fun aheadIsMadeUpWithoutGoingBack() {
        val c = playing(1_000)
        val f = must(c.follow(1_380, 500, true, 1f, 0)) // 120 ms ahead
        assertEquals(1_500L, f.at(500))
        assertSteady(f, 500, 3_000, 1f)
        assertEquals(1_380L + 2_500, f.at(3_000), 1.0)
    }

    @Test fun neverSlowerThanThreeQuartersSpeedWhileMakingUp() {
        val f = must(playing(1_000).follow(1_500 - (CLOCK_JUMP_MS - 1), 500, true, 1f, 0))
        for (t in 500L until 3_000L step 10) assertTrue(f.at(t + 10) - f.at(t) >= 7)
    }

    @Test fun aSeekOrANewSongJumps() {
        val c = playing(1_000)
        assertEquals(60_000L, must(c.follow(60_000, 500, true, 1f, 0)).at(500))
        assertEquals(200L, must(c.follow(200, 500, true, 1f, 0)).at(500))
    }

    @Test fun pausePlaySpeedAndOffsetAreTakenAtOnce() {
        val c = playing(1_000)
        // (Paused 3 ms short of the clock: it stops where it is, not a step back.)
        val paused = must(c.follow(1_497, 500, false, 1f, 0))
        assertEquals(1_500L, paused.at(9_000))
        assertNull(paused.follow(1_497, 9_000, false, 1f, 0))
        assertEquals(1_500L, must(paused.follow(1_497, 9_000, true, 1f, 0)).at(9_000))
        assertEquals(1_503L, must(c.follow(1_503, 500, false, 1f, 0)).at(9_000))
        assertEquals(1_700L, must(c.follow(1_700, 500, true, 1f, 200)).at(500))
        assertEquals(1_500L, must(c.follow(1_500, 500, true, 1.25f, 0)).at(500))
    }

    @Test fun waitsEndWhenTheTimeIsReached() {
        val clocks = listOf(
            playing(1_000),
            playing(1_000, speed = 0.75f),
            must(playing(1_000).follow(1_620, 500, true, 1f, 0)),
            must(playing(1_000).follow(1_200, 500, true, 1f, 0)),
        )
        for (c in clocks) for (v in listOf(1_501L, 1_550L, 1_900L, 2_400L, 9_000L)) {
            val t = c.timeOf(v)
            assertTrue("at(timeOf($v)) = ${c.at(t)}", c.at(t) >= v)
            assertTrue("waited too long for $v", c.at(t - 2) < v)
        }
        assertEquals(0L, playing(1_000).waitFor(900, 500))
        assertEquals(100L, playing(1_000).waitFor(1_600, 500))
    }

    /**
     * Like the player: it works its position out only when its playback thread wakes (every 254 ms here), and the
     * reports come every 253 ms, so a report alone is behind by an amount that creeps from 0 to a quarter of a second
     * and back. Carried on from when it was worked out, the clock stays within a few milliseconds and never steps.
     */
    @Test fun followsAPlayerThatUpdatesInSteps() {
        for (audioRate in listOf(1.0, 1.0004, 0.9996)) {
            val truth = { t: Long -> (t * audioRate).toLong() }
            val wake = 254L
            var clock = LyricsClock(0, 0, true, 1f, 0)
            var prev = clock.at(0)
            var worst = 0L
            for (t in 1L..120_000L) {
                if (t % 253 == 0L) {
                    val worked = t / wake * wake
                    val now = carriedOn(truth(worked), true, worked, -1, t, 1f, 0, carryCapMs(2 * wake * 1000, 1f))
                    clock.follow(now.positionMs, t, true, 1f, 0, now.moving)?.let { clock = it }
                }
                val v = clock.at(t)
                assertTrue("stepped back at $t", v >= prev)
                prev = v
                if (t > 2_000) worst = maxOf(worst, abs(v - truth(t)))
            }
            assertTrue("worst $worst ms at rate $audioRate", worst <= CLOCK_TOLERANCE_MS + 3)
        }
    }

    @Test fun startedAgainItWaitsForTheSoundThenGoesOnFromWhereTheSongIs() {
        // Paused at 34 545, played at 1 000: held until the output sounds.
        val paused = LyricsClock(34_545, 0, false, 1f, 0)
        val waiting = must(paused.follow(34_545, 1_000, true, 1f, 0, moving = false))
        assertTrue(waiting.held)
        assertEquals(34_545L, waiting.at(1_200))
        // Sounding since 1 170, seen at 1 235, the song 65 ms on: the clock goes on from there (a step forward).
        val on = must(waiting.follow(34_610, 1_235, true, 1f, 0, moving = true))
        assertTrue(on.moving)
        assertEquals(34_610L, on.at(1_235))
        assertEquals(34_710L, on.at(1_335))
        // Sounding but the song behind where it waited (it stopped a little past): no step back, made up as usual.
        val past = must(LyricsClock(34_560, 0, false, 1f, 0).follow(34_545, 1_000, true, 1f, 0, moving = false))
        val slow = must(past.follow(34_550, 1_200, true, 1f, 0, moving = true))
        assertEquals(34_560L, slow.at(1_200))
        assertSteady(slow, 1_200, 3_000, 1f)
        // A seek far away holds there until it sounds, then goes on from where the song is.
        val seek = must(on.follow(180_405, 2_000, true, 1f, 0, moving = false))
        assertEquals(180_405L, seek.at(2_100))
        assertEquals(180_452L, must(seek.follow(180_452, 2_134, true, 1f, 0, moving = true)).at(2_134))
    }

    @Test fun justAfterStartingItFollowsTheSongForwardAtOnce() {
        // Played again at 1 000, held until it sounds; on at 1 235 from 34 610 (the start step).
        val waiting = must(LyricsClock(34_545, 0, false, 1f, 0).follow(34_545, 1_000, true, 1f, 0, moving = false))
        val on = must(waiting.follow(34_610, 1_235, true, 1f, 0, moving = true))
        // Looked at often meanwhile, till the moment is over (while held it's looked at often anyway).
        assertFalse(waiting.followingStart(1_200))
        assertTrue(on.followingStart(1_235))
        assertTrue(on.followingStart(1_235 + START_FOLLOW_MS))
        assertFalse(on.followingStart(1_236 + START_FOLLOW_MS))
        // At 1 300 the start is found 40 ms earlier, so the song is 40 ms further on: taken at once, not made up.
        val found = must(on.follow(34_715, 1_300, true, 1f, 0))
        assertEquals(34_715L, found.at(1_300))
        assertEquals(34_815L, found.at(1_400))
        // Still within the moment (from the start step, not from the last correction): again at once.
        assertEquals(34_850L, must(found.follow(34_850, 1_420, true, 1f, 0)).at(1_420))
        // Behind, even then, it's made up without a step back.
        val behind = must(found.follow(34_780, 1_400, true, 1f, 0))
        assertEquals(34_815L, behind.at(1_400))
        assertSteady(behind, 1_400, 3_000, 1f)
        // After the moment, ahead is made up as usual again.
        val later = must(found.follow(36_515, 3_000, true, 1f, 0))
        assertEquals(36_415L, later.at(3_000))
        assertTrue(later.at(3_100) < 36_615L)
        // A clock that never waited to start (a seek while playing) makes a difference up as before.
        val running = playing(10_000, 0)
        assertFalse(running.followingStart(0))
        assertEquals(10_100L, must(running.follow(10_140, 100, true, 1f, 0)).at(100))
        // Stopped, or moved far (a seek), the moment is over.
        assertFalse(must(found.follow(34_830, 1_420, false, 1f, 0)).followingStart(1_420))
        assertFalse(must(found.follow(90_000, 1_420, true, 1f, 0)).followingStart(1_420))
    }

    @Test fun theMomentAfterStartingRunsFromTheStartStepNotFromTheLastCorrection() {
        // On at 1 235 from 34 610 (the start step).
        val waiting = must(LyricsClock(34_545, 0, false, 1f, 0).follow(34_545, 1_000, true, 1f, 0, moving = false))
        val on = must(waiting.follow(34_610, 1_235, true, 1f, 0, moving = true))
        // 500 ms on, the song is found 40 ms further on: within the moment, taken at once.
        val found = must(on.follow(35_150, 1_735, true, 1f, 0))
        assertEquals(35_150L, found.at(1_735))
        // 700 ms after the start step (but only 200 ms after that correction) it's 40 ms further on again: the moment is
        // over, so it's made up gradually, without a step.
        val later = must(found.follow(35_390, 1_935, true, 1f, 0))
        assertFalse(later.followingStart(1_935))
        assertEquals(35_350L, later.at(1_935))
        assertSteady(later, 1_935, 3_000, 1f)
        assertEquals(35_390L + 1_065, later.at(3_000), 1.0)
    }

    @Test fun playedAlreadySoundingItFollowsTheSongForwardAtOnceToo() {
        // Paused at 34 545; at play (1 000) the output is already sounding and the song 13 ms on: taken at once.
        val paused = LyricsClock(34_545, 0, false, 1f, 0)
        val on = must(paused.follow(34_558, 1_000, true, 1f, 0, moving = true))
        assertTrue(on.moving)
        assertEquals(34_558L, on.at(1_000))
        assertTrue(on.followingStart(1_000 + START_FOLLOW_MS))
        assertFalse(on.followingStart(1_001 + START_FOLLOW_MS))
        // Within the moment the start is found 30 ms earlier: again at once.
        assertEquals(34_688L, must(on.follow(34_688, 1_100, true, 1f, 0)).at(1_100))
        // About where it stopped: no step, but the moment is open all the same.
        val near = must(paused.follow(34_549, 1_000, true, 1f, 0, moving = true))
        assertEquals(34_545L, near.at(1_000))
        assertTrue(near.followingStart(1_000))
        assertEquals(34_700L, must(near.follow(34_700, 1_100, true, 1f, 0)).at(1_100))
        // The song a little behind where it stopped: no step back, made up as usual.
        val past = must(LyricsClock(34_560, 0, false, 1f, 0).follow(34_545, 1_000, true, 1f, 0, moving = true))
        assertEquals(34_560L, past.at(1_000))
        assertSteady(past, 1_000, 3_000, 1f)
        // Played far from where it stopped (a seek while paused), already sounding: there, with the moment open.
        val far = must(paused.follow(90_000, 1_000, true, 1f, 0, moving = true))
        assertEquals(90_000L, far.at(1_000))
        assertTrue(far.followingStart(1_000))
        // Not a start: the speed changed while playing.
        assertFalse(must(playing(10_000, 0).follow(10_100, 100, true, 1.5f, 0)).followingStart(100))
        // After the moment, ahead is made up as usual.
        val later = must(on.follow(36_658, 3_000, true, 1f, 0))
        assertEquals(36_558L, later.at(3_000))
    }

    @Test fun openedWhileTheSoundIsAboutToStartItStartsWithIt() {
        // Opened at 1 000 just after play, the output not sounding yet: held where the song is.
        val opened = LyricsClock.opened(34_545, 1_000, true, 1f, 0, moving = false)
        assertTrue(opened.held)
        assertEquals(34_545L, opened.at(1_200))
        // Sounding, seen at 1 235 with the song 65 ms on: on from there at once (a step forward), as at a start.
        val on = must(opened.follow(34_610, 1_235, true, 1f, 0, moving = true))
        assertEquals(34_610L, on.at(1_235))
        // For a moment after, the start found a little earlier is followed at once too.
        assertTrue(on.followingStart(1_235 + START_FOLLOW_MS))
        assertEquals(34_715L, must(on.follow(34_715, 1_300, true, 1f, 0)).at(1_300))
        // Opened while it's sounding, or paused: there, as before.
        val going = LyricsClock.opened(34_545, 1_000, true, 1f, 0, moving = true)
        assertTrue(going.moving)
        assertEquals(34_645L, going.at(1_100))
        val paused = LyricsClock.opened(34_545, 1_000, false, 1f, 0, moving = false)
        assertFalse(paused.held)
        assertEquals(34_545L, paused.at(5_000))
    }

    @Test fun aSeekIsTakenAtOnceHoweverSmallBackwardsToo() {
        val c = playing(10_000)
        // Sought 300 ms back at 500: the player says at once it's stopped there (buffering). There, not where the clock is.
        val stopped = must(c.follow(10_200, 500, false, 1f, 0, seek = true))
        assertEquals(10_200L, stopped.at(600))
        // The same stop that isn't a seek (the song ran dry a moment early): still no step back.
        assertEquals(10_500L, must(c.follow(10_200, 500, false, 1f, 0)).at(600))
        // Playing again from there: held until it sounds, then on from where the song is, as at a start.
        val waiting = must(stopped.follow(10_200, 540, true, 1f, 0, moving = false))
        assertTrue(waiting.held)
        assertEquals(10_200L, waiting.at(700))
        val on = must(waiting.follow(10_230, 700, true, 1f, 0, moving = true))
        assertEquals(10_230L, on.at(700))
        assertTrue(on.followingStart(700))
        // Seen only once it's playing again: there at once all the same, held until it sounds.
        val quick = must(c.follow(10_200, 500, true, 1f, 0, moving = false, seek = true))
        assertTrue(quick.held)
        assertEquals(10_200L, quick.at(600))
        // Small seeks seen already sounding, forward and back: there at once, not made up.
        assertEquals(10_650L, must(c.follow(10_650, 500, true, 1f, 0, seek = true)).at(500))
        assertEquals(10_350L, must(c.follow(10_350, 500, true, 1f, 0, seek = true)).at(500))
        // Without a seek, the same difference is only the player's steps: made up gradually, as before.
        assertEquals(10_500L, must(c.follow(10_350, 500, true, 1f, 0)).at(500))
        // Stopped a little short of the clock, then sought to just that place: there.
        val ranDry = must(c.follow(10_450, 500, false, 1f, 0))
        assertEquals(10_500L, ranDry.at(600))
        assertNull(ranDry.follow(10_450, 600, false, 1f, 0))
        assertEquals(10_450L, must(ranDry.follow(10_450, 600, false, 1f, 0, seek = true)).at(700))
        // Sought a little back while paused and played, seen at once: from the new place, not from where it stopped.
        val played = must(LyricsClock(10_500, 0, false, 1f, 0).follow(10_300, 600, true, 1f, 0, moving = false, seek = true))
        assertTrue(played.held)
        assertEquals(10_300L, played.at(700))
    }

    /**
     * A small seek while playing, as the player makes one: at once it says it's stopped (buffering) at the new place,
     * plays again a moment later, and the sound starts from there a little after that, seen in the output's timestamps
     * a moment later still. The lyrics go there at once, backwards too, wait for the sound, then land on it: never ahead
     * of it, and within a few milliseconds.
     */
    @Test fun aSmallSeekWhilePlayingLandsOnTheSound() {
        for (by in listOf(-390L, -250L, -100L, -20L, 20L, 100L, 250L, 390L)) for (startsAfter in listOf(60L, 150L, 220L)) {
            val wake = 254L
            val cap = carryCapMs(2 * wake * 1000, 1f)
            val seekAt = 5_000L
            val readyAt = seekAt + 40
            val soundAt = readyAt + startsAfter
            val seenAt = soundAt + 30
            val to = 100_000L + seekAt + by
            fun truth(t: Long) = when {
                t < seekAt -> 100_000L + t
                t < soundAt -> to
                else -> to + (t - soundAt)
            }
            fun now(t: Long): PlaybackNow = when {
                t < seekAt -> (t / wake * wake).let { worked -> carriedOn(truth(worked), true, worked, -1, t, 1f, 0, cap) }
                t < readyAt -> PlaybackNow(to, false, false, 1f, seeks = 1)
                t < soundAt -> PlaybackNow(to, true, false, 1f, seeks = 1)
                else -> {
                    // Sounding: its thread works the position out on each wake, a little late to move at first.
                    val worked = soundAt + (t - soundAt) / wake * wake
                    val reported = maxOf(to, truth(worked) - if (worked - soundAt < 500) 20 else 0)
                    val sounding = if (t < seenAt) StartWatch.NOT_YET else soundAt
                    carriedOn(reported, true, worked, readyAt, t, 1f, 0, cap, sounding, startFrom = to).copy(seeks = 1)
                }
            }
            val label = "sought by $by, sounding $startsAfter ms after play"
            var clock = LyricsClock(truth(0), 0, true, 1f, 0)
            var seen = 0
            var wasPlaying = true
            var look = Long.MAX_VALUE
            var prev = clock.at(0)
            var worstAhead = Long.MIN_VALUE
            var worstOff = 0L
            var movedAt = -1L
            for (t in 1L..9_000L) {
                val p = now(t)
                // As the lyrics screen looks: four times a second, at once on a seek, a play or a pause, and often while
                // held or just started.
                if (t % 253 == 0L || t == seekAt || p.playing != wasPlaying || t >= look) {
                    clock.follow(p.positionMs, t, p.playing, 1f, 0, p.moving, seek = p.seeks != seen)?.let { clock = it }
                    seen = p.seeks
                    wasPlaying = p.playing
                    look = if (clock.held || clock.followingStart(t)) t + CLOCK_HELD_LOOK_MS else Long.MAX_VALUE
                }
                val v = clock.at(t)
                if (t != seekAt) assertTrue("$label: stepped back at $t", v >= prev)
                prev = v
                if (t >= seekAt) worstAhead = maxOf(worstAhead, v - truth(t))
                if (t >= seekAt && clock.moving) {
                    if (movedAt < 0) movedAt = t
                    worstOff = maxOf(worstOff, abs(v - truth(t)))
                }
            }
            assertTrue("$label: $worstAhead ms ahead of the sound", worstAhead <= 0)
            assertTrue("$label: $worstOff ms off once going", worstOff <= 2)
            assertTrue("$label: went on ${movedAt - seenAt} ms after it was seen sounding", movedAt in seenAt..seenAt + CLOCK_HELD_LOOK_MS)
        }
    }

    @Test fun heldWhileThePlayerStallsThenGoesOnWithoutAStep() {
        val c = playing(1_000)
        // At 500 the player says it's playing but hasn't woken for too long: hold where the clock is.
        val held = must(c.follow(1_480, 500, true, 1f, 0, moving = false))
        assertTrue(held.held)
        assertFalse(held.moving)
        assertEquals(1_500L, held.at(500))
        assertEquals(1_500L, held.at(5_000))
        assertEquals(Long.MAX_VALUE, held.timeOf(1_600))
        assertNull(held.follow(1_480, 800, true, 1f, 0, moving = false))
        // It wakes again a little behind where the clock stopped: it goes on from there, slower for a moment, no step.
        val on = must(held.follow(1_430, 900, true, 1f, 0, moving = true))
        assertTrue(on.moving)
        assertEquals(1_500L, on.at(900))
        assertSteady(on, 900, 3_000, 1f)
        assertEquals(1_430L + 2_100, on.at(3_000), 1.0)
        // Held and the player turns up close by: it goes on from where it's held.
        assertEquals(1_500L, must(held.follow(1_503, 900, true, 1f, 0, moving = true)).at(900))
        // A seek while stalled still jumps.
        assertEquals(60_000L, must(held.follow(60_000, 900, true, 1f, 0, moving = false)).at(5_000))
    }

    /**
     * The playback thread stalls for two seconds (a busy processor) while the audio already handed over plays out:
     * the position is carried on only so far, then held, so the clock never runs far ahead or steps back, and it's
     * back in step soon after.
     */
    @Test fun aStalledPlayerIsHeldNotRunAhead() {
        val wake = 254L
        val buffer = 2 * wake
        val stallFrom = 10_000L
        val stallTo = 12_000L
        // The audio heard: it plays on through what was handed over before the stall, then stops until it ends.
        val lastWakeBefore = stallFrom / wake * wake
        fun truth(t: Long) = when {
            t < lastWakeBefore + buffer -> t
            t < stallTo -> lastWakeBefore + buffer
            else -> t - (stallTo - (lastWakeBefore + buffer))
        }
        fun lastWake(t: Long) = if (t in stallFrom until stallTo) lastWakeBefore else t / wake * wake
        var clock = LyricsClock(0, 0, true, 1f, 0)
        var prev = clock.at(0)
        var worstAhead = 0L
        var worstAfter = 0L
        for (t in 1L..20_000L) {
            if (t % 253 == 0L) {
                val worked = lastWake(t)
                val now = carriedOn(truth(worked), true, worked, -1, t, 1f, 0, carryCapMs(buffer * 1000, 1f))
                clock.follow(now.positionMs, t, true, 1f, 0, now.moving)?.let { clock = it }
            }
            val v = clock.at(t)
            assertTrue("stepped back at $t", v >= prev)
            prev = v
            worstAhead = maxOf(worstAhead, v - truth(t))
            if (t > stallTo + 1_500) worstAfter = maxOf(worstAfter, abs(v - truth(t)))
        }
        assertTrue("ran $worstAhead ms ahead", worstAhead <= 260)
        assertTrue("$worstAfter ms off after", worstAfter <= CLOCK_TOLERANCE_MS + 3)
    }

    @Test fun stoppingJustShortOfTheClockDoesntStepBack() {
        val c = playing(1_000)
        // The song ran dry at 1_450, a moment before the player said it had stopped (the clock had got to 1_500).
        val stopped = must(c.follow(1_450, 500, false, 1f, 0))
        assertEquals(1_500L, stopped.at(500))
        assertEquals(1_500L, stopped.at(9_000))
        assertNull(stopped.follow(1_450, 9_000, false, 1f, 0))
        // Plays again from 1_450: the clock goes on from 1_500, a little slower until the difference is made up.
        val on = must(stopped.follow(1_450, 9_000, true, 1f, 0))
        assertEquals(1_500L, on.at(9_000))
        assertSteady(on, 9_000, 11_000, 1f)
        assertEquals(1_450L + 2_000, on.at(11_000), 1.0)
        // A seek while stopped still moves it, even a small one; and so does a stop far short of the clock.
        assertEquals(1_300L, must(stopped.follow(1_300, 9_000, false, 1f, 0)).at(9_000))
        assertEquals(30_000L, must(stopped.follow(30_000, 9_000, false, 1f, 0)).at(9_000))
        assertEquals(900L, must(c.follow(900, 500, false, 1f, 0)).at(500))
        // Stopped where the clock is, or ahead of it: there.
        assertEquals(1_500L, must(c.follow(1_500, 500, false, 1f, 0)).at(9_000))
        assertEquals(1_520L, must(c.follow(1_520, 500, false, 1f, 0)).at(9_000))
    }

    /**
     * Pause, play and running dry, like the player: it works its position out each time its thread wakes, and only
     * while playing; play and pause restart that (the audio output's [resetAt]). The audio starts a little after play
     * ([startsAfter]), and runs dry a little before the player says it has stopped. Through all of it the clock never
     * steps back while playing or at the stop, is never ahead by more than the audio's late start, and is soon back in
     * step.
     */
    @Test fun startsAndStopsWithoutAStep() {
        for (speed in listOf(1f, 2f, 0.5f)) for (startsAfter in listOf(0L, 40L, 120L)) {
            val wake = (250 / speed).toLong()
            val playAt = 1_000L
            val dryAt = 6_000L
            val stopAt = dryAt + 90
            val againAt = 9_000L
            // The song heard: from 100 s, from [startsAfter] after play until it ran dry, then again at once.
            fun truth(t: Long): Long = 100_000L + when {
                t < playAt + startsAfter -> 0L
                t < dryAt -> ((t - playAt - startsAfter) * speed).toLong()
                t < againAt -> ((dryAt - playAt - startsAfter) * speed).toLong()
                else -> ((dryAt - playAt - startsAfter + t - againAt) * speed).toLong()
            }
            fun isPlaying(t: Long) = t in playAt until stopAt || t >= againAt
            var clock = LyricsClock(truth(0), 0, false, speed, 0)
            var prev = clock.at(0)
            var askedAt = -5_000L
            var resetAt = 0L
            var reported = truth(0)
            var wasPlaying = false
            var worstAhead = 0L
            val label = "speed $speed, audio $startsAfter ms after play"
            for (t in 0L..14_000L) {
                val playing = isPlaying(t)
                if (playing != wasPlaying) {
                    // The player's thread starts or stops the audio output 5 ms after play or pause.
                    resetAt = t + 5
                    reported = truth(t)
                    wasPlaying = playing
                }
                if (playing && t > resetAt && (t - resetAt) % wake == 5L) {
                    reported = truth(t)
                    askedAt = t
                }
                val tick = t % 253 == 0L
                if (tick || playing != clock.playing) {
                    val p = carriedOn(reported, playing, askedAt, resetAt, t, speed, 0, carryCapMs(500_000, speed))
                    clock.follow(p.positionMs, t, p.playing, speed, 0, p.moving)?.let { clock = it }
                }
                val v = clock.at(t)
                assertTrue("$label: stepped back at $t (${v - prev})", v >= prev)
                prev = v
                if (t in playAt until stopAt || t >= againAt) worstAhead = maxOf(worstAhead, v - truth(t))
                if (t in (playAt + 2_000) until dryAt || t > againAt + 2_500) {
                    assertTrue("$label: ${v - truth(t)} ms off at $t", abs(v - truth(t)) <= CLOCK_TOLERANCE_MS + 3)
                }
            }
            // Ahead by at most the audio's late start, or by how far it had run dry before the player said so.
            val allowed = maxOf(startsAfter, stopAt - dryAt) * speed + CLOCK_TOLERANCE_MS + 2
            assertTrue("$label: $worstAhead ms ahead at worst", worstAhead <= allowed)
        }
    }

    private fun assertSteady(c: LyricsClock, from: Long, to: Long, speed: Float) {
        var prev = c.at(from)
        for (t in from + 1..to) {
            val v = c.at(t)
            assertTrue("went back at $t", v >= prev)
            assertTrue("jumped at $t: ${v - prev}", v - prev <= (speed * 1.25 + 1).toLong())
            prev = v
        }
    }

    private fun <T> must(x: T?): T {
        assertTrue(x != null)
        return x!!
    }

    private fun assertEquals(expected: Long, actual: Long, delta: Double) = assertEquals(expected.toDouble(), actual.toDouble(), delta)
}
