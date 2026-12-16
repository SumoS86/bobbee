package app.bobbee.music.playback

import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.util.Log
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The five bands the app shows, in Hz. */
val EqBandHz = listOf(60, 230, 910, 3600, 14000)

val EqPresets: Map<String, List<Float>> = linkedMapOf(
    "flat" to listOf(0f, 0f, 0f, 0f, 0f),
    "bass" to listOf(6f, 4f, 0f, -1f, 1f),
    "vocal" to listOf(-2f, 0f, 4f, 3f, 0f),
    "night" to listOf(3f, 1f, 0f, -3f, -6f),
    "bright" to listOf(-1f, 0f, 1f, 3f, 5f),
)

val EqPresetNames = mapOf("flat" to "Flat", "bass" to "Bass boost", "vocal" to "Vocal", "night" to "Late night", "bright" to "Bright", "custom" to "Custom")

/** The app's five sliders as a smooth curve, for equalizers with other bands. */
object EqCurve {
    /** Octave bands from 31 Hz to 16 kHz, for the precise equalizer. */
    val PreciseHz = listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)

    /** Each precise band's upper edge: halfway (on a log scale) to the next band, and 20 kHz for the last. */
    val PreciseCutoffs: List<Float> = PreciseHz.mapIndexed { i, hz ->
        if (i == PreciseHz.lastIndex) 20000f else sqrt(hz.toFloat() * PreciseHz[i + 1])
    }

    /** The gain at [hz]: straight lines between the sliders on a log-frequency scale, level beyond the ends. */
    fun at(hz: Double, bandsDb: List<Float>): Float {
        val x = ln(hz.coerceAtLeast(1.0))
        val xs = EqBandHz.map { ln(it.toDouble()) }
        if (x <= xs.first()) return bandsDb.first()
        if (x >= xs.last()) return bandsDb.last()
        val i = xs.indexOfLast { it <= x }
        val t = (x - xs[i]) / (xs[i + 1] - xs[i])
        return (bandsDb[i] + (bandsDb[i + 1] - bandsDb[i]) * t).toFloat()
    }

    /** The device equalizer band nearest each of its centre frequencies takes that slider's value. */
    fun nearest(hz: Double): Int = EqBandHz.indices.minBy { abs(ln(EqBandHz[it].toDouble()) - ln(hz.coerceAtLeast(1.0))) }
}

/**
 * Equalizer and loudness boost attached to the player's audio session.
 *
 * The precise equalizer is Android's DynamicsProcessing: ten octave bands following the app's five sliders as a
 * smooth curve, and a limiter that catches peaks. Phones vary in how well they do it, so it can be turned off, and
 * if it can't be made at all the phone's own equalizer is used instead (its bands take the nearest slider's value).
 */
class AudioFx(private val sessionId: Int) {
    private var dp: DynamicsProcessing? = null
    private var eq: Equalizer? = null
    private var loudness: LoudnessEnhancer? = runCatching { LoudnessEnhancer(sessionId) }.getOrNull()

    /** False once the precise equalizer has failed to start on this phone. */
    var preciseAvailable = true
        private set

    val available: Boolean get() = dp != null || eq != null

    /** True while the precise equalizer is the one in use. */
    val precise: Boolean get() = dp != null

    fun apply(enabled: Boolean, bandsDb: List<Float>, loudnessDb: Float, precise: Boolean) {
        if (precise && preciseAvailable) {
            if (dp == null) {
                dp = runCatching { buildPrecise() }
                    .onFailure { preciseAvailable = false; Log.w(TAG, "precise equalizer unavailable", it) }
                    .getOrNull()
            }
        } else if (dp != null) {
            runCatching { dp?.release() }
            dp = null
        }
        if (dp != null) {
            runCatching { eq?.release() }
            eq = null
        } else if (eq == null) {
            eq = runCatching { Equalizer(0, sessionId) }.getOrNull()
        }

        dp?.let { d ->
            runCatching {
                EqCurve.PreciseHz.forEachIndexed { i, hz ->
                    d.setPreEqBandAllChannelsTo(i, DynamicsProcessing.EqBand(true, EqCurve.PreciseCutoffs[i], EqCurve.at(hz.toDouble(), bandsDb)))
                }
                d.enabled = enabled
            }.onFailure { Log.w(TAG, "precise equalizer settings", it) }
        }
        eq?.let { e ->
            runCatching {
                val range = e.bandLevelRange
                for (b in 0 until e.numberOfBands) {
                    val hz = e.getCenterFreq(b.toShort()) / 1000.0
                    val mb = (bandsDb[EqCurve.nearest(hz)] * 100).roundToInt().coerceIn(range[0].toInt(), range[1].toInt())
                    e.setBandLevel(b.toShort(), mb.toShort())
                }
                e.enabled = enabled
            }
        }
        loudness?.let { l ->
            runCatching {
                l.setTargetGain((loudnessDb * 100).roundToInt())
                l.enabled = loudnessDb > 0f
            }
        }
    }

    private fun buildPrecise(): DynamicsProcessing {
        val bands = EqCurve.PreciseHz.size
        val config = DynamicsProcessing.Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
            2,
            true, bands, // pre-EQ: the curve
            false, 0, // no multi-band compressor
            false, 0, // no post-EQ
            true, // limiter
        ).build()
        val d = DynamicsProcessing(0, sessionId, config)
        // A gentle limiter just under full scale, so boosts that still reach the top don't clip harshly.
        d.setLimiterAllChannelsTo(DynamicsProcessing.Limiter(true, true, 0, 1f, 60f, 10f, -1f, 0f))
        return d
    }

    fun release() {
        runCatching { dp?.release() }
        runCatching { eq?.release() }
        runCatching { loudness?.release() }
        dp = null
        eq = null
        loudness = null
    }

    private companion object {
        const val TAG = "BobbeeFx"
    }
}
