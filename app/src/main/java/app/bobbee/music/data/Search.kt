package app.bobbee.music.data

import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.max

/** Text for searching: lower case, accents removed ("Beyoncé" → "beyonce"), punctuation turned into spaces. */
object SearchText {
    private val marks = Regex("\\p{Mn}+")

    fun normalize(s: String): String {
        val plain = Normalizer.normalize(s, Normalizer.Form.NFKD).replace(marks, "").lowercase()
        val out = StringBuilder(plain.length)
        var space = true
        for (c in plain) {
            if (c.isLetterOrDigit()) {
                out.append(c)
                space = false
            } else if (!space) {
                out.append(' ')
                space = true
            }
        }
        return out.toString().trimEnd()
    }

    fun words(s: String): List<String> = normalize(s).split(' ').filter { it.isNotEmpty() }
}

/**
 * Scores how well a query matches some named things. Each query word must match one of an item's fields; a word
 * scores by how it matches (the whole field, the start of it, the start of a word in it, anywhere in it, or a word
 * one letter off), times the field's weight. Items are ranked by their total.
 */
object SearchRank {
    const val EXACT = 100
    const val PREFIX = 70
    const val WORD_PREFIX = 50
    const val CONTAINS = 25
    const val FUZZY = 12

    /** A field ready to search: its normalized text and words, and how much it counts. */
    class Field(text: String, val weight: Float) {
        val text = SearchText.normalize(text)
        val words = this.text.split(' ').filter { it.isNotEmpty() }
    }

    fun score(field: Field, word: String): Int = when {
        field.text.isEmpty() -> 0
        field.text == word -> EXACT
        field.text.startsWith(word) -> PREFIX
        field.words.any { it.startsWith(word) } -> WORD_PREFIX
        field.text.contains(word) -> CONTAINS
        word.length >= 4 && field.words.any { abs(it.length - word.length) <= 1 && editDistanceAtMostOne(it, word) } -> FUZZY
        else -> 0
    }

    /** The item's score for [query] words, or 0 if any word matches nothing. */
    fun score(fields: List<Field>, query: List<String>): Float {
        var total = 0f
        for (w in query) {
            var best = 0f
            for (f in fields) best = max(best, score(f, w) * f.weight)
            if (best == 0f) return 0f
            total += best
        }
        // A whole-query match of the main field beats word-by-word matches.
        if (query.size > 1 && fields.isNotEmpty() && fields[0].text == query.joinToString(" ")) total += EXACT
        return total
    }

    fun editDistanceAtMostOne(a: String, b: String): Boolean {
        if (a == b) return true
        if (abs(a.length - b.length) > 1) return false
        var i = 0
        var j = 0
        var edits = 0
        while (i < a.length && j < b.length) {
            if (a[i] == b[j]) {
                i++; j++
                continue
            }
            if (++edits > 1) return false
            when {
                a.length > b.length -> i++
                a.length < b.length -> j++
                else -> { i++; j++ }
            }
        }
        return edits + (a.length - i) + (b.length - j) <= 1
    }

    /** Ranks [items] for [query] using each item's fields (main field first). Ties go to [tieBreak], higher first. */
    fun <T> rank(query: String, items: List<T>, fields: (T) -> List<Field>, tieBreak: (T) -> Int = { 0 }): List<T> {
        val words = SearchText.words(query)
        if (words.isEmpty()) return emptyList()
        return items.mapNotNull { item -> score(fields(item), words).takeIf { it > 0f }?.let { item to it } }
            .sortedWith(compareByDescending<Pair<T, Float>> { it.second }.thenByDescending { tieBreak(it.first) })
            .map { it.first }
    }
}

/** Tracks with their search fields worked out once (title counts most, then artist, album, file name, genre). */
class SearchIndex(tracks: List<Track>) {
    private class Entry(val track: Track, val fields: List<SearchRank.Field>)

    private val entries = tracks.map { t ->
        Entry(
            t,
            listOf(
                SearchRank.Field(t.title, 1f),
                SearchRank.Field(t.artist, 0.8f),
                SearchRank.Field(t.album, 0.6f),
                SearchRank.Field(t.fileName.substringBeforeLast('.'), 0.4f),
                SearchRank.Field(if (t.genres.size > 1) t.genres.joinToString(" ") else t.genre, 0.3f),
            ),
        )
    }

    /** Tracks matching [query], best first; [extra] adds fields such as #vibes, [plays] breaks ties. */
    fun tracks(query: String, extra: (Track) -> List<String> = { emptyList() }, plays: (Track) -> Int = { 0 }): List<Track> {
        val words = SearchText.words(query)
        if (words.isEmpty()) return emptyList()
        return entries.mapNotNull { e ->
            val more = extra(e.track)
            val fields = if (more.isEmpty()) e.fields else e.fields + more.map { SearchRank.Field(it, 0.3f) }
            SearchRank.score(fields, words).takeIf { it > 0f }?.let { e.track to it }
        }
            .sortedWith(compareByDescending<Pair<Track, Float>> { it.second }.thenByDescending { plays(it.first) })
            .map { it.first }
    }
}
