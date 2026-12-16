package app.bobbee.music.ui

import androidx.compose.material3.ColorScheme
import app.bobbee.music.ui.theme.Schemes
import com.materialkolor.hct.Hct
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Colourless seeds share one scheme ([Schemes.shared]), which must be the very same colours as their own would be. */
class SchemesTest {
    /** Every colour in the scheme, by name. */
    private fun tokens(s: ColorScheme): Map<String, Long> =
        ColorScheme::class.java.methods.filter { it.name.startsWith("get") && it.returnType == Long::class.javaPrimitiveType && it.parameterCount == 0 }
            .associate { it.name to (it.invoke(s) as Long) }

    private fun assertSameAsShared(seed: Int) {
        val shared = Schemes.shared(seed)
        for (dark in listOf(false, true)) {
            for (black in listOf(false, true)) {
                assertEquals("%08x dark=$dark black=$black".format(seed), tokens(Schemes.build(seed, dark, black)), tokens(Schemes.build(shared, dark, black)))
            }
            assertEquals("%08x pop dark=$dark".format(seed), Schemes.pop(seed, dark), Schemes.pop(shared, dark))
        }
    }

    @Test fun everyTokenIsCompared() = assertTrue(tokens(Schemes.build(0xFFC8922A.toInt(), true, false)).size >= 40)

    @Test fun everyGreySharesOneSchemeToTheBit() {
        val shared = Schemes.shared(0xFF000000.toInt())
        for (v in 0..255) {
            val grey = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
            assertEquals(shared, Schemes.shared(grey))
            assertSameAsShared(grey)
        }
    }

    @Test fun nearlyGreySeedsAreTheSameOrLeftAlone() {
        // Faint tints either side of where a seed starts to count as colourful.
        var colourless = 0
        for (v in intArrayOf(8, 40, 90, 128, 180, 230)) for (d in 0..12) for (shape in 0..5) {
            val c = intArrayOf(v, v, v)
            c[shape % 3] = (v + d).coerceAtMost(255)
            if (shape > 2) c[(shape + 1) % 3] = (v - d / 2).coerceAtLeast(0)
            val seed = (0xFF shl 24) or (c[0] shl 16) or (c[1] shl 8) or c[2]
            if (Schemes.shared(seed) != seed) colourless++
            assertSameAsShared(seed)
        }
        assertTrue("some of these are colourless", colourless > 20)
    }

    @Test fun colourfulSeedsKeepTheirOwn() {
        for (seed in intArrayOf(0xFFB02020.toInt(), 0xFFC8922A.toInt(), 0xFF203060.toInt(), 0xFF6A5A48.toInt())) {
            assertTrue(Hct.fromInt(seed).chroma >= 6.0)
            assertEquals(seed, Schemes.shared(seed))
        }
        assertNotEquals(Schemes.pop(0xFFB02020.toInt(), true), Schemes.pop(0xFF203060.toInt(), true))
    }
}
