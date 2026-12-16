package app.bobbee.music.playback

import android.content.Context
import android.media.AudioTimestamp
import android.media.AudioTrack
import androidx.media3.common.AudioAttributes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioTrackProvider

/**
 * When the audio output really starts sounding after the player starts it, empties it (a seek) or starts it again
 * (play after pause). The player's own position stays where it was until its thread next wakes and asks, and on a
 * phone the output can take 100–200 ms to start: lyrics that took the position as moving from the moment of play got
 * ahead of the sound, then fell behind it as the position caught up. This reads the output's own timestamps from the
 * app's thread, so it knows within a frame or two, without waiting for the player to wake.
 *
 * After a pause the sound runs on a little (on a phone, about a tenth of a second: what was already on its way out),
 * while the player's position stays where it was heard at the pause. Played again, the sound carries on from where it
 * really stopped, so that's counted in where it started from (see [startedFrom]).
 *
 * It's also the player's AudioTrack provider (the usual one, each track remembered as it's made), which is how it sees
 * the output.
 */
@UnstableApi
class OutputStart : DefaultAudioSink.AudioTrackProvider {
    private val usual = DefaultAudioTrackProvider()
    @Volatile private var track: AudioTrack? = null

    /** When (System.nanoTime) the output was last started, emptied or stopped (see [restarted]). */
    @Volatile var restartedNanos = 0L
        private set

    // The output's frame count when it was last started (its playback head; nothing after it was emptied), and the
    // track that was: the sound heard since is the frames presented past it.
    @Volatile private var restartFrames = 0L
    @Volatile private var restartTrack: AudioTrack? = null

    // (The player's thread only.) The frame being heard at the last pause, and the track then, while nothing has been
    // emptied since; -1 if not known.
    private var pauseHeard = -1L
    private var pauseTrack: AudioTrack? = null
    private var pauseNanos = 0L
    private var pauseSpeed = 1f
    private val pauseStamp = AudioTimestamp()

    // The song that the sound running on after the pause before the last restart took up (ms), if that restart
    // started it again.
    @Volatile private var ranOnMs = 0L

    /**
     * The player's thread: the output was started ([running]) or stopped, or ([emptied]) emptied, while playing at
     * [speed].
     */
    fun restarted(running: Boolean, emptied: Boolean, speed: Float = 1f) {
        val t = track
        val head = if (t == null) -1L else try {
            t.playbackHeadPosition.toLong() and 0xFFFFFFFFL
        } catch (e: RuntimeException) {
            -1L
        }
        val rate = if (t == null) 0 else try {
            t.sampleRate
        } catch (e: RuntimeException) {
            0
        }
        // Started again after a pause, nothing emptied since: what was taken in by then has been heard (or is still
        // coming out, if it was only paused a moment), and the sound carries on from there. Played at the speed of the
        // time, which a change while paused doesn't alter.
        val now = System.nanoTime()
        ranOnMs = if (running && !emptied && t != null && t === pauseTrack) {
            songMs(ranOnUs(pauseHeard, head, rate, (now - pauseNanos) / 1000), pauseSpeed)
        } else 0L
        val pausing = !running && !emptied
        pauseHeard = if (pausing && t != null) heardFrame(t, rate) else -1L
        pauseTrack = if (pausing) t else null
        pauseNanos = now
        pauseSpeed = speed
        restartFrames = if (emptied || head < 0) 0L else head
        restartTrack = t
        restartedNanos = System.nanoTime()
    }

    private fun heardFrame(t: AudioTrack, rate: Int): Long {
        val ok = try {
            t.getTimestamp(pauseStamp)
        } catch (e: RuntimeException) {
            false
        }
        return heardFrame(ok, pauseStamp.framePosition, pauseStamp.nanoTime, System.nanoTime(), rate, restartedNanos)
    }

    override fun getAudioTrack(
        audioTrackConfig: AudioSink.AudioTrackConfig,
        audioAttributes: AudioAttributes,
        audioSessionId: Int,
        context: Context?,
    ): AudioTrack = usual.getAudioTrack(audioTrackConfig, audioAttributes, audioSessionId, context).also { track = it }

    override fun getAudioTrackChannelConfig(channelCount: Int): Int = usual.getAudioTrackChannelConfig(channelCount)

    // The app's thread only, from here on.
    private val watch = StartWatch()
    private val stamp = AudioTimestamp()
    private var fromRestart = Long.MIN_VALUE
    private var from = -1L

    /**
     * When the output began sounding since its last restart (uptime ms): worked back from its latest timestamp by the
     * sound heard since the restart, so the song can be taken from where the sound already is. [StartWatch.NOT_YET]
     * while it isn't sounding, or [StartWatch.UNKNOWN] when it can't tell (no output, or one without timestamps).
     */
    fun startedAt(): Long {
        val restart = restartedNanos
        val now = System.nanoTime()
        watch.known(restart, now)?.let { return toMs(it) }
        val t = track ?: return StartWatch.UNKNOWN
        val ok = try {
            t.getTimestamp(stamp)
        } catch (e: RuntimeException) {
            false
        }
        val base = if (t === restartTrack) restartFrames else 0L
        val rate = try {
            t.sampleRate
        } catch (e: RuntimeException) {
            0
        }
        return toMs(watch.see(restart, ok, stamp.framePosition, stamp.nanoTime, now, base, rate))
    }

    /**
     * Where the song was when the output was last started: the player's position ([reported]) the first time this is
     * asked after the restart, as long as that's before it was seen sounding ([soundingAt]); otherwise -1. Started again
     * after a pause, the sound that ran on after it is added.
     */
    fun startedFrom(reported: Long, soundingAt: Long): Long {
        val restart = restartedNanos
        if (restart != fromRestart) {
            fromRestart = restart
            from = if (soundingAt == StartWatch.NOT_YET) reported + ranOnMs else -1L
        }
        return from
    }

