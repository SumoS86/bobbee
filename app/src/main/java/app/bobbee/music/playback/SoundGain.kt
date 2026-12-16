@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package app.bobbee.music.playback

import android.util.Log
import app.bobbee.music.data.ReplayGainMode
import androidx.media3.common.C
import androidx.media3.common.Metadata
import androidx.media3.common.Timeline
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import androidx.media3.extractor.mp3.Mp3InfoReplayGain
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** ReplayGain values from a file's tags: gains in dB, peaks as linear sample values (1.0 is full scale). */
data class ReplayGain(val trackGainDb: Float?, val albumGainDb: Float?, val trackPeak: Float?, val albumPeak: Float?) {
    val isEmpty get() = trackGainDb == null && albumGainDb == null

    companion object {
        val NONE = ReplayGain(null, null, null, null)

        /**
         * Reads ReplayGain from Media3's metadata: Vorbis/FLAC/Opus comments (`REPLAYGAIN_*`, and Opus `R128_*`), ID3 `TXXX`
         * frames, and the ReplayGain fields in an MP3's LAME header.
         */
        fun from(metadata: Metadata?): ReplayGain {
            if (metadata == null) return NONE
            val tags = HashMap<String, String>()
            var lame: Mp3InfoReplayGain? = null
            for (i in 0 until metadata.length()) {
                when (val e = metadata.get(i)) {
                    is VorbisComment -> tags.putIfAbsent(e.key.uppercase(), e.value)
                    is TextInformationFrame -> if (e.id == "TXXX") e.description?.let { d -> e.values.firstOrNull()?.let { tags.putIfAbsent(d.uppercase(), it) } }
                    is Mp3InfoReplayGain -> lame = e
                }
            }
            return fromTags(tags, lame)
        }

        /** Tag values like "-4.94 dB" and "0.988" (R128 values are integers in 1/256 dB, against -23 LUFS instead of -18). */
        fun fromTags(tags: Map<String, String>, lame: Mp3InfoReplayGain? = null): ReplayGain {
            fun db(key: String) = tags[key]?.trim()?.removeSuffix("dB")?.removeSuffix("db")?.trim()?.replace(',', '.')?.toFloatOrNull()
            fun peak(key: String) = tags[key]?.trim()?.replace(',', '.')?.toFloatOrNull()?.takeIf { it > 0f }
            fun r128(key: String) = tags[key]?.trim()?.toIntOrNull()?.let { it / 256f + 5f }
            var track = db("REPLAYGAIN_TRACK_GAIN") ?: r128("R128_TRACK_GAIN")
            var album = db("REPLAYGAIN_ALBUM_GAIN") ?: r128("R128_ALBUM_GAIN")
            var trackPeak = peak("REPLAYGAIN_TRACK_PEAK")
            val albumPeak = peak("REPLAYGAIN_ALBUM_PEAK")
            if (lame != null) {
                for (f in listOfNotNull(lame.field1, lame.field2)) {
                    if (f.name == Mp3InfoReplayGain.GainField.NAME_RADIO && track == null) track = f.gain
                    if (f.name == Mp3InfoReplayGain.GainField.NAME_AUDIOPHILE && album == null) album = f.gain
                }
                if (trackPeak == null && lame.peak > 0f) trackPeak = lame.peak
            }
            return ReplayGain(track, album, trackPeak, albumPeak)
        }
    }
}

/**
 * How one song should sound: a steady [gain] (linear), and fades in over the first [fadeInUs] and out over the
 * last [fadeOutUs] of its [durationUs].
 *
 * For a crossfade, one player hands the song to another mid-way: the one letting go eases out over the
 * [handoffUs] before [cutAtUs] and is silent after it; the one taking over is silent until [handoffUs] before
 * [joinAtUs] and eases in to full by then.
 */
