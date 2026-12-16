package app.bobbee.music.lyrics

import java.text.Normalizer

/**
 * How fast a song is sung, learned from its own lines, for filling lines that have only a start time (most LRCLIB
 * lyrics): a line takes its syllables at this pace and then holds its last note [HELD_MS], but never runs into the next
 * line (it stops [holdMs] short of it).
 *
 * Each line's pace is a low quantile ([QUANTILE]) of the own paces (the time to the next line over the line's
 * syllables) of the [NEAR] lines nearest it, the nearer counting more: lines sung right up to the next one set it, and
 * lines with a gap after them, which only look slow, don't; and a song can rap its verses and sing its chorus, a rap
 * verse setting the pace of only the line next to it.
 *
 * Tuned on JamendoLyrics (79 songs in English, German, Spanish and French, with every word's time), half the songs to
 * tune and the other half to check, with a fill ending late counting 2.5 times one ending early: a fill still moving
 * after the voice has stopped looks broken, one that finishes a moment early and waits doesn't.
 */
class SungPace private constructor(
    /** Milliseconds a syllable takes. */
    val msPerSyllable: Long,
) {
    /** How long a line of [syllables] takes to sing, last note held, with nothing after it in the way. */
    fun singMs(syllables: Int): Long = syllables * msPerSyllable + HELD_MS

    /** How far short of the next line a line that would run into it stops: about a syllable. */
    val holdMs: Long get() = msPerSyllable.coerceAtMost(MAX_HOLD_MS)

    override fun equals(other: Any?) = other is SungPace && other.msPerSyllable == msPerSyllable
    override fun hashCode() = msPerSyllable.hashCode()
    override fun toString() = "SungPace($msPerSyllable ms a syllable)"

    companion object {
        /** How long the last note of a line is held past its syllables. */
        const val HELD_MS = 600L
        /** The fastest pace there is: 10 syllables a second (fast rap is 6 to 8). */
        const val FASTEST_MS = 100L
        /** The slowest: about 2.2 syllables a second. */
        const val SLOWEST_MS = 450L
        /** The most a line stops short of the next one. */
        const val MAX_HOLD_MS = 300L
        /** For a song with too few lines to learn from. */
        const val USUAL_MS = 300L
        /** Which of the nearby lines' paces is a line's pace, fastest first. */
        const val QUANTILE = 0.2f
        /** How many lines nearby a line's pace is learned from. */
        const val NEAR = 15
        /** How fast a line counts for less with distance: a line this many lines away counts half. */
        const val HALF_WEIGHT_LINES = 2f
        /** Lines shorter than this many syllables don't say how fast the song is. */
        const val MIN_SYLLABLES = 3

        val USUAL = SungPace(USUAL_MS)

        /** A pace of [ms] a syllable, kept between [FASTEST_MS] and [SLOWEST_MS]. */
        fun of(ms: Long) = SungPace(ms.coerceIn(FASTEST_MS, SLOWEST_MS))

        /** The pace each of [lines] (in time order) is sung at. */
        fun along(lines: List<LyricLine>): List<SungPace> {
            // Each line's own pace, from the time to the next line: (line, ms a syllable).
            val own = ArrayList<Pair<Int, Float>>()
            for (i in 0 until lines.lastIndex) {
                val n = syllables(lines[i].text)
                // A line shown at the same time as the next (an original, its romanisation and its translation, say)
                // has no time of its own to say how fast it's sung.
                val slot = lines[i + 1].timeMs - lines[i].timeMs
                if (n >= MIN_SYLLABLES && slot > 0) own += i to slot.toFloat() / n
            }
            if (own.size < 3) return List(lines.size) { USUAL }
            // The nearest lines' paces, each weighing less the further away it is. [own] is in line order, so they're
            // the ones either side of the line, taken outwards (of two as near, the faster first): a few steps a line,
            // where sorting every line's pace for each line took most of a frame for a long song.
            val near = ArrayList<Pair<Float, Float>>(NEAR)
            var after = 0
            return List(lines.size) { i ->
                while (after < own.size && own[after].first < i) after++
                var l = after - 1
                var r = after
                near.clear()
                while (near.size < NEAR && (l >= 0 || r < own.size)) {
                    val dl = if (l >= 0) i - own[l].first else Int.MAX_VALUE
                    val dr = if (r < own.size) own[r].first - i else Int.MAX_VALUE
                    val left = dl < dr || (dl == dr && own[l].second <= own[r].second)
                    val d = if (left) dl else dr
                    val ms = if (left) own[l--].second else own[r++].second
                    near += ms to 1f / (1f + d / HALF_WEIGHT_LINES)
                }
                // Fastest first.
                near.sortBy { it.first }
                val total = near.sumOf { it.second.toDouble() }
                var sum = 0.0
                val at = near.firstOrNull { sum += it.second; sum >= QUANTILE * total } ?: near.last()
                of(at.first.toLong())
            }
        }

        /** How many syllables [text] takes to sing. */
        fun syllables(text: String): Int = units(text).sumOf { syllables(text, it) }

        /**
         * Where each sung piece of [text] starts and ends: its words, and each Chinese, Japanese or Korean character
         * on its own (they're written without spaces, a syllable each).
         */
        internal fun units(text: String): List<IntRange> {
            val out = ArrayList<IntRange>()
            var from = -1
            var i = 0
            while (i < text.length) {
                val cp = text.codePointAt(i)
                val next = i + Character.charCount(cp)
                when {
                    Character.isWhitespace(cp) -> {
                        if (from >= 0) out += from until i
                        from = -1
                    }
                    isSyllabic(cp) && !isSmallKana(cp) -> {
                        if (from >= 0) out += from until i
                        from = i
                    }
                    from < 0 -> from = i
                }
                // A syllabic character ends its piece, unless a small kana or a long mark follows, which goes with it.
                if (isSyllabic(cp) && next < text.length) {
                    val after = text.codePointAt(next)
                    if (!isSmallKana(after)) {
                        out += from until next
                        from = -1
                    }
                }
                i = next
            }
            if (from >= 0) out += from until text.length
            return out
        }

        /** The syllables in [range] of [text], one of its [units]. */
        internal fun syllables(text: String, range: IntRange): Int {
            val word = Normalizer.normalize(text.substring(range.first, range.last + 1).lowercase(), Normalizer.Form.NFC)
            var n = 0
            var abjad = 0
            val latin = StringBuilder()
            var i = 0
            while (i < word.length) {
                val cp = word.codePointAt(i)
                val next = i + Character.charCount(cp)
                val script = runCatching { Character.UnicodeScript.of(cp) }.getOrNull()
                when {
                    isSyllabic(cp) -> if (!isSmallKana(cp)) n++
                    Character.isDigit(cp) -> n++
                    !Character.isLetter(cp) -> if (cp != '\''.code && cp != 0x2019 && cp != 0x02BC) latin.append(' ')
                    script == Character.UnicodeScript.LATIN || script == Character.UnicodeScript.GREEK ||
                        script == Character.UnicodeScript.CYRILLIC -> latin.appendCodePoint(cp)
                    script in ABUGIDAS -> {
                        // A consonant with its own vowel, unless a virama takes the vowel away.
                        if (Character.getType(cp) == Character.OTHER_LETTER.toInt() &&
                            (next >= word.length || word.codePointAt(next) !in VIRAMAS)) n++
                    }
                    script in SYLLABARIES -> n++
                    // Hebrew, Arabic and the like (vowels mostly unwritten), and any other script: about two letters a
                    // syllable.
                    else -> abjad++
                }
                i = next
            }
            n += (abjad + 1) / 2
            for (part in latin.split(' ')) {
                if (part.isEmpty()) continue
                var groups = 0
                var vowel = false
                for (c in part) {
                    val v = c in VOWELS
                    if (v && !vowel) groups++
                    vowel = v
                }
                // A silent final e: "time", "someone", "monde".
                if (groups > 1 && part.endsWith('e') && !part.endsWith("le") && !part.endsWith("ee") &&
                    !part.endsWith("ye") && !part.endsWith("ie")) groups--
                n += maxOf(1, groups)
            }
            return n
        }

        private const val VOWELS = "aeiouyàáâãäåæèéêëìíîïòóôõöøùúûüýÿœāăąēĕėęěīĭįıōŏőūŭůűųȳ" +
            "αεηιουωάέήίόύώϊϋΐΰ" + "аеёиоуыэюяіїєў"

        /** Chinese, Japanese and Korean: a syllable a character. */
        private fun isSyllabic(cp: Int) = cp in 0x3040..0x30FF || cp in 0x31F0..0x31FF || cp in 0x3400..0x4DBF ||
            cp in 0x4E00..0x9FFF || cp in 0xF900..0xFAFF || cp in 0x20000..0x2FFFF || cp in 0xAC00..0xD7AF

        /** Small kana and the long-vowel mark, which belong to the syllable before. */
        private fun isSmallKana(cp: Int) = cp in SMALL_KANA

        private val SMALL_KANA = "ぁぃぅぇぉっゃゅょゎゕゖァィゥェォッャュョヮヵヶㇰㇱㇲㇳㇴㇵㇶㇷㇸㇹㇺㇻㇼㇽㇾㇿー".codePoints().toArray().toSet()

        private val VIRAMAS = setOf(0x094D, 0x09CD, 0x0A4D, 0x0ACD, 0x0B4D, 0x0BCD, 0x0C4D, 0x0CCD, 0x0D4D, 0x0DCA, 0x0E3A, 0x1039, 0x17D2)

        private val ABUGIDAS = setOf(
            Character.UnicodeScript.DEVANAGARI, Character.UnicodeScript.BENGALI, Character.UnicodeScript.GURMUKHI,
            Character.UnicodeScript.GUJARATI, Character.UnicodeScript.ORIYA, Character.UnicodeScript.TAMIL,
            Character.UnicodeScript.TELUGU, Character.UnicodeScript.KANNADA, Character.UnicodeScript.MALAYALAM,
            Character.UnicodeScript.SINHALA, Character.UnicodeScript.THAI, Character.UnicodeScript.LAO,
            Character.UnicodeScript.MYANMAR, Character.UnicodeScript.KHMER, Character.UnicodeScript.TIBETAN,
        )

        /** Scripts written a syllable a letter. */
        private val SYLLABARIES = setOf(
            Character.UnicodeScript.ETHIOPIC, Character.UnicodeScript.YI, Character.UnicodeScript.CHEROKEE,
            Character.UnicodeScript.CANADIAN_ABORIGINAL, Character.UnicodeScript.VAI,
        )
    }
}
