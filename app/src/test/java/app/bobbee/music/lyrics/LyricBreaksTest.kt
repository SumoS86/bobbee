package app.bobbee.music.lyrics

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the dots of an instrumental break show, worked out once from the lyrics. */
class LyricBreaksTest {
    private fun la(at: Long, n: Int = 8) = LyricLine(at, List(n) { "la" }.joinToString(" "))
    private val sung = "London Bridge is falling down"

    /** A verse at 375 ms a syllable, then "London Bridge is falling down" at 18 s (its guessed end 3.225 s later), then [after]. */
    private fun song(gapAfterEndMs: Long): List<LyricLine> {
        val end = 18_000L + 7 * 375 + SungPace.HELD_MS
        return (0 until 6).map { la(it * 3_000L) } + LyricLine(18_000, sung) + LyricLine(end + gapAfterEndMs, "And then the guitar comes back in")
    }
    private fun breaks(lines: List<LyricLine>) = LyricBreaks.of(lines, SungPace.along(lines))
    /** Every dots row the lyrics page shows: the intro, blank lines marking a break, and breaks after a sung line. */
    private fun dotsRows(lines: List<LyricLine>) =
        (if (LyricBreaks.intro(lines)) 1 else 0) + lines.indices.count { LyricBreaks.marked(lines, it) } + breaks(lines).count { it >= 0 }

    @Test fun `a long break after a line gets dots, starting a margin after the line is guessed to end`() {
        val lines = song(6_000)
        assertEquals(375L, SungPace.along(lines)[6].msPerSyllable)
        val b = breaks(lines)
        // Guessed to end 3.225 s in; the dots wait 4.75 s more in case the last note is held, then fill for 1.25 s.
        assertEquals(18_000L + 3_225 + LyricBreaks.MARGIN_MS, b[6])
        assertEquals(1, b.count { it >= 0 })
    }

    @Test fun `a short break gets no dots`() {
        assertTrue(breaks(song(3_000)).all { it < 0 })
        // Long enough from the guessed end, but the dots would show for less than a second after the margin.
        assertTrue(breaks(song(5_500)).all { it < 0 })
    }

    @Test fun `dense lines sung back to back get no dots`() {
        val bar = List(14) { "ra" }.joinToString(" ")
        val lines = (0 until 8).map { LyricLine(1_000 + it * 2_000L, bar) }
        assertTrue(breaks(lines).all { it < 0 })
        assertEquals(0, dotsRows(lines))
    }

    @Test fun `a break the lyrics already mark with a blank line gets one row of dots, not two`() {
        val lines = (0 until 6).map { la(it * 3_000L) } + LyricLine(18_000, sung) + LyricLine(21_500, "") + LyricLine(32_000, "Back again")
        // The line before the blank one gets none; the blank one shows its own.
        assertTrue(breaks(lines).all { it < 0 })
        assertTrue(LyricBreaks.marked(lines, 7))
        assertEquals(1, dotsRows(lines))
    }

    @Test fun `the last line gets no dots, and a long intro keeps its own`() {
        val lines = listOf(LyricLine(9_000, "Hello there"), la(12_000), la(15_000), la(18_000), LyricLine(21_000, sung))
        assertEquals(-1L, breaks(lines).last())
        assertTrue(LyricBreaks.intro(lines))
        assertEquals(1, dotsRows(lines))
        assertFalse(LyricBreaks.intro(lines.drop(1).map { it.copy(timeMs = it.timeMs - 9_000) }))
    }

    @Test fun `with word times the dots start when the last word ends, with no margin`() {
        // The last word ends at 2.6 s (a closing time tag): the next line 4.5 s later gets dots from 2.6 s.
        val timed = LyricLine(1_000, "one two", listOf(LyricWord(1_000, "one "), LyricWord(1_800, "two"), LyricWord(2_600, "")))
        val lines = listOf(timed, LyricLine(7_100, "three"))
        assertEquals(2_600L, LyricBreaks.of(lines, SungPace.along(lines))[0])
        // 3.5 s later: none.
        val near = listOf(timed, LyricLine(6_100, "three"))
        assertEquals(-1L, LyricBreaks.of(near, SungPace.along(near))[0])
    }

    /** A song from LRCLIB as each line's start and syllables, the words left out ("la" for each); 0 is a blank line. */
    private fun real(a: LongArray) = List(a.size / 2) { LyricLine(a[2 * it], List(a[2 * it + 1].toInt()) { "la" }.joinToString(" ")) }

