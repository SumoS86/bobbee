package app.bobbee.music.data

import kotlin.math.exp

/** A song on the Home speed dial. [key] is stable, so it can be pinned. */
data class DialTrack(val track: Track) {
    val key: String get() = "$PREFIX${track.path}"

    companion object {
        const val PREFIX = "track:"
    }
}

object SpeedDial {
    const val PAGE = 9
    const val MAX = PAGE * 3

    /**
     * Builds the speed dial, songs only: pinned songs first, then whatever you've played most and most recently
     * (each listen counts less as it gets older, halving roughly every ten days), then the newest songs to fill
     * any gaps.
     */
    fun build(lib: Library, listens: List<Listen>, pins: List<String>): List<DialTrack> {
        if (lib.isEmpty) return emptyList()
        val now = System.currentTimeMillis()
        val day = 86_400_000.0
        val scores = HashMap<String, Double>()
        listens.forEach { l -> scores[l.track.path] = (scores[l.track.path] ?: 0.0) + exp(-(now - l.timestamp) / (14 * day)) }

        val out = LinkedHashMap<String, DialTrack>()
        fun add(t: Track) {
            if (out.size < MAX) out.putIfAbsent(t.path, DialTrack(t))
        }
        pins.forEach { k -> if (k.startsWith(DialTrack.PREFIX)) lib.byPath[k.removePrefix(DialTrack.PREFIX)]?.let(::add) }
        scores.entries.sortedByDescending { it.value }.forEach { (path, _) -> lib.byPath[path]?.let(::add) }
        lib.tracks.sortedByDescending { it.dateAdded }.forEach(::add)
        return out.values.toList()
    }

    /**
     * Whether an "album" is really a bucket of loose songs rather than a named album: a single, a missing album
     * tag, or an album named after its artist (common for downloaded songs).
     */
    fun isLoose(album: Album): Boolean {
        if (album.tracks.size == 1 || album.title.isBlank() || album.title == "Unknown album") return true
        val title = loose(album.title)
        return title.isEmpty() || title == loose(album.artist) || album.tracks.any { title == loose(it.artist) || title == loose(it.albumArtist) }
    }

    /** Lower case letters and digits only, without channel suffixes like "- Topic" or "VEVO". */
    private fun loose(s: String): String =
        s.lowercase().replace(channelSuffix, "").filter { it.isLetterOrDigit() }

    /** Compiled once: [loose] runs for every song of an album. */
    private val channelSuffix = Regex("""\s*-\s*topic$|vevo$|\(official\)""")
}
