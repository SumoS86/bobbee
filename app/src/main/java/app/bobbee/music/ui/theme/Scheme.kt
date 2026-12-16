package app.bobbee.music.ui.theme

import android.graphics.Bitmap
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.scale
import com.materialkolor.hct.Hct
import com.materialkolor.palettes.TonalPalette
import com.materialkolor.quantize.QuantizerCelebi
import com.materialkolor.score.Score

/**
 * The app's colour recipe: velvet. Built from a single seed colour.
 *  - Light: crushed velvet in daylight. Rich jewel-tone primary, plush dusty containers and soft,
 *    slightly deeper tinted surfaces (not stark white).
 *  - Dark: velvet at night. Deep jewel-toned surfaces (wine, plum, midnight) with rich, glowing accents.
 *    With pure black on, the background is #000 for OLED screens but the containers stay velvety.
 * The sheen and pile texture on top of these colours live in Velvet.kt.
 */
object Schemes {
    private fun TonalPalette.c(tone: Int) = Color(tone(tone))

    /**
     * How colourful the theme may be, from the seed's own chroma: 0 for black-and-white artwork (a monochrome
     * velvet: charcoal, graphite, silver), rising through muted for faded or sepia art, up to 1 for colourful art.
     */
    private fun richness(seed: Int): Double {
        val c = Hct.fromInt(seed).chroma
        return when {
            c < 6.0 -> 0.0
            c < 30.0 -> (c - 6.0) / 24.0
            else -> 1.0
        }
    }

    /**
     * [seed], or one shared grey for every colourless one: they all build the same colours, so going from one black and
     * white cover to another is no change at all rather than a fade between two identical schemes.
     */
    fun shared(seed: Int): Int = if (richness(seed) == 0.0) 0xFF808080.toInt() else seed

    fun build(seed: Int, dark: Boolean, pureBlack: Boolean): ColorScheme {
        val h = Hct.fromInt(seed).hue
        val k = richness(seed)
        // Chroma scaled by how colourful the seed is; muted art keeps at least a quarter of it, black and white none.
        fun pal(hue: Double, chroma: Double) = TonalPalette.fromHueAndChroma((hue + 360.0) % 360.0, if (k == 0.0) 0.0 else chroma * (0.25 + 0.75 * k))
        val err = TonalPalette.fromHueAndChroma(25.0, 84.0) // errors stay red, even in monochrome
        // Fixed roles are the same in light and dark.
        val pf = pal(h, 56.0)
        val sf = pal(h, 26.0)
        val tf = pal(h + 45, 44.0)
        return if (!dark) {
            val p = pal(h, 58.0)
            val s = pal(h, 24.0)
            val t = pal(h + 45, 40.0)
            val n = pal(h, 10.0)
            val nv = pal(h, 16.0)
            lightColorScheme(
                primary = p.c(35), onPrimary = p.c(100), primaryContainer = p.c(84), onPrimaryContainer = p.c(20),
                inversePrimary = p.c(80),
                secondary = s.c(40), onSecondary = s.c(100), secondaryContainer = s.c(87), onSecondaryContainer = s.c(22),
                tertiary = t.c(38), onTertiary = t.c(100), tertiaryContainer = t.c(85), onTertiaryContainer = t.c(20),
                background = n.c(95), onBackground = n.c(10),
                surface = n.c(95), onSurface = n.c(10), surfaceVariant = nv.c(88), onSurfaceVariant = nv.c(30),
                surfaceTint = p.c(35), inverseSurface = n.c(20), inverseOnSurface = n.c(94),
                error = err.c(40), onError = err.c(100), errorContainer = err.c(90), onErrorContainer = err.c(30),
                outline = nv.c(48), outlineVariant = nv.c(78), scrim = Color.Black,
                surfaceBright = n.c(97), surfaceDim = n.c(86),
                surfaceContainerLowest = n.c(98), surfaceContainerLow = nv.c(93), surfaceContainer = nv.c(91),
                surfaceContainerHigh = nv.c(89), surfaceContainerHighest = nv.c(86),
                primaryFixed = pf.c(88), primaryFixedDim = pf.c(76), onPrimaryFixed = pf.c(12), onPrimaryFixedVariant = pf.c(30),
                secondaryFixed = sf.c(88), secondaryFixedDim = sf.c(78), onSecondaryFixed = sf.c(12), onSecondaryFixedVariant = sf.c(30),
                tertiaryFixed = tf.c(88), tertiaryFixedDim = tf.c(76), onTertiaryFixed = tf.c(12), onTertiaryFixedVariant = tf.c(30),
            )
        } else {
            val p = pal(h, 62.0)
            val s = pal(h, 30.0)
            val t = pal(h + 45, 48.0)
            val n = pal(h, 14.0)
            val nv = pal(h, 22.0)
            val surface = if (pureBlack) Color.Black else n.c(6)
            darkColorScheme(
                primary = p.c(80), onPrimary = p.c(18), primaryContainer = p.c(27), onPrimaryContainer = p.c(91),
                inversePrimary = p.c(40),
                secondary = s.c(80), onSecondary = s.c(18), secondaryContainer = s.c(24), onSecondaryContainer = s.c(90),
                tertiary = t.c(82), onTertiary = t.c(18), tertiaryContainer = t.c(28), onTertiaryContainer = t.c(91),
                background = surface, onBackground = n.c(92),
                surface = surface, onSurface = n.c(92), surfaceVariant = nv.c(24), onSurfaceVariant = nv.c(78),
                surfaceTint = p.c(80), inverseSurface = n.c(90), inverseOnSurface = n.c(12),
                error = err.c(80), onError = err.c(20), errorContainer = err.c(30), onErrorContainer = err.c(90),
                outline = nv.c(56), outlineVariant = nv.c(26), scrim = Color.Black,
                surfaceBright = n.c(22), surfaceDim = surface,
                surfaceContainerLowest = if (pureBlack) Color.Black else n.c(4),
                surfaceContainerLow = nv.c(if (pureBlack) 6 else 9),
                surfaceContainer = nv.c(if (pureBlack) 9 else 12),
                surfaceContainerHigh = nv.c(if (pureBlack) 13 else 16),
                surfaceContainerHighest = nv.c(if (pureBlack) 17 else 21),
                primaryFixed = pf.c(88), primaryFixedDim = pf.c(76), onPrimaryFixed = pf.c(12), onPrimaryFixedVariant = pf.c(30),
                secondaryFixed = sf.c(88), secondaryFixedDim = sf.c(78), onSecondaryFixed = sf.c(12), onSecondaryFixedVariant = sf.c(30),
                tertiaryFixed = tf.c(88), tertiaryFixedDim = tf.c(76), onTertiaryFixed = tf.c(12), onTertiaryFixedVariant = tf.c(30),
            )
        }
    }

