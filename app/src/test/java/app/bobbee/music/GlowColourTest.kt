package app.bobbee.music

import app.bobbee.music.ui.components.GlowColour
import com.materialkolor.hct.Hct
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** The artwork glows' colour clean-up: one tone, no more colour than the accent, grey leaning to the accent. */
class GlowColourTest {
    // Red, green, blue, white, black, mid grey, olive (red and green mixed), a pale pink, and a see-through orange.
    private val sample = intArrayOf(
        0xffff0000.toInt(), 0xff00ff00.toInt(), 0xff0000ff.toInt(), 0xffffffff.toInt(), 0xff000000.toInt(),
        0xff808080.toInt(), 0xff808000.toInt(), 0xffffd0dc.toInt(), 0x80ff8800.toInt(),
    )

    @Test fun lockedPixelsSitAtTheToneWithTheirChromaCapped() {
        for (tone in listOf(44.0, 80.0)) for (cap in listOf(0.0, 19.5, 49.0, 78.0)) {
            val px = sample.copyOf()
            GlowColour.lock(px, tone, cap)
            px.forEachIndexed { i, c ->
                val h = Hct.fromInt(c or 0xff000000.toInt())
                assertTrue("pixel $i at tone ${h.tone}, wanted $tone", abs(h.tone - tone) <= 1.0)
                // Rounding to 8-bit colour nudges chroma a little, and in HCT even a true grey reads as 1 to 2.
                assertTrue("pixel $i chroma ${h.chroma} over the cap $cap", h.chroma <= cap + 2.5)
                assertEquals("alpha of pixel $i", sample[i] ushr 24, c ushr 24)
            }
        }
    }

    @Test fun transparentPixelsAreLeftAlone() {
        val px = intArrayOf(0x00ff0000, 0x00000000)
        GlowColour.lock(px, 44.0, 78.0)
        GlowColour.relock(px, 44.0, 78.0, 0xffaa3366.toInt())
        assertEquals(listOf(0x00ff0000, 0x00000000), px.toList())
    }

    @Test fun greyLeansAllTheWayToTheAccentAndColourKeepsItsHue() {
        val accent = Hct.from(20.0, 60.0, 44.0).toInt()
        val blue = Hct.from(260.0, 50.0, 30.0).toInt()
        val px = intArrayOf(0x80808080.toInt(), blue)
        GlowColour.relock(px, 44.0, 78.0, accent)
        // Grey (HCT reads it as a chroma of 1 or 2, not quite 0): it becomes all but the accent, keeping its own alpha.
        assertEquals(0x80, px[0] ushr 24)
        for (shift in listOf(16, 8, 0)) {
            val got = (px[0] shr shift) and 0xff
            val want = (accent shr shift) and 0xff
            assertTrue("channel $shift: $got, accent $want", abs(got - want) <= 12)
        }
        // Colourful enough (over half the accent's chroma): just moved to the tone, its hue kept.
        val h = Hct.fromInt(px[1])
        assertTrue("tone ${h.tone}", abs(h.tone - 44.0) <= 1.0)
        assertTrue("hue ${h.hue}", abs(h.hue - 260.0) <= 3.0)
    }

    @Test fun blackAndWhiteArtStaysGrey() {
        val px = intArrayOf(0xff303030.toInt())
        GlowColour.relock(px, 80.0, 0.0, 0xffaa3366.toInt())
        val h = Hct.fromInt(px[0])
        assertTrue("tone ${h.tone}", abs(h.tone - 80.0) <= 1.0)
        assertTrue("chroma ${h.chroma}", h.chroma <= 2.5)
    }
}
