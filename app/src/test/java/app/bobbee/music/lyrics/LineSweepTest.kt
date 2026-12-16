package app.bobbee.music.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The karaoke fill's timing: how far through a line's letters it's sung at each moment. */
class LineSweepTest {
    private fun sweep(lrc: String, line: Int = 0): LineSweep {
        val l = (Lrc.parse(lrc, "t") as Lyrics.Synced).lines
        return LineSweep.of(l[line], l.getOrNull(line + 1)?.timeMs)!!
    }

    @Test fun `with word times each word fills by its letters, from its time to the next word's`() {
        // "We'll go wandering": We'll is 0..5, go 6..8, wandering 9..18.
        val s = sweep("[00:18.89] <00:18.89>We'll <00:19.25>go <00:19.60>wandering\n[00:22.10] <00:22.10>by <00:22.40>moonlight")
        assertEquals(0f, s.charsAt(18_000), 0f)
        assertEquals(0f, s.charsAt(18_890), 0.01f)
        assertEquals(2.5f, s.charsAt(18_890 + 180), 0.01f) // halfway through We'll
        assertEquals(6f, s.charsAt(19_250), 0.01f) // go starts: the space jumps
        assertEquals(7f, s.charsAt(19_425), 0.01f)
        // The last word gets at most 800 ms, though the next line is 2.5 s away.
        assertEquals(9f + 4.5f, s.charsAt(19_600 + 400), 0.01f)
        assertEquals(18f, s.charsAt(20_400), 0.01f)
        assertEquals(18f, s.charsAt(21_000), 0f)
        assertEquals(20_400L, s.endMs)
    }

    @Test fun `the last word ends with the next line when that comes sooner than 800 ms`() {
        val s = sweep("[00:01.00]<00:01.00>one <00:01.50>two\n[00:01.80]three")
        assertEquals(4f + 1.5f, s.charsAt(1_650), 0.01f)
        assertEquals(7f, s.charsAt(1_800), 0f)
    }

    @Test fun `text before the first timed word fills from the line's time to it`() {
        val s = sweep("[00:01.00]Hello <00:02.00>world\n[00:05.00]next")
        assertEquals(3f, s.charsAt(1_500), 0.01f)
        assertEquals(6f, s.charsAt(2_000), 0.01f)
        assertEquals(11f, s.charsAt(2_800), 0.01f)
    }

    private fun lines(lrc: String) = (Lrc.parse(lrc, "t") as Lyrics.Synced).lines

    @Test fun `without word times each word starts after the syllables before it, at the song's pace`() {
        // one, two and three are a syllable each: at 300 ms a syllable plus a 600 ms held last note, the line takes
        // 1.5 s; the words start over the first 0.9 of it (1350 ms), a third each.
        val s = LineSweep.of(LyricLine(10_000, "one two three"), 20_000, SungPace.of(300))!!
        assertEquals(0f, s.charsAt(9_999), 0f)
        assertEquals(0f, s.charsAt(10_000), 0f)
        assertEquals(2f, s.charsAt(10_225), 0.02f) // halfway to two
        assertEquals(4f, s.charsAt(10_450), 0.01f) // two starts
        assertEquals(8f, s.charsAt(10_900), 0.01f) // three starts, and has the held note
        assertEquals(10.5f, s.charsAt(11_200), 0.01f)
        assertEquals(11_500L, s.endMs)
        assertEquals(13f, s.charsAt(11_500), 0f)
        assertEquals(13f, s.charsAt(19_999), 0f)
    }

