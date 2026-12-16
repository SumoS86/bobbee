package app.bobbee.music.data

import kotlin.math.abs

/**
 * Finds songs saved more than once (in Music and Download, say, or a downloader app's own folder) so the library
 * shows each song once. Two files are the same song if either:
 * - they're the same size and length, and have the same title or one of them isn't tagged (a straight copy,
 *   perhaps renamed; different songs can happen to share a size and length, so that alone isn't enough), or
 * - they have the same title and main artist and their lengths are within two seconds. Titles are compared
 *   without featured artists ("(feat. …)", "ft. …", "(with …)") or tags like "(Official Audio)", and artists by
 *   the first one listed ("Bach, Clara Schumann" matches "Bach"; "Kasai - Topic" matches "Kasai"), all ignoring
 *   case and punctuation.
 */
object Duplicates {
    /**
     * Splits [tracks] into the copies to show (one per song) and a map from each other copy's path to the shown
     * one. The shown copy is the best of them: properly tagged, then higher bitrate, then bigger, then the one in
     * a Music folder, then the oldest.
     */
    fun merge(tracks: List<Track>): Pair<List<Track>, Map<String, Track>> {
        val n = tracks.size
        val parent = IntArray(n) { it }
        fun find(i: Int): Int {
            var x = i
            while (parent[x] != x) {
                parent[x] = parent[parent[x]]
                x = parent[x]
            }
            return x
        }
        fun union(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra != rb) parent[rb] = ra
        }

        val bySize = HashMap<Pair<Long, Long>, MutableList<Int>>()
        fun untagged(t: Track) = t.artist == "Unknown artist"
        val byTags = HashMap<Triple<String, String, Long>, MutableList<Int>>()
        // Each title reduced once: comparing against earlier copies reuses them.
        val titles = Array(n) { song(tracks[it].title) }
        tracks.forEachIndexed { i, t ->
            val title = titles[i]
            if (t.sizeBytes > 100_000) {
                val same = bySize.getOrPut(t.sizeBytes to t.durationMs / 1000) { ArrayList() }
                same.forEach { j -> if (titles[j] == title || untagged(tracks[j]) || untagged(t)) union(j, i) }
                same += i
            }
            val artist = artist(t.artist)
            if (title.isNotEmpty() && artist.isNotEmpty() && t.artist != "Unknown artist") {
                val bucket = t.durationMs / 2000
                for (b in bucket - 1..bucket + 1) {
                    byTags[Triple(title, artist, b)]?.forEach { j -> if (abs(tracks[j].durationMs - t.durationMs) <= 2000) union(j, i) }
                }
                byTags.getOrPut(Triple(title, artist, bucket)) { ArrayList() }.add(i)
            }
        }

        val groups = (0 until n).groupBy { find(it) }
        val kept = ArrayList<Track>(groups.size)
        val aliases = HashMap<String, Track>()
        for (members in groups.values) {
            if (members.size == 1) {
                kept += tracks[members[0]]
                continue
            }
            val copies = members.map { tracks[it] }
            val best = copies.sortedWith(
                compareByDescending<Track> { it.artist != "Unknown artist" && it.album != "Unknown album" }
                    .thenByDescending { it.bitrateKbps }
                    .thenByDescending { it.sizeBytes }
                    .thenByDescending { "/music/" in it.path.lowercase() }
                    .thenBy { it.dateAdded },
            ).first()
            kept += best
            copies.forEach { if (it.path != best.path) aliases[it.path] = best }
        }
        return kept to aliases
    }

    private val noise = Regex("""[(\[][^)\]]*(official|audio|video|lyric|visuali[sz]er|hd|hq)[^)\]]*[)\]]""")

    private val featuring = Regex("""\s*[(\[]\s*(feat\.?|ft\.?|featuring|with)\s[^)\]]*[)\]]|\s+(feat\.?|ft\.?|featuring)\s.*$""")
    private val separators = Regex("""\s*(,|&|;|/|\+)\s*|\s+(x|feat\.?|ft\.?|featuring|with|and)\s+""")
    private val channel = Regex("""\s*-\s*topic$|vevo$""")

    /** A title reduced to letters and digits, without featured artists or tags like "(Official Audio)". */
    private fun song(s: String): String = s.lowercase().replace(featuring, "").replace(noise, "").filter { it.isLetterOrDigit() }

    /** The first artist listed, reduced to letters and digits, without channel suffixes like "- Topic" or "VEVO". */
    private fun artist(s: String): String {
        val first = s.lowercase().split(separators).firstOrNull { it.isNotBlank() }.orEmpty()
        return first.replace(channel, "").filter { it.isLetterOrDigit() }
    }
}
