package app.bobbee.music

import app.bobbee.music.data.ArtSizes
import app.bobbee.music.ui.components.towards
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtSizesTest {
    @Test
    fun `rows, tiles and the player each get the size that fits`() {
        assertEquals(ArtSizes.SMALL, ArtSizes.tierFor(210)) // a 60 dp row at 560 dpi
        assertEquals(ArtSizes.SMALL, ArtSizes.tierFor(281))
        assertEquals(ArtSizes.MEDIUM, ArtSizes.tierFor(413)) // a Speed dial tile
        assertEquals(ArtSizes.MEDIUM, ArtSizes.tierFor(643)) // an album tile
        assertEquals(ArtSizes.LARGE, ArtSizes.tierFor(749)) // the Home carousel
        assertEquals(ArtSizes.LARGE, ArtSizes.tierFor(4000))
    }

    @Test
    fun `looks ahead the way the list is going, nearest first`() {
        assertEquals(listOf(10, 11, 12), towards(5..9, IntRange.EMPTY, 3, 100).toList())
        assertEquals(listOf(11, 12, 13), towards(6..10, 5..9, 3, 100).toList())
        assertEquals(listOf(4, 3, 2), towards(5..9, 6..10, 3, 100).toList())
    }

    @Test
    fun `stops at either end`() {
        assertEquals(listOf(98, 99), towards(90..97, 89..96, 12, 100).toList())
        assertTrue(towards(90..99, 89..98, 12, 100).toList().isEmpty())
        assertEquals(listOf(1, 0), towards(2..9, 3..10, 12, 100).toList())
        assertTrue(towards(0..9, 1..10, 12, 100).toList().isEmpty())
    }
}
