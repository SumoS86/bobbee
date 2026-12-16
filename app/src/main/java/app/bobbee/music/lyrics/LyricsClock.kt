package app.bobbee.music.lyrics

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min

/**
 * Where the lyrics are: the playback position plus the timing offsets, as a smooth line through time, so what's drawn
 * between the player's reports doesn't wait on them.
 *
 * While playing it only ever moves forward. When it's found a little off the player, it doesn't jump: it runs a little
 * fast or slow for a few hundred milliseconds until the difference is made up, so the fill never steps back or
 * stutters. A seek, a pause, a new song, or the timing nudged still moves it at once, as it should; a seek even when
 * it's small, backwards too, as the sound itself goes there.
 *
 * If the player stops saying where it is while it should be playing (a stall), the clock is [held] where it is until
 * the player goes on, rather than running ahead of the song. When the song stops a little short of where the clock
 * has got to (it ran dry a moment before the player said so), the clock stops where it is rather than stepping back,
 * and makes the difference up once it plays again. For a moment after it starts moving ([START_FOLLOW_MS]), whether
 * after a hold or sounding at once, the song found further on is followed at once rather than made up: the start can
 * still be found a little earlier then.
 *
 * Times are milliseconds: lyrics time, and real time on the [android.os.SystemClock.uptimeMillis] clock. [base] is the
 * lyrics time at real time [start]; from there it runs at [speed], plus [slew] for the first [slewMs] while a
 * difference is being made up.
 */