data class ItemPlan(
    val gain: Float,
    val durationUs: Long,
    val fadeInUs: Long,
    val fadeOutUs: Long,
    val cutAtUs: Long = C.TIME_UNSET,
    val joinAtUs: Long = C.TIME_UNSET,
    val handoffUs: Long = 0,
) {
    fun gainAt(positionUs: Long): Float {
        var g = gain
        if (fadeInUs > 0 && positionUs < fadeInUs) g *= SoundMath.fade(positionUs.toDouble() / fadeInUs)
        if (fadeOutUs > 0 && durationUs > 0) {
            val left = durationUs - positionUs
            if (left < fadeOutUs) g *= SoundMath.fade(left.toDouble() / fadeOutUs)
        }
        if (cutAtUs != C.TIME_UNSET) {
            val left = cutAtUs - positionUs
            if (left <= 0) return 0f
            if (left < handoffUs) g *= SoundMath.fade(left.toDouble() / handoffUs)
        }
        if (joinAtUs != C.TIME_UNSET) {
            val left = joinAtUs - positionUs
            if (left >= handoffUs) return 0f
            if (left > 0) g *= SoundMath.fade(1.0 - left.toDouble() / handoffUs)
        }
        return g
    }

    /** True if the gain is exactly 1 from [fromUs] for [spanUs], so audio can be passed straight through. */
    fun isUnity(fromUs: Long, spanUs: Long): Boolean =
        gain == 1f && (fadeInUs <= 0 || fromUs >= fadeInUs) && (fadeOutUs <= 0 || durationUs <= 0 || fromUs + spanUs <= durationUs - fadeOutUs) &&
            (cutAtUs == C.TIME_UNSET || fromUs + spanUs <= cutAtUs - handoffUs) && (joinAtUs == C.TIME_UNSET || fromUs >= joinAtUs)

    companion object {
        val UNITY = ItemPlan(1f, C.TIME_UNSET, 0, 0)
    }
}

object SoundMath {
    fun dbToGain(db: Float): Float = 10f.pow(db / 20f)

    /** An S-shaped fade from 0 to 1 that starts and ends gently (sine-shaped), for [x] from 0 to 1. */
    fun fade(x: Double): Float {
        val t = x.coerceIn(0.0, 1.0)
        return (0.5 - 0.5 * cos(PI * t)).toFloat()
    }

    /**
     * The steady gain for a song: ReplayGain (per [mode], with [preampDb] and an optional fallback for untagged
     * files), less [headroomDb] (room for EQ boosts), held below the song's peak when [preventClipping] is on.
     */
    fun steadyGain(rg: ReplayGain, mode: ReplayGainMode, useAlbum: Boolean, preampDb: Float, fallbackDb: Float, preventClipping: Boolean, headroomDb: Float): Float {
        var db = -headroomDb
        var peak: Float? = null
        if (mode != ReplayGainMode.Off) {
            val album = mode == ReplayGainMode.Album || (mode == ReplayGainMode.Auto && useAlbum)
            val gain = if (album) rg.albumGainDb ?: rg.trackGainDb else rg.trackGainDb ?: rg.albumGainDb
            peak = if (album) rg.albumPeak ?: rg.trackPeak else rg.trackPeak ?: rg.albumPeak
            db += (gain ?: fallbackDb) + preampDb
        }
        var g = dbToGain(db)
        if (preventClipping && peak != null && peak > 0f) g = min(g, 1f / peak)
        return g
    }
}

/** Works out each song's [ItemPlan]; called on the playback thread when a song's audio starts (or after a seek). */
fun interface GainPlanner {
    fun plan(timeline: Timeline, periodUid: Any?): ItemPlan
}

/**
 * Applies each song's gain and fades to its 16-bit audio inside the audio sink, so fades are sample-accurate,
 * survive gapless transitions, and need no timers or player volume. Other audio formats pass through untouched.
 */
