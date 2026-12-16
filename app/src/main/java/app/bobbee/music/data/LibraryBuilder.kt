package app.bobbee.music.data

/**
 * Splits tags that name several artists or genres ("Bach, Clara Schumann", "Rock; Pop") into separate names, except
 * names that contain a separator themselves ("Tyler, The Creator", "Simon & Garfunkel"), which are kept whole.
 */
object NameSplitter {
    /** Separators between artists. Words ("feat.", "x") only split between whole words, so "Calvin Harris x Dua Lipa" splits but "Xx" doesn't. */
    val DEFAULT_ARTIST_SEPARATORS = listOf(",", "&", ";", "//", "feat.", "ft.", "featuring", "x")
    val DEFAULT_ARTIST_EXCEPTIONS = listOf(
        "Tyler, The Creator", "Simon & Garfunkel", "Earth, Wind & Fire", "Crosby, Stills, Nash & Young", "Crosby, Stills & Nash",
        "Hall & Oates", "Emerson, Lake & Palmer", "Peter, Paul and Mary", "Mumford & Sons", "Iron & Wine", "Above & Beyond",
        "Chase & Status", "Kool & the Gang", "Sly & the Family Stone", "Bob Marley & The Wailers", "Echo & the Bunnymen",
        "Hootie & the Blowfish", "Marina & the Diamonds", "Florence & the Machine", "Years & Years",
    )
    val DEFAULT_GENRE_SEPARATORS = listOf(",", ";", "//", "/", "&")
    val DEFAULT_GENRE_EXCEPTIONS = listOf("Rhythm & Blues", "R&B", "Drum & Bass", "Rock & Roll", "Rock 'n' Roll", "Hip-Hop/Rap", "Hip Hop/Rap")

    private val placeholder = Regex("\u0000(\\d+)\u0000")

    fun split(raw: String, separators: List<String>, exceptions: List<String>): List<String> = Compiled(separators, exceptions).split(raw)

    /**
     * A splitter for one set of separators and exceptions. Building its patterns is the costly part, so a library
     * build makes one and reuses it for every file.
     */
    class Compiled(separators: List<String>, exceptions: List<String>) {
        /** Exceptions, longest first, so "Crosby, Stills, Nash & Young" wins over "Crosby, Stills & Nash". */
        private val exceptionPattern: Regex? = exceptions.filter { it.isNotBlank() }.sortedByDescending { it.length }
            .takeIf { it.isNotEmpty() }
            ?.let { list -> Regex(list.joinToString("|") { Regex.escape(it) }, RegexOption.IGNORE_CASE) }
        private val separatorPattern: Regex? = separators.map { it.trim() }.filter { it.isNotEmpty() }
            .map { if (it.any(Char::isLetter)) " $it " else it }
            .sortedByDescending { it.length }
            .takeIf { it.isNotEmpty() }
            ?.let { list -> Regex(list.joinToString("|") { Regex.escape(it) }, RegexOption.IGNORE_CASE) }

        fun split(raw: String): List<String> {
            if (raw.isBlank()) return emptyList()
            // Most names have no separator at all: nothing to split, and no exception can change that.
            if (separatorPattern == null || !separatorPattern.containsMatchIn(raw)) return listOf(raw.trim())
            val kept = ArrayList<String>()
            val s = exceptionPattern?.replace(raw) { m ->
                kept += m.value
                "\u0000${kept.lastIndex}\u0000"
            } ?: raw
            return s.split(separatorPattern)
                .map { p -> if (kept.isEmpty()) p.trim() else placeholder.replace(p) { kept[it.groupValues[1].toInt()] }.trim() }
                .filter { it.isNotEmpty() }
                .distinctBy { it.lowercase() }
        }
    }
}

/** How the scanned files become the library: length and folder filters, and how artists and genres are split. */
data class LibraryOptions(
    val minDurationMs: Long = 30_000,
    val excludedFolders: List<String> = emptyList(),
    val artistSeparators: List<String> = NameSplitter.DEFAULT_ARTIST_SEPARATORS,
    val artistExceptions: List<String> = NameSplitter.DEFAULT_ARTIST_EXCEPTIONS,
    val genreSeparators: List<String> = NameSplitter.DEFAULT_GENRE_SEPARATORS,
    val genreExceptions: List<String> = NameSplitter.DEFAULT_GENRE_EXCEPTIONS,
)

class BuiltLibrary(val library: Library, val skippedShort: Int, val scannedFolders: Map<String, Int>)

/**
 * Turns scanned files into the library. Pure, so it's quick to redo when a library setting changes (no rescan)
 * and easy to test:
 * 1. Leaves out short files and excluded folders (counting every folder first, for the folder settings).
 * 2. Merges duplicate copies of a song ([Duplicates]).
 * 3. Splits artists and genres, unless the file had real multi-value tags; those give a song all its artists' names.
 * 4. Groups albums as MediaStore does (per album and folder, which keeps compilations together), then merges the
 *    same album split across folders (same title and album artist).
 */
object LibraryBuilder {
    private val articles = Regex("^(the|a|an)\\s+", RegexOption.IGNORE_CASE)

