package app.bobbee.music.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RomaniseTest {
    /** Stands in for ICU: marks what it was asked to read. */
    private val fake: (String) -> String = { "[$it]" }
    private fun synced(vararg lines: LyricLine) = Lyrics.Synced(lines.toList(), 0, "test")

    @Test fun `only lines in other scripts need a reading`() {
        assertFalse(Romanise.needs("Hello, world"))
        assertFalse(Romanise.needs("Café déjà vu 123 ♪"))
        assertTrue(Romanise.needs("사랑해"))
        assertTrue(Romanise.needs("Привет"))
        assertTrue(Romanise.needs("你好 world"))
    }

    @Test fun `other scripts get a reading underneath, latin and translated lines are left alone`() {
        val out = Romanise.apply(
            synced(
                LyricLine(0, "사랑해"),
                LyricLine(1000, "I love you"),
                LyricLine(2000, "Я тебя люблю", sub = "I love you"),
                LyricLine(3000, "你好"),
            ),
            fake,
        )
        assertEquals(listOf("[사랑해]", null, "I love you", "[你好]"), out.lines.map { it.sub })
    }

    @Test fun `in a japanese song, lines with kanji are left alone but kana lines are read`() {
        val out = Romanise.apply(synced(LyricLine(0, "ありがとう"), LyricLine(1000, "愛してる"), LyricLine(2000, "東京")), fake)
        assertEquals("[ありがとう]", out.lines[0].sub)
        assertNull(out.lines[1].sub)
        assertNull(out.lines[2].sub)
    }

    @Test fun `each script gets its familiar system, and some are left alone`() {
        assertEquals("Russian-Latin/BGN", Romanise.transliteratorFor("Я тебя люблю"))
        assertEquals("Greek-Latin/BGN", Romanise.transliteratorFor("Σ' αγαπώ"))
        assertEquals("Hangul-Latin", Romanise.transliteratorFor("사랑해 baby"))
        assertEquals("Han-Latin", Romanise.transliteratorFor("我爱你"))
        assertEquals("Any-Latin", Romanise.transliteratorFor("ありがとう"))
        assertNull(Romanise.transliteratorFor("ขอบคุณ"))
        assertNull(Romanise.transliteratorFor("שלום"))
        assertNull(Romanise.transliteratorFor("Hello"))
    }

    @Test fun `title-cased words stay title-cased`() {
        assertEquals("Ya tebya lyublyu", Romanise.keepCase("Я тебя люблю", "YA tebya lyublyu"))
        assertEquals("SHCHI", Romanise.keepCase("ЩИ", "SHCHI"))
        assertEquals("a b", Romanise.keepCase("x", "a b"))
    }

    @Test fun `nothing to read leaves the lyrics as they were`() {
        val all = synced(LyricLine(0, "Hello"), LyricLine(1000, "Again"))
        assertSame(all, Romanise.apply(all, fake))
        val failing = synced(LyricLine(0, "사랑해"))
        assertNull(Romanise.apply(failing) { error("ICU missing") }.lines[0].sub)
    }
}
