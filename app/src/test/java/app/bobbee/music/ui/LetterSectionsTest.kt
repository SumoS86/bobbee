package app.bobbee.music.ui

import app.bobbee.music.ui.components.ScrollSection
import app.bobbee.music.ui.components.letterOf
import app.bobbee.music.ui.components.letterSections
import org.junit.Assert.assertEquals
import org.junit.Test

class LetterSectionsTest {
    @Test fun `letters, accents, digits and other scripts`() {
        assertEquals("A", letterOf("apple"))
        assertEquals("Z", letterOf("  zebra"))
        assertEquals("E", letterOf("Éclair"))
        assertEquals("O", letterOf("Ölfus"))
        assertEquals("#", letterOf("123 go"))
        assertEquals("#", letterOf("(intro)"))
        assertEquals("•", letterOf("荒城の月"))
        assertEquals("•", letterOf("Калинка"))
        assertEquals("#", letterOf(""))
    }

    @Test fun `sections start where each letter does`() {
        val titles = listOf("1999", "Apple", "apricot", "Éclair", "Echo", "Zebra", "荒城の月")
        assertEquals(
            listOf(ScrollSection("#", 0), ScrollSection("A", 1), ScrollSection("E", 3), ScrollSection("Z", 5), ScrollSection("•", 6)),
            letterSections(titles) { it },
        )
    }
}