class GainAudioProcessor(private val planner: GainPlanner) : BaseAudioProcessor() {
    @Volatile private var plan = ItemPlan.UNITY
    private var startUs = 0L
    private var frames = 0L

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) inputAudioFormat else AudioProcessor.AudioFormat.NOT_SET

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        startUs = streamMetadata.positionOffsetUs
        frames = 0
        plan = runCatching { planner.plan(streamMetadata.timeline, streamMetadata.periodUid) }.getOrDefault(ItemPlan.UNITY)
        if (DEBUG) Log.d(TAG, "flush offset=${startUs / 1000}ms period=${streamMetadata.periodUid} plan=$plan")
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val channels = inputAudioFormat.channelCount
        val rate = inputAudioFormat.sampleRate
        val frameBytes = 2 * channels
        val count = size / frameBytes
        val out = replaceOutputBuffer(size)
        val nowUs = startUs + frames * 1_000_000L / rate
        val spanUs = count * 1_000_000L / rate
        val p = plan
        if (p.isUnity(nowUs, spanUs)) {
            out.put(inputBuffer)
        } else {
            inputBuffer.order(ByteOrder.nativeOrder())
            for (i in 0 until count) {
                val g = p.gainAt(startUs + (frames + i) * 1_000_000L / rate)
                for (c in 0 until channels) {
                    val s = inputBuffer.getShort()
                    out.putShort((s * g).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
                }
            }
            // Any trailing bytes that don't make a whole frame pass through.
            while (inputBuffer.hasRemaining()) out.put(inputBuffer.get())
        }
        frames += count
        out.flip()
    }

    /** Asks for the current song's plan again (when a setting changes mid-song). */
    fun replan(timeline: Timeline, periodUid: Any?) {
        plan = runCatching { planner.plan(timeline, periodUid) }.getOrDefault(plan)
    }

    companion object {
        const val TAG = "BobbeeGain"
        const val DEBUG = false
    }
}

/**
 * The player's audio sink, passing each song's format on: it reads ReplayGain from the format's metadata and keeps
 * it by period, for [GainPlanner] to find when that song's audio starts.
 */
class GainAudioSink(
    sink: AudioSink,
    private val replayGain: ConcurrentHashMap<Any, ReplayGain>,
    /** Told of each restart, to watch for the output sounding again. */
    private val start: OutputStart? = null,
) : ForwardingAudioSink(sink) {
    /**
     * When the player last asked where the audio is while it was playing, on the [android.os.SystemClock.uptimeMillis]
     * clock. That's when it last worked out its position (see [PlayerHub.playbackNow]).
     */
    @Volatile var askedAt = 0L
        private set

    /**
     * When the audio output was last started, stopped or emptied (play, pause, a seek), on the same clock. It's the
     * player's own thread that does it, so this is on time, where the player's listeners hear of it a little later.
     */
    @Volatile var restartedAt = 0L
        private set

    /** How much audio the output holds, in µs, or less than 0 when not known. The player wakes about every half of it. */
    @Volatile var bufferUs = -1L
        private set

    // (The player's thread only.) Asks while paused say nothing about where the song is once it plays.
    private var running = false

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val us = super.getCurrentPositionUs(sourceEnded)
        if (running && us != AudioSink.CURRENT_POSITION_NOT_SET) {
            val now = android.os.SystemClock.uptimeMillis()
            // Once each time the player wakes (it asks a few times in a row then): the size is read from the AudioTrack.
            if (now - askedAt > 50) bufferUs = super.getAudioTrackBufferSizeUs()
            askedAt = now
        }
        return us
    }

    override fun play() {
        restarted(true)
        super.play()
    }

    override fun pause() {
        restarted(false)
        super.pause()
    }

    override fun flush() {
        restarted(running, emptied = true)
        super.flush()
    }

    override fun reset() {
        restarted(false, emptied = true)
        super.reset()
    }

    private fun restarted(running: Boolean, emptied: Boolean = false) {
        this.running = running
        restartedAt = android.os.SystemClock.uptimeMillis()
        start?.restarted(running, emptied, playbackParameters.speed)
    }

    override fun configure(config: AudioSink.AudioSinkConfig) {
        val uid = config.mediaPeriodId?.periodUid
        val rg = ReplayGain.from(config.format.metadata)
        if (uid != null) replayGain[uid] = rg
        if (GainAudioProcessor.DEBUG) Log.d(GainAudioProcessor.TAG, "configure period=$uid rg=$rg")
        super.configure(config)
    }
}
