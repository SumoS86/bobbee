package app.bobbee.music.ui.components

import com.materialkolor.hct.Hct
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The colour clean-up for the artwork glows (the mini player's glow and the Immersive background, see [ArtBlur]). The
 * raw cover with its colours pushed made mud where colours mixed, grey fog from black or white covers, hot spots on
 * bright ones, and dark smudges behind dark text in light mode. Instead, every pixel keeps its hue but sits at one tone
 * (the accent's in dark mode, a pale tint in light mode), with no more colour than the accent has; after the blur the
 * tone is set again, and patches the blur turned grey lean towards the accent. Plain ARGB arrays, so it can be tested
 * away from Android; transparent pixels are skipped and alpha is never changed.
 */
internal object GlowColour {
    /** Before the blur: each pixel at [tone], keeping its hue, with its chroma capped at [maxChroma]. */
    fun lock(px: IntArray, tone: Double, maxChroma: Double) {
        for (i in px.indices) {
            val c = px[i]
            val a = c ushr 24
            if (a == 0) continue
            val h = Hct.fromInt(c or OPAQUE)
            val out = Hct.from(h.hue, min(h.chroma, maxChroma), tone).toInt()
            px[i] = (a shl 24) or (out and RGB)
        }
    }

    /**
     * After the blur: each pixel back at [tone] (blurring mixes tones), keeping its hue and chroma, then leaning
     * towards [accent] by how grey it has gone: fully at no colour, not at all from half the accent's chroma (or 8,
     * whichever is more). Black-and-white art ([maxChroma] 0) has no accent colour to lean to, so it stays grey.
     */
    fun relock(px: IntArray, tone: Double, maxChroma: Double, accent: Int) {
        val floor = max(8.0, maxChroma * 0.5)
        val ar = (accent shr 16) and 0xff
        val ag = (accent shr 8) and 0xff
        val ab = accent and 0xff
        for (i in px.indices) {
            val c = px[i]
            val a = c ushr 24
            if (a == 0) continue
            val h = Hct.fromInt(c or OPAQUE)
            val p = Hct.from(h.hue, h.chroma, tone).toInt()
            val w = if (maxChroma == 0.0) 0.0 else max(0.0, 1.0 - h.chroma / floor)
            fun mix(from: Int, to: Int) = (from + (to - from) * w).roundToInt().coerceIn(0, 255)
            val r = mix((p shr 16) and 0xff, ar)
            val g = mix((p shr 8) and 0xff, ag)
            val b = mix(p and 0xff, ab)
            px[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    private const val OPAQUE = 0xff000000.toInt()
    private const val RGB = 0x00ffffff
}
