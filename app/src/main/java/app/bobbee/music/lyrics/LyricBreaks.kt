package app.bobbee.music.lyrics

/**
 * Where the three dots of an instrumental break show after a sung line, worked out once when the lyrics load, from the
 * text and the timings alone, so the list never gains a row while a song plays.
 *
 * After a line with word times, the dots start when its last word ends, if the next line is [MIN_BREAK_MS] or more
 * after that. After a line without them, they start [MARGIN_MS] after its guessed end (see [LineSweep]), so they don't
 * come in while a singer holds the last note, if that end is [MIN_BREAK_MS] or more before the next line and the dots
 * still get [MIN_DOTS_MS]. When the guessed end is [LONG_BREAK_MS] or more before the next line, it's an instrumental
 * rather than a held note, and they start [LONG_MARGIN_MS] after it instead. Either way they fill until the next line
 * starts.
 *
 * Tuned on JamendoLyrics, on half the songs, with dots shown while someone is still singing counting three times a
 * missing one. On the other half, 13% of the dot rows came in before the singing had stopped (2.5 s early at the
 * median; nearly all long held notes and slow chants), and 62% of the breaks of 4 s or more got dots. The shorter wait
 * in long breaks was then set by time: dots that come in while someone sings counting three times the time a line stays
 * lit with nobody singing. Before a long break the singing runs on past the guessed end by at most 1.7 s in three lines
 * out of four (one in nine runs on past 3 s), where before a shorter one it's 3.8 s, so the dots can wait less there.
 * On the other half that left the dots that came in too early as they were (7, for 38 s in all rather than 37) and took
 * a fifth off the time lines stayed lit with nobody singing (273 s rather than 332). On LRCLIB lyrics that don't mark
 * their breaks, checked against lyrics for the same songs that do (their blank lines show when the voice stops: 52
 * breaks in 6 songs), it took a quarter off that time (138 s rather than 182) with no more dots coming in
 * early.
 *
 * A blank line already marks a break, with dots of its own, so a line just before one gets none; nor does the last
 * line. A blank last line is only where the lyrics end, often at the very end of the song, so it shows no dots of its
 * own, and the line before it gets them as before any other line.
 */
object LyricBreaks {
    /** The shortest break, from the end of a line's singing to the next line, that gets dots. */
    const val MIN_BREAK_MS = 4_000L
    /** How long after a guessed end the dots wait, in case the singer is still holding the last note. */
    const val MARGIN_MS = 4_750L
    /** The shortest time dots after a guessed end are shown for. */
    const val MIN_DOTS_MS = 1_000L
    /** A guessed end this long or more before the next line starts a long break: an instrumental, not a held note. */
    const val LONG_BREAK_MS = 10_000L
    /** How long after a guessed end the dots of a long break wait. */
    const val LONG_MARGIN_MS = 3_000L

    /** A break the lyrics mark themselves (an intro, or a blank line) shows the dots when it's longer than this. */
    const val MARKED_MS = 4_000L

    /** For each of [lines], when the dots in the break after it start, or -1 when there are none; [paces] as from [SungPace.along]. */
    fun of(lines: List<LyricLine>, paces: List<SungPace>): LongArray = LongArray(lines.size) { after(lines, paces, it) }

    /** Whether [lines] start with a long intro, which shows the dots before the first line. */
    fun intro(lines: List<LyricLine>): Boolean = (lines.firstOrNull()?.timeMs ?: 0L) > MARKED_MS

    /** Whether line [i] is a blank line marking a long break, shown as the dots in its place. */
    fun marked(lines: List<LyricLine>, i: Int): Boolean {
        val next = lines.getOrNull(i + 1) ?: return false
        return lines[i].text.isBlank() && next.timeMs - lines[i].timeMs > MARKED_MS
    }

    /**
     * The lyrics list's rows: each line, as its index, followed by the dots of the break after it, as -1 - its index,
     * when [breaks] (from [of]) has them.
     */
    fun rows(breaks: LongArray): IntArray {
        val out = ArrayList<Int>(breaks.size + 8)
        breaks.forEachIndexed { i, dots ->
            out += i
            if (dots >= 0) out += -1 - i
        }
        return out.toIntArray()
    }

    private fun after(lines: List<LyricLine>, paces: List<SungPace>, i: Int): Long {
        val line = lines[i]
        val next = lines.getOrNull(i + 1) ?: return -1
        if (line.text.isBlank()) return -1
        // A blank line before another line marks a break and shows its own dots (if long enough). A blank last line
        // only ends the lyrics, so the break before it gets them here.
        if (next.text.isBlank() && i + 2 < lines.size) return -1
        val sweep = LineSweep.of(line, next.timeMs, paces.getOrNull(i) ?: SungPace.USUAL) ?: return -1
        val end = sweep.endMs
        val gap = next.timeMs - end
        if (gap < MIN_BREAK_MS) return -1
        if (sweep.exact) return end
        val start = end + if (gap >= LONG_BREAK_MS) LONG_MARGIN_MS else MARGIN_MS
        return if (next.timeMs - start >= MIN_DOTS_MS) start else -1
    }
}