@androidx.compose.runtime.Immutable
internal class LyricsClock(
    private val base: Long,
    private val start: Long,
    val playing: Boolean,
    val speed: Float,
    val offset: Long,
    private val slew: Double = 0.0,
    private val slewMs: Long = 0L,
    val held: Boolean = false,
    /** Stopped: where the player said it stopped, which the clock may be a little past. */
    private val rest: Long = base,
    /** Held because the song has just started (or started again) and isn't sounding yet, not because it stalled. */
    private val starting: Boolean = false,
    /** When (real time) it last started moving, after [starting] or on play with the song already sounding; none if never. */
    private val startedAt: Long = Long.MIN_VALUE,
) {
    /** Whether it's running: playing, and not held. */
    val moving: Boolean get() = playing && !held

    /** The lyrics time at real time [t]. */
    fun at(t: Long): Long {
        if (!moving) return base
        val d = (t - start).coerceAtLeast(0L)
        // (A hair added so a time [timeOf] gives isn't read as just short of it.)
        return base + floor(d * speed.toDouble() + slew * min(d, slewMs) + 1e-6).toLong()
    }

    fun now(): Long = at(android.os.SystemClock.uptimeMillis())

    /** Whether, at real time [t], it's still in the moment after starting when the song found further on is followed at once. */
    fun followingStart(t: Long): Boolean = moving && startedAt != Long.MIN_VALUE && t - startedAt <= START_FOLLOW_MS

    /** The real time when it reaches lyrics time [v] (it's there already when that's before [start]; never while held). */
    fun timeOf(v: Long): Long {
        val ahead = (v - base).toDouble()
        if (!playing || ahead <= 0) return start
        if (held) return Long.MAX_VALUE
        val fast = speed + slew
        val madeUp = fast * slewMs
        val d = if (ahead <= madeUp) ahead / fast else slewMs + (ahead - madeUp) / speed
        return start + ceil(d).toLong()
    }

    /** How long to wait, in real time from [t], until it reaches lyrics time [v]. */
    fun waitFor(v: Long, t: Long = android.os.SystemClock.uptimeMillis()): Long = (timeOf(v) - t).coerceAtLeast(0L)

    /**
     * The clock to go on with, now that the player is at lyrics time [target] at real time [t]; null to keep this one.
     * Small differences are made up gradually (see the class), big ones (a new song) and any change of playing, [speed]
     * or [offset] are taken at once, and so is a [seek] (the player was sought since it was last looked at), whatever
     * its size. While playing but not [moving] (a stall), it holds where it is, and goes on from there, without a step,
     * once the player does.
     */
    fun follow(target: Long, t: Long, playing: Boolean, speed: Float, offset: Long, moving: Boolean = playing, seek: Boolean = false): LyricsClock? {
        val same = speed == this.speed && offset == this.offset
        if (same && this.playing && !playing) {
            // Stopping: where the clock is, if the player stopped just short of it (no step back), else where it stopped.
            // A seek while playing stops it for a moment too: there, even a little behind.
            val here = at(t)
            return LyricsClock(if (!seek && target < here && here - target <= CLOCK_JUMP_MS) here else target, t, false, speed, offset, rest = target)
        }
        if (same && !this.playing && playing && !seek && abs(target - base) <= CLOCK_JUMP_MS) {
            // Going on from about where it stopped: from where the clock is, making any difference up as usual. Already
            // sounding, it has just started: the song found further on is followed at once for a moment, as after a hold.
            val on = LyricsClock(base, t, true, speed, offset, held = !moving, starting = !moving, startedAt = if (moving) t else Long.MIN_VALUE)
            return on.follow(target, t, true, speed, offset, moving) ?: on
        }
        if (playing != this.playing || !same) {
            val startedNow = playing && moving && !this.playing
            return LyricsClock(target, t, playing, speed, offset, held = playing && !moving, starting = playing && !moving, startedAt = if (startedNow) t else Long.MIN_VALUE)
        }
        if (!playing) return if (target == rest && !seek) null else LyricsClock(target, t, false, speed, offset)
        val here = at(t)
        val off = target - here
        if (seek || abs(off) > CLOCK_JUMP_MS) return LyricsClock(target, t, true, speed, offset, held = !moving, starting = !moving)
        if (!moving) return if (held) null else LyricsClock(here, t, true, speed, offset, held = true)
        val since = if (held && starting) t else startedAt
        // Just started and now sounding, with the song already past where the clock waited: on from where the song is
        // (a step forward as the line starts, never back), rather than making it up slowly from behind. So too for a
        // moment after: the player can still find the start a little earlier, which puts the song a little further on.
        val justStarted = since != Long.MIN_VALUE && t - since <= START_FOLLOW_MS
        if (justStarted && off > CLOCK_TOLERANCE_MS || held && starting && off > 0) {
            return LyricsClock(target, t, true, speed, offset, startedAt = since)
        }
        if (abs(off) <= CLOCK_TOLERANCE_MS) return if (held) LyricsClock(here, t, true, speed, offset, startedAt = since) else null
        val rate = (off.toDouble() / CLOCK_SLEW_MS).coerceIn(-CLOCK_MAX_SLEW * speed, CLOCK_MAX_SLEW * speed)
        return LyricsClock(here, t, true, speed, offset, rate, ceil(off / rate).toLong(), startedAt = since)
    }

    companion object {
        /**
         * The clock for lyrics opened at real time [t], with the player at lyrics time [target]. Playing but not
         * [moving] yet (the sound about to start), it's held as at a start: once the song sounds it goes on from where
         * the song is, and for a moment after follows it forward at once, rather than making the start up slowly.
         */
        fun opened(target: Long, t: Long, playing: Boolean, speed: Float, offset: Long, moving: Boolean): LyricsClock =
            LyricsClock(target, t, playing, speed, offset, held = playing && !moving, starting = playing && !moving)
    }
}

/** How far off the player the clock can be before it's corrected. */
internal const val CLOCK_TOLERANCE_MS = 6L

/**
 * For this long after the clock starts moving with the song, the song found further on is followed at once; behind, it's
 * made up as usual. It's as long as the player may still find the start a little earlier (see StartWatch).
 */
internal const val START_FOLLOW_MS = app.bobbee.music.playback.StartWatch.SETTLE_NANOS / 1_000_000

/** Beyond this the player has jumped (a new song, a seek it wasn't told of), and so does the clock. */
internal const val CLOCK_JUMP_MS = 400L

/** A difference is made up over about this long. */
internal const val CLOCK_SLEW_MS = 400L

/** While making one up, the clock runs at most this much faster or slower (a quarter: never backwards). */
internal const val CLOCK_MAX_SLEW = 0.25

/** While held, how often the lyrics look again at whether the player is moving. */
internal const val CLOCK_HELD_LOOK_MS = 32L