    private fun toMs(nanos: Long) = if (nanos > 0) nanos / 1_000_000 else nanos
}

/**
 * The frame being heard at [nowNanos], from a timestamp ([ok]: there was one; [frame] was being heard at [stampNanos])
 * taken since the output was last started ([sinceNanos]), at [sampleRate]; -1 if it can't tell.
 */
internal fun heardFrame(ok: Boolean, frame: Long, stampNanos: Long, nowNanos: Long, sampleRate: Int, sinceNanos: Long): Long =
    if (!ok || stampNanos <= sinceNanos || nowNanos < stampNanos || sampleRate <= 0) -1L
    else frame + (nowNanos - stampNanos) * sampleRate / 1_000_000_000L

/**
 * The sound that ran on after a pause, in µs of output: from the frame heard at the pause ([heardFrame]) to the frames
 * the output had taken in when started again ([head]); no more than the time since the pause ([sincePauseUs]: paused
 * only a moment, the rest is still to come out, from where the sound is now) nor [RAN_ON_CAP_US]; 0 if it can't tell.
 */
internal fun ranOnUs(heardFrame: Long, head: Long, sampleRate: Int, sincePauseUs: Long = Long.MAX_VALUE): Long =
    if (heardFrame < 0 || head <= heardFrame || sampleRate <= 0) 0L
    else minOf((head - heardFrame) * 1_000_000L / sampleRate, sincePauseUs.coerceAtLeast(0), RAN_ON_CAP_US)

/** The song (ms) that [outputUs] of sound played at [speed] took up. */
internal fun songMs(outputUs: Long, speed: Float): Long = (outputUs * speed / 1000).toLong()

/** The most sound counted as running on after a pause (a phone's runs about 110 ms). */
internal const val RAN_ON_CAP_US = 200_000L

/**
 * Decides from the output's timestamps when it started sounding after a restart (see [OutputStart]). A timestamp only
 * counts if it was taken after the restart (a stopped output keeps its last one), and the output has started once two
 * of them show it moving on. When it began is worked back from each timestamp by the frames presented since the
 * restart; for a short while the later readings (steadier, as the output settles) may move it earlier, by up to
 * [CATCH_UP_NANOS] in all and never before the restart, and so never past the sound itself.
 */
internal class StartWatch {
    private var restart = Long.MIN_VALUE
    private var firstFrame = -1L
    private var firstNanos = 0L
    private var started = NOT_YET
    private var seenAt = 0L
    private var firstBegan = 0L

    /** The answer for [restartNanos] at [nowNanos], if it's settled (no need to look at the output again); else null. */
    fun known(restartNanos: Long, nowNanos: Long): Long? = when {
        restartNanos != restart || started == NOT_YET -> null
        started == UNKNOWN -> UNKNOWN
        nowNanos - seenAt > SETTLE_NANOS -> started
        else -> null
    }

    /**
     * Looks at a timestamp ([ok]: there was one; it says [frame] was being heard at [stampNanos]) at [nowNanos]: returns
     * when the output began sounding since [restartNanos] (System.nanoTime), [NOT_YET], or [UNKNOWN]. [baseFrame] is the
     * output's frame count at the restart and [sampleRate] its rate (0 if not known: then the first timestamp's time).
     */
    fun see(restartNanos: Long, ok: Boolean, frame: Long, stampNanos: Long, nowNanos: Long, baseFrame: Long = 0L, sampleRate: Int = 0): Long {
        if (restartNanos != restart) {
            restart = restartNanos
            firstFrame = -1L
            started = NOT_YET
        }
        if (started == UNKNOWN) return UNKNOWN
        val fresh = ok && stampNanos > restartNanos
        if (started == NOT_YET) {
            if (fresh) {
                if (firstFrame < 0) {
                    firstFrame = frame
                    firstNanos = stampNanos
                } else if (frame > firstFrame) {
                    seenAt = nowNanos
                    firstBegan = began(frame, stampNanos, baseFrame, sampleRate) ?: firstNanos
                    started = firstBegan
                    return started
                }
            }
            // No sign of it after a while (an output without timestamps, say): go on as if it started on time.
            if (nowNanos - restartNanos > GIVE_UP_NANOS) started = UNKNOWN
            return started
        }
        // Started: a later timestamp may say it began a little earlier (never later: the song doesn't go back).
        if (fresh) began(frame, stampNanos, baseFrame, sampleRate)?.let { b ->
            started = minOf(started, maxOf(b, firstBegan - CATCH_UP_NANOS))
        }
        return started
    }

    /** When the sound heard by [stampNanos] (frames since [baseFrame]) began, no sooner than the restart; null if it can't tell. */
    private fun began(frame: Long, stampNanos: Long, baseFrame: Long, sampleRate: Int): Long? {
        if (sampleRate <= 0 || frame < baseFrame) return null
        val heard = (frame - baseFrame) * 1_000_000_000L / sampleRate
        return maxOf(stampNanos - heard, restart + 1)
    }

    companion object {
        const val NOT_YET = 0L
        const val UNKNOWN = -1L
        /** How long to look for the output starting before going on without knowing. */
        const val GIVE_UP_NANOS = 500_000_000L
        /** How long after it's seen sounding later timestamps may still say it began earlier. */
        const val SETTLE_NANOS = 600_000_000L
        /** How much earlier, in all, later timestamps may say it began. */
        const val CATCH_UP_NANOS = 50_000_000L
    }
}
