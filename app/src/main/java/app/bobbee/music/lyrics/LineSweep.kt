package app.bobbee.music.lyrics

/**
 * How far through its text a line has been sung at any moment, for the karaoke fill: a number of characters of
 * [LyricLine.text], fractional while a letter is part-way through.
 *
 * With word times (enhanced LRC, embedded SYLT), each word fills by its letters from its own time to the next word's,
 * and the last word takes at most [TAIL_MS] (as long as the next line doesn't come first). Without them, the line is
 * guessed to be sung at the song's [SungPace]: each word starts after the syllables before it, and the line ends when
 * its syllables and a held last note are done, or just short of the next line if that comes first. Either way the fill
 * then holds, whole, until the next line: a long instrumental after a line doesn't stretch it.
 */
class LineSweep private constructor(
    /** Times, never decreasing; two equal times make a jump (the gap between two words). */
    private val times: LongArray,
    /** Characters sung at each of [times], never decreasing. */
    private val chars: FloatArray,
    /** From the line's own word times, so [endMs] is when it really ends rather than a guess. */
    val exact: Boolean,
) {
    /** Characters sung at [ms]: none before the line starts, all of them once it's done. */
    fun charsAt(ms: Long): Float {
        if (ms < times[0]) return 0f
        // The last point at or before [ms].
        var lo = 0
        var hi = times.lastIndex
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (times[mid] <= ms) lo = mid else hi = mid - 1
        }
        if (lo == times.lastIndex) return chars[lo]
        val t0 = times[lo]
        val t1 = times[lo + 1]
        return chars[lo] + (chars[lo + 1] - chars[lo]) * ((ms - t0).toFloat() / (t1 - t0))
    }

    /**
     * When the whole line has been sung (for a line without word times, the guess of it): never after the next line
     * starts. From here to the next line the line holds, fully lit, and anything shown in a long gap starts here.
     */
    val endMs: Long get() = times.last()

    companion object {
        /** The longest the last word of a line with word times takes past its letters. */
        const val TAIL_MS = 800L
        /** The shortest a line without word times takes (unless the next line comes sooner). */
        const val MIN_SUNG_MS = 300L
        /**
         * How much of a guessed line its words start over: the rest is its last syllable's, which is held longer than
         * the others.
         */
        const val SAID_SHARE = 0.9f

        /**
         * The sweep for [line], followed by a line at [nextLineMs] (null: it's the last), in a song sung at [pace]
         * (used when the line has no word times). Null for a line with no words.
         */
        fun of(line: LyricLine, nextLineMs: Long?, pace: SungPace = SungPace.USUAL): LineSweep? {
            if (line.text.isBlank()) return null
            return byWords(line, nextLineMs) ?: guess(line, nextLineMs, pace)
        }

        /** From the word times, or null when there are none or they don't fit the line's text (it's guessed instead). */
        private fun byWords(line: LyricLine, nextLineMs: Long?): LineSweep? {
            if (line.words.isEmpty()) return null
            val text = line.text
            val times = ArrayList<Long>(line.words.size * 2 + 2)
            val chars = ArrayList<Float>(line.words.size * 2 + 2)
            var from = 0
            var last = Long.MIN_VALUE
            for ((i, w) in line.words.withIndex()) {
                val word = w.text.trim()
                if (word.isEmpty()) continue
                val at = text.indexOf(word, from)
                if (at < 0 || w.timeMs < last) return null
                val end = line.words.getOrNull(i + 1)?.timeMs ?: minOf(nextLineMs ?: Long.MAX_VALUE, w.timeMs + TAIL_MS)
                if (end < w.timeMs) return null
                // Words before the first timed one (an LRC line can start untimed) fill from the line's time to it.
                if (times.isEmpty() && at > 0 && line.timeMs < w.timeMs) {
                    times += line.timeMs
                    chars += 0f
                }
                times += w.timeMs
                chars += at.toFloat()
                times += end
                chars += (at + word.length).toFloat()
                from = at + word.length
                last = end
            }
            if (times.isEmpty()) return null
            // Anything after the last word (it shouldn't happen) is sung with it.
            if (from < text.length) {
                times += last
                chars += text.length.toFloat()
            }
            return LineSweep(times.toLongArray(), chars.toFloatArray(), exact = true)
        }

        private fun guess(line: LyricLine, nextLineMs: Long?, pace: SungPace): LineSweep {
            val text = line.text
            val units = SungPace.units(text)
            val syllables = IntArray(units.size) { SungPace.syllables(text, units[it]) }
            val total = syllables.sum().coerceAtLeast(1)
            var sung = pace.singMs(total)
            if (nextLineMs != null) {
                val slot = nextLineMs - line.timeMs
                sung = minOf(sung, maxOf(slot - pace.holdMs, minOf(slot, MIN_SUNG_MS)))
            }
            sung = sung.coerceAtLeast(1L)
            val said = sung * SAID_SHARE
            val times = LongArray(units.size + 2)
            val chars = FloatArray(units.size + 2)
            // From the line's start (with nothing lit before its first word), each word at its turn, to the end.
            times[0] = line.timeMs
            chars[0] = 0f
            var done = 0
            for ((i, u) in units.withIndex()) {
                times[i + 1] = line.timeMs + (said * done / total).toLong()
                chars[i + 1] = u.first.toFloat()
                done += syllables[i]
            }
            times[units.size + 1] = line.timeMs + sung
            chars[units.size + 1] = text.length.toFloat()
            return LineSweep(times, chars, exact = false)
        }
    }
}

/**
 * The first moment after [from], up to [until], when [changed] (false at [from], and once true staying true), to the
 * millisecond; null when it doesn't change by then.
 */
fun firstChange(from: Long, until: Long, changed: (Long) -> Boolean): Long? {
    if (until <= from || !changed(until)) return null
    var lo = from
    var hi = until
    while (hi - lo > 1) {
        val mid = lo + (hi - lo) / 2
        if (changed(mid)) hi = mid else lo = mid
    }
    return hi
}