    @Test fun `a line before a long instrumental ends when it's sung and holds, not at the next line`() {
        // A verse at 375 ms a syllable, then "London Bridge is falling down" and
        // about 4 s of guitar before the next line. The fill ends after its 7 syllables at the song's pace and a held
        // last note, 3.2 s after the line starts; it then stays lit, unmoving, until the next line.
        val song = lines(
            (0 until 6).joinToString("\n") { "[00:${"%02d".format(it * 3)}.00]la la la la la la la la" } +
                "\n[00:18.00]London Bridge is falling down\n[00:25.00]And then the guitar comes back in",
        )
        val pace = SungPace.along(song)[6]
        assertEquals(375L, pace.msPerSyllable)
        val sung = song[6]
        val s = LineSweep.of(sung, song[7].timeMs, pace)!!
        assertEquals(7, SungPace.syllables(sung.text))
        assertEquals(18_000L + 7 * 375 + SungPace.HELD_MS, s.endMs)
        assertTrue(song[7].timeMs - s.endMs > 3_700)
        val whole = sung.text.length.toFloat()
        assertTrue(s.charsAt(s.endMs - 1) < whole)
        for (t in s.endMs until song[7].timeMs step 25) assertEquals(whole, s.charsAt(t), 0f)
    }

    @Test fun `dense lines sung back to back keep pace and fill to just short of the next line`() {
        // Rap at 7 syllables a second: a 14-syllable line every 2 s. It fills up to a syllable (142 ms) short of the
        // next line, at the pace that takes, never stalling or cut off.
        val bar = List(14) { "ra" }.joinToString(" ")
        val song = lines((0 until 8).joinToString("\n") { "[00:${"%02d".format(10 + it * 2)}.00]$bar" })
        val paces = SungPace.along(song)
        for (i in 0 until 7) {
            val pace = paces[i]
            assertEquals(142L, pace.msPerSyllable)
            val s = LineSweep.of(song[i], song[i + 1].timeMs, pace)!!
            assertEquals(song[i + 1].timeMs - pace.holdMs, s.endMs)
            assertTrue(song[i + 1].timeMs - s.endMs <= 150)
            assertEquals(bar.length.toFloat(), s.charsAt(song[i + 1].timeMs - 1), 0f)
            // Just past halfway through the slot, just past halfway through the line.
            val half = s.charsAt(song[i].timeMs + 1_000) / bar.length
            assertTrue("$half", half in 0.5f..0.7f)
        }
    }

    @Test fun `a one-word line takes its syllable and a held note, and never more than the time to the next line`() {
        val pace = SungPace.of(300)
        assertEquals(1_900L, LineSweep.of(LyricLine(1_000, "Yeah"), 6_000, pace)!!.endMs)
        // The next line 200 ms away: there's no room to stop short, so it fills to it.
        assertEquals(1_200L, LineSweep.of(LyricLine(1_000, "Yeah"), 1_200, pace)!!.endMs)
        // The next line 500 ms away: it stops a syllable's hold (300 ms) short, but takes at least 300 ms.
        assertEquals(1_300L, LineSweep.of(LyricLine(1_000, "Yeah"), 1_500, pace)!!.endMs)
        // The last line has no next one: just its own length.
        assertEquals(1_900L, LineSweep.of(LyricLine(1_000, "Yeah"), null, pace)!!.endMs)
    }

    @Test fun `Chinese and Japanese characters are a syllable each, written without spaces`() {
        // 荒城の月: four syllables, 1.8 s at 300 ms with the held note; one starts every 405 ms.
        val s = LineSweep.of(LyricLine(0, "荒城の月"), 5_000, SungPace.of(300))!!
        assertEquals(1f, s.charsAt(405), 0.01f)
        assertEquals(2f, s.charsAt(810), 0.01f)
        assertEquals(3f, s.charsAt(1_215), 0.01f)
        assertEquals(3.5f, s.charsAt(1_507), 0.01f)
        assertEquals(1_800L, s.endMs)
        // Small kana go with the syllable before: しゃりー is two.
        assertEquals(2, SungPace.syllables("しゃりー"))
        val k = LineSweep.of(LyricLine(0, "しゃりー"), 5_000, SungPace.of(300))!!
        assertEquals(2f, k.charsAt(540), 0.01f) // り starts halfway through 0.9 of 1.2 s
        assertEquals(1_200L, k.endMs)
    }