    /**
     * The "pop" accent for the mini player and key buttons: a saturated, mid-dark jewel tone that stands out on
     * both the light and the dark velvet backgrounds, with near-white content on top.
     */
    fun pop(seed: Int, dark: Boolean): Pair<Color, Color> {
        val p = TonalPalette.fromHueAndChroma(Hct.fromInt(seed).hue, popChroma(seed))
        return if (dark) p.c(44) to p.c(98) else p.c(40) to p.c(99)
    }

    /** The pop palette's chroma: the most colour the accent has, and so the most the artwork glows may have. 0 for black-and-white art. */
    fun popChroma(seed: Int): Double {
        val k = richness(seed)
        return if (k == 0.0) 0.0 else 78.0 * (0.25 + 0.75 * k)
    }

    /**
     * The one tone the artwork glows are drawn at: the pop container's own tone in dark mode, and a pale tint in light
     * mode, so the dark text over them stays readable.
     */
    fun glowTone(dark: Boolean): Int = if (dark) 44 else 80

    /** The accent at the glow's tone, which patches of a glow gone grey lean towards. */
    fun glowAccent(seed: Int, dark: Boolean): Int = TonalPalette.fromHueAndChroma(Hct.fromInt(seed).hue, popChroma(seed)).tone(glowTone(dark))

    /** Picks the best theme seed from artwork, or null when the image has no usable colour. */
    fun seedFrom(art: Bitmap): Int? = runCatching {
        val bitmap = app.bobbee.music.data.readable(art)
        val small = if (bitmap.width > 128 || bitmap.height > 128) bitmap.scale(112, 112, filter = false) else bitmap
        val px = IntArray(small.width * small.height)
        small.getPixels(px, 0, small.width, 0, 0, small.width, small.height)
        val quantized = QuantizerCelebi.quantize(px, 128)
        // Score only returns colourful candidates. Nothing back means the artwork is black and white (or close),
        // so use its dominant grey and let the recipe build a monochrome theme from it.
        Score.score(quantized, desired = 1, fallbackColorArgb = null).firstOrNull()
            ?: quantized.maxByOrNull { it.value }?.key
    }.getOrNull()
}
