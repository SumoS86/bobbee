package app.bobbee.music.ui.screens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.13.0: faded lyric lines skip their layer only where no letters overlap. */
class LyricLineLookTest {
    @Test fun `letters that sit side by side fade without a layer`() {
        assertFalse(lettersOverlap("Are you going to Scarborough Fair?"))
        assertFalse(lettersOverlap("café, naïve")) // accents already part of the letter
        assertFalse(lettersOverlap("שלום עולם")) // Hebrew without points
        assertFalse(lettersOverlap("サクラ 荒城の月"))
        assertFalse(lettersOverlap("Я тебя люблю"))
        assertFalse(lettersOverlap("사랑해"))
    }

    @Test fun `marks over letters and joined scripts keep the layer`() {
        assertTrue(lettersOverlap("café")) // a combining accent
        assertTrue(lettersOverlap("שָׁלוֹם")) // Hebrew with points
        assertTrue(lettersOverlap("مرحبا بالعالم"))
        assertTrue(lettersOverlap("नमस्ते"))
        assertTrue(lettersOverlap("สวัสดี"))
    }
}
