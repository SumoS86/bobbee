package app.bobbee.music.lyrics

import org.junit.Assert.assertEquals
import org.junit.Test

/** How many syllables a line is, and how fast a song is sung, for the fill of lines without word times. */
class SungPaceTest {
    @Test fun `syllables are vowel groups, a silent final e and apostrophes aside`() {
        assertEquals(7, SungPace.syllables("London Bridge is falling down"))
        assertEquals(6, SungPace.syllables("We're not coming to dance"))
        assertEquals(1, SungPace.syllables("don’t"))
        assertEquals(2, SungPace.syllables("l'amour"))
        assertEquals(3, SungPace.syllables("corazón"))
        assertEquals(1, SungPace.syllables("rhythm"))
        assertEquals(2, SungPace.syllables("любовь"))
        assertEquals(2, SungPace.syllables("99"))
        assertEquals(0, SungPace.syllables("— …"))
    }

    @Test fun `other scripts each have a rule`() {
        assertEquals(4, SungPace.syllables("荒城の月"))
        assertEquals(3, SungPace.syllables("사랑해"))
        assertEquals(2, SungPace.syllables("しゃりー"))
        assertEquals(4, SungPace.syllables("Hello世界"))
        assertEquals(3, SungPace.syllables("नमस्ते")) // na-mas-te: the virama takes a vowel away
        assertEquals(2, SungPace.syllables("שלום"))
        assertEquals(3, SungPace.syllables("حبيبي"))
    }

    @Test fun `a song's pace is learned from how long its lines take to the next one`() {
        // Slots of 3 s over 6 syllables (500 ms each) and 2 s over 8 (250 ms each), and a line before a gap (1 s each):
        // the pace is the 20th percentile, fastest first, so lines with a gap after them don't slow it.
        val ls = listOf(
            LyricLine(0, "la la la la la la"), LyricLine(3_000, "ta ta ta ta ta ta ta ta"),
            LyricLine(5_000, "la la la la la la"), LyricLine(8_000, "ta ta ta ta ta ta ta ta"),
            LyricLine(10_000, "la la la"), LyricLine(13_000, "la la la la la la"), LyricLine(16_000, "end"),
        )
        // Paces: 500, 250, 500, 250, 1000, 500; the two 250s weigh at least a fifth wherever the line is.
        assertEquals(List(7) { 250L }, SungPace.along(ls).map { it.msPerSyllable })
        // Short lines and blank ones don't count; too few lines to learn from gives the usual pace.
        assertEquals(List(4) { SungPace.USUAL }, SungPace.along(listOf(LyricLine(0, "oh"), LyricLine(1_000, ""), LyricLine(9_000, "la la la"), LyricLine(12_000, "x"))))
        assertEquals(emptyList<SungPace>(), SungPace.along(emptyList()))
    }

    @Test fun `lines shown at the same time as the next don't count`() {
        // An original, its romanisation and its translation at each time, 3.5 s apart, 10 syllables each: only the last
        // of each three has a time of its own (350 ms a syllable); the others would say 0 and pull the pace to the floor.
        val ls = (0 until 6).flatMap { k ->
            List(3) { LyricLine(k * 3_500L, List(10) { "la" }.joinToString(" ")) }
        }
        assertEquals(List(ls.size) { 350L }, SungPace.along(ls).map { it.msPerSyllable })
        // So a translation line fills most of its 3.5 s (up to a little short of the next line), not 1.6 s at the floor.
        assertEquals(3_200L, LineSweep.of(ls[2], 3_500, SungPace.along(ls)[2])!!.endMs)
    }