    @Test fun `in a long instrumental after a line, the dots come in sooner than in a short break`() {
        // A real song's timings, which mark none of its breaks with a blank line. Its lines are slow (450 ms
        // a syllable, the slowest pace), so line 11 (11 syllables) is guessed to end 5.55 s in, and the next line is
        // 17.84 s after it starts: the dots wait 3 s, not 4.75 s, the time the band plays on with the line lit and
        // nothing moving. (A version of the song that marks its breaks has the voice stop 8.12 s in: still before them.)
        val lines = real(SLOW_SONG)
        val paces = SungPace.along(lines)
        val b = LyricBreaks.of(lines, paces)
        assertEquals(450L, paces[11].msPerSyllable)
        assertEquals(123_360L + 5_550 + LyricBreaks.LONG_MARGIN_MS, b[11])
        assertEquals(221_490L + 4_800 + LyricBreaks.LONG_MARGIN_MS, b[28])
        // Line 34 is guessed to end 9.68 s before the next line, just short of a long break: the dots wait 4.75 s.
        assertEquals(273_130L + 5_550 + LyricBreaks.MARGIN_MS, b[34])
        // Line 23 is guessed to end 5.3 s before the next line: as likely a held note as a break, so the dots still wait
        // 4.75 s, which leaves them too little time to show.
        assertEquals(-1L, b[23])
        // A short break keeps the longer wait: the one in the song above.
        assertEquals(18_000L + 3_225 + LyricBreaks.MARGIN_MS, breaks(song(6_000))[6])
    }

    @Test fun `the dots in a long instrumental still wait until the voice has stopped`() {
        // A second real song, which marks no breaks either. Another LRCLIB version of the song that does
        // has a blank line 3.13 s after line 36 starts, where the voice stops; the next line
        // comes 28.26 s after it. The dots now come in 2.53 s after the voice stops, not 4.28 s.
        val lines = real(QUICK_SONG)
        val paces = SungPace.along(lines)
        val end = LineSweep.of(lines[36], lines[37].timeMs, paces[36])!!.endMs
        val dots = LyricBreaks.of(lines, paces)[36]
        assertEquals(end + LyricBreaks.LONG_MARGIN_MS, dots)
        assertEquals(153_060L + 5_664, dots)
        assertTrue(dots > 153_060L + 3_130)
    }

    @Test fun `the line before a blank line that only ends the lyrics gets dots`() {
        // The slow song ends with a blank line at 5:42.82, the end of the song, 46.6 s after its last line: the band
        // plays it out. That blank line shows no dots of its own, so the line before it gets them, not 43 s lit.
        val lines = real(SLOW_SONG)
        assertTrue(lines.last().text.isBlank())
        assertFalse(LyricBreaks.marked(lines, lines.lastIndex))
        val b = LyricBreaks.of(lines, SungPace.along(lines))
        assertEquals(296_210L + 3_240 + LyricBreaks.LONG_MARGIN_MS, b[38])
        assertEquals(-1L, b.last())
        // A blank line soon after the last line (the singing ends with the song) leaves it without dots.
        val soon = (0 until 6).map { la(it * 3_000L) } + LyricLine(18_000, sung) + LyricLine(22_200, "")
        assertTrue(breaks(soon).all { it < 0 })
        // A short blank line between two lines, which isn't a marked break, still leaves the line before it without.
        val short = (0 until 6).map { la(it * 3_000L) } + LyricLine(18_000, sung) + LyricLine(30_000, "") + LyricLine(33_000, "Back again")
        assertFalse(LyricBreaks.marked(short, 7))
        assertTrue(breaks(short).all { it < 0 })
    }

    @Test fun `the rows are each line followed by its break's dots`() {
        assertArrayEquals(intArrayOf(0, 1, -2, 2, 3, -4), LyricBreaks.rows(longArrayOf(-1, 5_000, -1, 9_000)))
        assertArrayEquals(intArrayOf(), LyricBreaks.rows(longArrayOf()))
    }

    private companion object {
        val SLOW_SONG = longArrayOf(
            67260, 6, 72420, 8, 78010, 6, 82640, 8, 88250, 6, 93970, 9, 99050, 3, 101560, 12, 108020, 9, 112980, 11,
            118310, 9, 123360, 11, 141200, 6, 145960, 9, 151720, 6, 156680, 10, 162130, 6, 167590, 9, 172770, 7,
            177190, 5, 181210, 9, 186220, 11, 191790, 9, 196600, 8, 206120, 8, 213710, 8, 216450, 9, 219040, 7,
            221490, 12, 247060, 10, 252430, 11, 257870, 9, 262640, 10, 268450, 9, 273130, 11, 288360, 4, 291260, 3,
            293570, 6, 296210, 6, 342820, 0,
        )
        val QUICK_SONG = longArrayOf(
            18840, 1, 34630, 11, 38570, 10, 42090, 9, 45400, 7, 48620, 14, 52320, 13, 56520, 14, 59800, 16, 64290, 3,
            65860, 4, 67560, 3, 69040, 3, 70910, 10, 74480, 10, 77510, 10, 82520, 6, 85050, 10, 88440, 10, 92010, 10,
            96650, 6, 105690, 15, 109430, 12, 113260, 14, 116660, 14, 120900, 4, 122620, 4, 124570, 3, 126070, 3,
            127260, 10, 131060, 10, 134500, 10, 139080, 6, 141440, 10, 144710, 10, 148380, 10, 153060, 6, 181320, 2,
            183510, 6, 186960, 8, 190020, 9, 193080, 7, 195920, 6, 199770, 8, 202880, 9, 205690, 5, 207980, 10,
            211600, 10, 215230, 10, 219310, 6, 221410, 10, 224980, 10, 228210, 10, 233060, 6, 234660, 10, 238350, 10,
            242050, 10, 246190, 6, 255020, 4, 258230, 4, 263630, 0,
        )
    }
}
