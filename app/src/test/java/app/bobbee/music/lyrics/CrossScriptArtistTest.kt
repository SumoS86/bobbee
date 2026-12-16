package app.bobbee.music.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 0.13.0: the same artist written in another script counts as the same artist, for exactly the same title only. */
class CrossScriptArtistTest {
    /** [Romanise.latin] as on the phone, with ICU4J standing in for Android's copy of ICU. */
    private val romanise: (String) -> String = { t ->
        Romanise.transliteratorFor(t)?.let { com.ibm.icu.text.Transliterator.getInstance(it).transliterate(t) } ?: t
    }

    private fun rec(id: Long, title: String, artist: String, sec: Double, synced: Boolean = true) =
        LyricsRecord(id, title, artist, "a", sec, false, "words", if (synced) "[00:01.00]words" else null)

    private fun pick(q: LyricsQuery, vararg r: LyricsRecord) = LrclibMatch.pick(q, r.toList(), romanise = romanise)

    @Test fun `names read alike across scripts`() {
        assertEquals(LrclibMatch.readingKey("RENTARO･TAKI", romanise), LrclibMatch.readingKey("レンタロー・タキ", romanise))
        assertEquals(LrclibMatch.readingKey("John Lannon", romanise), LrclibMatch.readingKey("ジョン・ラノン", romanise))
        assertEquals(LrclibMatch.readingKey("LILIUOKALANI", romanise), LrclibMatch.readingKey("リリウオカラニ", romanise))
        assertNotEquals(LrclibMatch.readingKey("RENTARO･TAKI", romanise), LrclibMatch.readingKey("ヨナカ", romanise))
    }

    @Test fun `the same artist in katakana matches, with exactly the same title`() {
        // The artist's name in capitals with a half-width dot on the file, in katakana on LRCLIB.
        val kojo = rec(90000001, "荒城の月", "レンタロー・タキ", 231.0)
        assertEquals(90000001L, pick(LyricsQuery("荒城の月", "RENTARO･TAKI", "荒城の月", 231), kojo)?.record?.id)
        assertEquals(1L, pick(LyricsQuery("Greensleeves", "John Lannon", null, 183), rec(1, "Greensleeves", "ジョン・ラノン", 183.5))?.record?.id)
        // And the other way round: the file in katakana, LRCLIB in Latin letters.
        assertEquals(2L, pick(LyricsQuery("荒城の月", "レンタロー・タキ", null, 231), rec(2, "荒城の月", "rentaro･taki", 230.0))?.record?.id)
    }

    @Test fun `a different artist with the same title in another script doesn't match`() {
        assertNull(pick(LyricsQuery("荒城の月", "RENTARO･TAKI", null, 231), rec(1, "荒城の月", "ヨナカ", 231.0)))
        // Names in kanji aren't read, so the same artist written that way isn't found either.
        assertNull(pick(LyricsQuery("Hana", "Rentaro Taki", null, 255), rec(1, "Hana", "滝廉太郎", 255.0)))
    }

    @Test fun `only for exactly the same title, and the lengths still count`() {
        // A title that's only near doesn't take the cross-script reading.
        assertNull(pick(LyricsQuery("荒城の月 リミックス", "RENTARO･TAKI", null, 231), rec(1, "荒城の月", "レンタロー・タキ", 231.0)))
        // Timed lyrics more than 4 s out don't match, as for any artist.
        assertNull(pick(LyricsQuery("荒城の月", "RENTARO･TAKI", null, 236), rec(1, "荒城の月", "レンタロー・タキ", 231.0).copy(plain = null)))
    }

    @Test fun `names in the same script are compared as before`() {
        // "Jon Ranon" isn't John Lannon in Latin letters: the folding is only for a name read from another script.
        assertNull(pick(LyricsQuery("Greensleeves", "John Lannon", null, 183), rec(1, "Greensleeves", "Jon Ranon", 183.0)))
    }
}