    @Test fun `the paces come out as they did when every line's nearest lines were sorted out of all of them`() {
        // Four real songs (JamendoLyrics): each line's start and syllables, the words left out.
        val real = REAL.map { a -> List(a.size / 2) { LyricLine(a[2 * it], List(a[2 * it + 1].toInt()) { "la" }.joinToString(" ")) } }
        // And made-up ones: short and long, slow and rapped, breaks, lines at the same time, words too short to count,
        // and many lines alike, so that as-near ties between faster and slower lines come up.
        val rnd = java.util.Random(13)
        val made = List(300) {
            var t = rnd.nextInt(20_000).toLong()
            List(1 + rnd.nextInt(if (it % 10 == 0) 600 else 80)) {
                val line = LyricLine(t, List(rnd.nextInt(14)) { "la" }.joinToString(" "))
                t += when (rnd.nextInt(10)) {
                    0 -> 0L
                    1 -> 8_000L + rnd.nextInt(30_000)
                    else -> 500L * (2 + rnd.nextInt(8))
                }
                line
            }
        }
        for (ls in real + made) assertEquals(sortedAlong(ls), SungPace.along(ls))
    }

    // How [SungPace.along] worked it out before: for each line, every line's pace sorted by distance (then speed).
    private fun sortedAlong(lines: List<LyricLine>): List<SungPace> {
        val own = ArrayList<Pair<Int, Float>>()
        for (i in 0 until lines.lastIndex) {
            val n = SungPace.syllables(lines[i].text)
            val slot = lines[i + 1].timeMs - lines[i].timeMs
            if (n >= SungPace.MIN_SYLLABLES && slot > 0) own += i to slot.toFloat() / n
        }
        if (own.size < 3) return List(lines.size) { SungPace.USUAL }
        val byDistance = compareBy<Pair<Int, Float>>({ it.first }, { it.second })
        return List(lines.size) { i ->
            val near = own.map { (j, ms) -> kotlin.math.abs(j - i) to ms }.sortedWith(byDistance).take(SungPace.NEAR)
                .map { (d, ms) -> ms to 1f / (1f + d / SungPace.HALF_WEIGHT_LINES) }.sortedBy { it.first }
            val total = near.sumOf { it.second.toDouble() }
            var sum = 0.0
            val at = near.firstOrNull { sum += it.second; sum >= SungPace.QUANTILE * total } ?: near.last()
            SungPace.of(at.first.toLong())
        }
    }

    @Test fun `a sung verse and a rapped one each keep their own pace`() {
        // 20 lines sung at 400 ms a syllable, then 20 rapped at 125 ms, then 11 more sung: each line's pace comes from
        // the 15 nearest, the nearer counting more, so only the three or four sung lines next to the rap take its pace
        // (and finish early). Without the weighting it would be six or seven.
        val sung = (0 until 20).map { LyricLine(it * 3_200L, List(8) { "la" }.joinToString(" ")) }
        val rap = (0 until 20).map { LyricLine(64_000 + it * 2_000L, List(16) { "ra" }.joinToString(" ")) }
        val after = (0 until 11).map { LyricLine(104_000 + it * 3_200L, List(8) { "la" }.joinToString(" ")) }
        val paces = SungPace.along(sung + rap + after).map { it.msPerSyllable }
        for (i in 0 until 17) assertEquals("line $i", 400L, paces[i])
        for (i in 17 until 44) assertEquals("line $i", 125L, paces[i])
        for (i in 44 until 51) assertEquals("line $i", 400L, paces[i])
    }

    @Test fun `the pace keeps up with fast rap but stays within bounds`() {
        fun song(syllables: Int, slot: Long) = (0 until 10).map { LyricLine(it * slot, List(syllables) { "ra" }.joinToString(" ")) }
        assertEquals(125L, SungPace.along(song(16, 2_000))[0].msPerSyllable) // 8 a second
        assertEquals(SungPace.FASTEST_MS, SungPace.along(song(24, 2_000))[0].msPerSyllable) // 12 a second: held to 10
        assertEquals(SungPace.SLOWEST_MS, SungPace.along(song(4, 4_000))[0].msPerSyllable) // 1 a second: held to 2.2
        // The hold before the next line is a syllable, at most 300 ms.
        assertEquals(125L, SungPace.of(125).holdMs)
        assertEquals(300L, SungPace.of(450).holdMs)
    }