    fun build(raw: List<Track>, o: LibraryOptions, order: Comparator<String> = compareBy { it.lowercase() }): BuiltLibrary {
        val long = raw.filter { it.durationMs >= o.minDurationMs }
        val scannedFolders = long.groupingBy { it.folder }.eachCount()
        val included = if (o.excludedFolders.isEmpty()) long else long.filterNot { t -> o.excludedFolders.any { t.folder == it || t.folder.startsWith("$it/") } }
        val folders = included.groupBy { it.folder }.mapValues { (_, v) -> v.map(::credited).sortedWith(compareBy(order) { it.fileName }) }
        val (kept, copies) = Duplicates.merge(included)
        val artistSplitter = NameSplitter.Compiled(o.artistSeparators, o.artistExceptions)
        val genreSplitter = NameSplitter.Compiled(o.genreSeparators, o.genreExceptions)
        val split = kept.map { k ->
            val t = credited(k)
            t.copy(
                artists = if (t.artists.size > 1) t.artists else artistSplitter.split(t.artist).ifEmpty { listOf(t.artist) },
                genres = if (t.genres.size > 1) t.genres else genreSplitter.split(t.genre),
            )
        }.sortedWith(compareBy(order) { it.title })
        val byPath = split.associateBy { it.path }
        val aliases = copies.mapValues { (_, shown) -> byPath[shown.path] ?: shown }

        val albums = albums(split, order)
        val artists = artists(split, albums, order)
        val genres = split.flatMap { t -> t.genres.map { it to t } }
            .groupBy({ it.first.lowercase() }, { it })
            .map { (_, pairs) -> Genre(pairs.first().first, pairs.map { it.second }.distinctBy { it.path }) }
            .sortedWith(compareBy(order) { it.name })
        return BuiltLibrary(Library(split, albums, artists, folders, aliases, genres), raw.size - long.size, scannedFolders)
    }

    /**
     * [t] with all its artists in the one line songs show and are searched by. Of artists saved as separate values,
     * Android's media index has only one. Done after finding duplicates, so those match as they always have.
     */
    private fun credited(t: Track): Track = credits(t.artist, t.artists).let { if (it == t.artist) t else t.copy(artist = it) }

    /** [shown], if every one of [names] is in it already, or else the names with commas between them. */
    internal fun credits(shown: String, names: List<String>): String {
        if (names.size < 2) return shown
        // "Clara Schumann" needn't follow "Robert Schumann feat. Clara Schumann".
        val needed = names.filter { n -> names.none { it.length > n.length && names(it, n) } }
        return if (needed.all { names(shown, it) }) shown else needed.joinToString(", ")
    }

    /** Whether [name] is in [text] as a name of its own, not as part of a longer word. */
    private fun names(text: String, name: String): Boolean {
        var i = text.indexOf(name, ignoreCase = true)
        while (i >= 0) {
            val end = i + name.length
            if (text.getOrNull(i - 1)?.isLetterOrDigit() != true && text.getOrNull(end)?.isLetterOrDigit() != true) return true
            i = text.indexOf(name, i + 1, ignoreCase = true)
        }
        return false
    }

    private fun albumKey(a: Album) = SearchText.normalize(a.title) + "|" + SearchText.normalize(a.artist)

    /** Albums that aren't really albums (no album tag, or named after the artist) aren't merged across folders. */
    private fun keepApart(a: Album) =
        a.title.isBlank() || a.title == "Unknown album" || SearchText.normalize(a.title) == SearchText.normalize(a.artist)

    private fun albums(tracks: List<Track>, order: Comparator<String>): List<Album> {
        fun make(id: Long, list: List<Track>): Album {
            val sorted = list.sortedWith(compareBy({ it.discNumber }, { it.trackNumber }, { it.title.lowercase() }))
            return Album(
                id = id,
                title = sorted.first().album,
                artist = sorted.groupingBy { it.albumArtist }.eachCount().maxByOrNull { it.value }?.key ?: sorted.first().artist,
                year = sorted.maxOf { it.year },
                tracks = sorted,
            )
        }
        val perFolder = tracks.groupBy { it.albumId }.map { (id, list) -> make(id, list) }
        // The same album in more than one folder becomes one (unknown or loose albums stay as they are).
        return perFolder
            .groupBy { a -> if (keepApart(a)) "id:${a.id}" else albumKey(a) }
            .map { (_, group) ->
                if (group.size == 1) group[0] else make(group.maxBy { it.tracks.size }.id, group.flatMap { it.tracks })
            }
            .sortedWith(compareBy(order) { it.title })
    }

    private fun artists(tracks: List<Track>, albums: List<Album>, order: Comparator<String>): List<Artist> {
        val names = LinkedHashMap<String, String>()
        val byArtist = HashMap<String, MutableList<Track>>()
        for (t in tracks) for (name in t.artists) {
            val key = name.lowercase()
            names.putIfAbsent(key, name)
            byArtist.getOrPut(key) { ArrayList() }.add(t)
        }
        val albumsByTrack = HashMap<String, Album>().also { m -> albums.forEach { a -> a.tracks.forEach { m[it.path] = a } } }
        return byArtist.map { (key, list) ->
            val own = list.mapNotNull { albumsByTrack[it.path] }.distinctBy { it.id }
            // Albums credited to the artist first, then albums they only appear on.
            val credited = own.filter { a -> a.artist.equals(names[key], ignoreCase = true) || a.tracks.all { key in it.artists.map(String::lowercase) } }
            Artist(names.getValue(key), list, credited + (own - credited.toSet()))
        }.sortedWith(compareBy(order) { it.name.replace(articles, "") })
    }
}