    @Test fun `right-to-left lines are timed in the order they're read`() {
        // Hebrew writes few vowels: about two letters a syllable, so שלום עולם is 2 + 2. The fill counts characters in
        // reading order (the drawing lays them out right to left).
        val s = LineSweep.of(LyricLine(0, "שלום עולם"), 5_000, SungPace.of(300))!!
        assertEquals(5f, s.charsAt(810), 0.01f)
        assertEquals(1_800L, s.endMs)
        assertEquals(9f, s.charsAt(1_800), 0f)
        assertEquals(3, SungPace.syllables("حبيبي"))
    }

    @Test fun `a guessed line never runs into the next one, and holds still once sung`() {
        val words = listOf("Yeah", "one two three four", "London Bridge is falling down", "荒城の月", List(30) { "la" }.joinToString(" "))
        for (ms in listOf(100L, 142L, 250L, 450L)) for (text in words) for (slot in listOf(1L, 50L, 200L, 299L, 300L, 700L, 1_500L, 4_000L, 20_000L)) {
            val s = LineSweep.of(LyricLine(1_000, text), 1_000 + slot, SungPace.of(ms))!!
            assertTrue("$text $slot $ms", s.endMs <= 1_000 + slot)
            var before = 0f
            for (t in 1_000L..1_000 + slot step 7) {
                val c = s.charsAt(t)
                assertTrue("went back at $t", c >= before)
                before = c
            }
            assertEquals(text.length.toFloat(), s.charsAt(s.endMs), 0f)
            assertEquals(text.length.toFloat(), s.charsAt(1_000 + slot), 0f)
        }
    }

    @Test fun `word times that don't fit the line fall back to the guess`() {
        // Out of order. Two syllables at the usual 300 ms and a 600 ms held note: 1.2 s.
        val back = LyricLine(1_000, "one two", listOf(LyricWord(1_500, "one "), LyricWord(1_200, "two")))
        val s = LineSweep.of(back, 3_000)!!
        assertEquals(2_200L, s.endMs)
        // Words that aren't in the text (a translation took the line's place, say). u-no dos: 3 syllables, 1.5 s.
        val other = LyricLine(1_000, "uno dos", listOf(LyricWord(1_000, "one "), LyricWord(1_500, "two")))
        assertEquals(2_500L, LineSweep.of(other, 3_000)!!.endMs)
    }

    @Test fun `embedded SYLT words fill the same way`() {
        // SYLT words keep their spaces; the line text is them joined and trimmed.
        val line = LyricLine(5_000, "By this old grey gate", listOf("By ", "this ", "old ", "grey ", "gate").mapIndexed { i, w -> LyricWord(5_000L + i * 400, w) })
        val s = LineSweep.of(line, 9_000)!!
        assertEquals(3f, s.charsAt(5_400), 0.01f)
        assertEquals(5f, s.charsAt(5_600), 0.01f)
        assertEquals(21f, s.charsAt(6_600 + 800), 0f)
    }

    @Test fun `a line with nothing to sing has no sweep, and nothing goes backwards`() {
        assertNull(LineSweep.of(LyricLine(1_000, "  "), 2_000))
        for (s in listOf(sweep("[00:01.00]<00:01.00>a <00:01.10>b <00:01.10>c\n[00:01.20]d"), sweep("[00:01.00]a b c d e f\n[00:01.01]x"))) {
            var before = 0f
            for (ms in 900L..2_500L) {
                val c = s.charsAt(ms)
                assertTrue("went back at $ms", c >= before)
                before = c
            }
        }
    }

    @Test fun `the next step of the fill is found to the millisecond, and nothing once it's done`() {
        val sw = sweep("[00:10.00]one two\n[00:12.00]next")
        // A step every whole letter: the first change after 10 s is when the first letter is done.
        val step = { t: Long -> sw.charsAt(t).toInt() }
        val at = firstChange(10_000, sw.endMs) { step(it) != step(10_000) }!!
        assertTrue(step(at) != step(10_000))
        assertEquals(step(10_000), step(at - 1))
        // Nothing changes after the line is sung, or when asked about an already-past end.
        assertNull(firstChange(sw.endMs, sw.endMs + 5_000) { step(it) != step(sw.endMs) })
        assertNull(firstChange(sw.endMs + 10, sw.endMs) { true })
    }
}