    private companion object {
        val REAL = listOf(
        longArrayOf(
            21362, 12, 28310, 13, 40258, 13, 47474, 13, 78968, 4, 81049, 8, 85860, 8, 91835, 4, 98213, 4, 100254, 7,
            105092, 7, 110759, 5, 117660, 17, 126966, 17, 136882, 17, 146496, 17, 196293, 13, 203450, 8, 209154, 5,
            215493, 13, 222563, 8, 228368, 5
        ),
        longArrayOf(
            10618, 14, 13469, 15, 16127, 14, 18797, 16, 21453, 15, 24129, 14, 26797, 14, 29457, 10, 32127, 15, 37457,
            14, 42785, 15, 48131, 11, 74961, 12, 77663, 13, 80345, 11, 82986, 15, 85638, 8, 88290, 14, 90928, 8,
            93604, 16, 97457, 15, 102803, 14, 108127, 15, 113457, 11, 140079, 13, 142708, 15, 145459, 14, 148109, 14,
            150748, 16, 153468, 12, 156111, 11, 158605, 18, 164787, 15, 170130, 14, 175470, 15, 180793, 11
        ),
        longArrayOf(
            8719, 10, 12531, 11, 16322, 11, 20137, 11, 23918, 11, 27735, 11, 31518, 11, 35343, 11, 38639, 15, 42968,
            10, 46327, 17, 50173, 9, 53667, 12, 58183, 16, 62038, 9, 65812, 11, 69169, 12, 84833, 10, 88660, 9,
            92478, 11, 96286, 9, 100082, 9, 103874, 9, 107706, 11, 111262, 11, 114860, 15, 119167, 10, 122495, 17,
            126318, 9, 129887, 12, 134395, 16, 138194, 9, 142005, 11, 145417, 8, 156209, 6, 160828, 6, 162748, 6,
            164664, 6, 166550, 6, 168475, 6, 170384, 6, 172274, 6, 174181, 6, 176312, 10, 180124, 16, 183920, 9,
            187719, 11
        ),
        longArrayOf(
            16643, 10, 18619, 9, 20413, 3, 21161, 8, 22413, 10, 24400, 9, 26204, 3, 26931, 8, 28196, 8, 29812, 8,
            31629, 7, 32914, 7, 34331, 5, 35602, 8, 37415, 6, 38722, 7, 40131, 5, 41397, 8, 42979, 7, 44468, 7,
            45908, 5, 47182, 7, 48620, 7, 50251, 7, 51693, 3, 52777, 4, 54574, 3, 57121, 5, 58558, 4, 60358, 4,
            62907, 8, 64536, 8, 66338, 6, 67435, 8, 69059, 5, 70498, 6, 72279, 4, 73350, 7, 74828, 5, 76264, 5,
            77712, 8, 79162, 6, 80592, 5, 82061, 8, 83815, 5, 84939, 8, 86378, 7, 88011, 9, 89818, 3, 90535, 8,
            91807, 10, 93798, 9, 95573, 3, 96340, 8, 97597, 5, 99045, 4, 100844, 3, 103393, 5, 104823, 4, 106621, 4,
            109179, 7, 110783, 8, 112612, 7, 113872, 7, 115298, 5, 116561, 8, 118374, 6, 119656, 7, 121074, 5,
            122358, 8, 123968, 7, 125418, 7, 126868, 5, 128137, 7, 129585, 7, 131220, 7, 132645, 7, 134281, 9,
            136083, 3, 136819, 8, 138081, 10, 140064, 9, 141838, 3, 142611, 8, 143861, 5, 145308, 4, 147109, 3,
            149651, 5, 151086, 4, 152888, 4, 155446, 5, 156870, 4, 158683, 3, 161204, 5, 162664, 4, 164456, 4,
            167004, 5, 168433, 4, 170248, 3, 172776, 5, 174219, 4, 176028, 3, 177123, 4, 178915, 7, 180543, 9,
            182339, 3, 183084, 8, 184355, 10, 186325, 9, 188109, 3, 188877, 8, 190134, 5, 191560, 4, 193374, 3,
            195916, 5, 197344, 4, 199154, 4, 201700, 5, 207482, 5, 213240, 5, 219043, 5, 224828, 5
        ),
        )
    }
}
