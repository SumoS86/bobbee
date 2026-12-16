package app.bobbee.music.playback

import app.bobbee.music.data.Library
import app.bobbee.music.data.Mix
import app.bobbee.music.data.PlaylistWithCount
import app.bobbee.music.data.SearchText
import app.bobbee.music.data.SmartPlaylist
import app.bobbee.music.data.Track
import app.bobbee.music.data.VibeCount
import java.net.URLDecoder
import java.net.URLEncoder
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** What the browse tree is built from: the app's own library, history and playlists. */
interface BrowseSource {
    suspend fun library(): Library
    suspend fun recent(): List<Track>
    suspend fun liked(): List<Track>
    suspend fun mixes(): List<Mix>
    suspend fun playlists(): List<PlaylistWithCount>
    suspend fun playlistTracks(id: Long): List<Track>
    suspend fun smartPlaylists(): List<SmartPlaylist>
    suspend fun smartTracks(id: Long): List<Track>
    suspend fun vibes(): List<VibeCount>
    suspend fun vibeTracks(name: String): List<Track>
    /** How often [track] was played, to break ties in search. */
    fun plays(track: Track): Int
    /** Whether [track] is hidden (kept out of shuffle). */
    fun hides(track: Track): Boolean = false
}

/**
 * The library for the browse tree. While it's still empty, as when a car connects as Bobbee starts, it's waited for
 * up to [waitMs], but only once: a library can stay empty (no permission to read music, every song deleted or left
 * out), and a listing asks for it again for each playlist and vibe, so waiting every time would hold a car's lists
 * for seconds on end.
 */
internal class LibraryWait(private val library: StateFlow<Library>, private val waitMs: Long = 5_000) {
    // Whether there's nothing more to wait for: the library has been seen with songs, or waited for once already.
    @Volatile private var done = false

    suspend fun get(): Library {
        val now = library.value
        if (!now.isEmpty) done = true
        if (done) return now
        return (withTimeoutOrNull(waitMs) { library.first { !it.isEmpty } } ?: library.value).also { done = true }
    }
}

/**
 * One entry in the tree: a folder to open, or something to play. [art] is a song whose artwork stands for it, and
 * [track] is set for a song.
 */
data class BrowseNode(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val browsable: Boolean = false,
    val playable: Boolean = false,
    val art: Track? = null,
    val track: Track? = null,
    /** Whether this folder's children are best shown as a grid (albums), rather than a list. */
    val gridChildren: Boolean = false,
)

/** What to play: [tracks] from [index]. */
data class BrowsePlay(val tracks: List<Track>, val index: Int = 0)

/**
 * Bobbee's library as cars, watches and other media browsers see it (through [PlaybackService]).
 *
 * The root has four folders, since Android Auto shows at most four as tabs: Home (shuffle all, liked, recently played
 * and the mixes), Playlists (your playlists, smart playlists and vibes), Albums and Artists. A song's ID names the
 * list it was picked from, so playing it queues that whole list from the song, as in the app.
 *
 * IDs are `kind/arg`, with text arguments URL-encoded so they never contain a slash.
 */
class LibraryBrowser(private val source: BrowseSource, private val rootTitle: String = "Bobbee") {

    /** The children of [parentId], or null if there's no such folder. */
    suspend fun children(parentId: String): List<BrowseNode>? {
        return when (split(parentId).first) {
            ROOT -> listOf(
                BrowseNode(HOME, "Home", browsable = true),
                BrowseNode(PLAYLISTS, "Playlists", browsable = true),
                BrowseNode(ALBUMS, "Albums", browsable = true, gridChildren = true),
                BrowseNode(ARTISTS, "Artists", browsable = true),
            )
            HOME -> buildList {
                val lib = source.library()
                if (!lib.isEmpty) add(BrowseNode(SHUFFLE, "Shuffle all", count(lib.tracks.size), playable = true, art = lib.tracks.firstOrNull()))
                if (lib.albums.size > 1) add(BrowseNode(SHUFFLE_ALBUMS, "Shuffle albums", "Each album in order", playable = true, art = lib.albums.first().cover))
                val liked = source.liked()
                if (liked.isNotEmpty()) add(BrowseNode(LIKED, "Favourites", count(liked.size), browsable = true, art = liked.first()))
                val recent = source.recent()
                if (recent.isNotEmpty()) add(BrowseNode(RECENT, "Recently played", count(recent.size), browsable = true, art = recent.first()))
                source.mixes().forEach { add(BrowseNode(id(MIX, it.key), it.name, it.subtitle, browsable = true, art = it.tracks.firstOrNull())) }
            }
            PLAYLISTS -> buildList {
                source.playlists().forEach { add(BrowseNode(id(PLAYLIST, it.id.toString()), it.name, count(it.count), browsable = true, art = source.playlistTracks(it.id).firstOrNull())) }
                source.smartPlaylists().forEach { p ->
                    val tracks = source.smartTracks(p.id)
                    add(BrowseNode(id(SMART, p.id.toString()), p.name, count(tracks.size), browsable = true, art = tracks.firstOrNull()))
                }
                source.vibes().forEach { v ->
                    add(BrowseNode(id(VIBE, v.vibe), "#${v.vibe}", count(v.count), browsable = true, art = source.vibeTracks(v.vibe).firstOrNull()))
                }
            }
            ALBUMS -> source.library().albums.map { a ->
                BrowseNode(id(ALBUM, a.id.toString()), a.title, a.artist, browsable = true, art = a.cover)
            }
            ARTISTS -> source.library().artists.map { a ->
                BrowseNode(id(ARTIST, a.name), a.name, count(a.tracks.size), browsable = true, art = a.tracks.firstOrNull())
            }
            else -> songsOf(parentId)?.map { song(parentId, it) }
        }
    }

    /** The entry [id] on its own, for browsers that ask for one item. */
    suspend fun item(id: String): BrowseNode? {
        val (kind, arg) = split(id)
        return when (kind) {
            ROOT -> BrowseNode(ROOT, rootTitle, browsable = true)
            HOME, PLAYLISTS, ALBUMS, ARTISTS -> children(ROOT)?.firstOrNull { it.id == id }
            SHUFFLE, SHUFFLE_ALBUMS, LIKED, RECENT -> children(HOME)?.firstOrNull { it.id == id }
            SONG -> {
                val (parent, path) = songParts(arg) ?: return null
                source.library().byPath[path]?.let { song(parent, it) }
            }
            ALBUM -> arg.toLongOrNull()?.let { source.library().albumById[it] }
                ?.let { BrowseNode(id, it.title, it.artist, browsable = true, art = it.cover) }
            ARTIST -> source.library().artistByName[arg]
                ?.let { BrowseNode(id, it.name, count(it.tracks.size), browsable = true, art = it.tracks.firstOrNull()) }
            MIX -> children(HOME)?.firstOrNull { it.id == id }
            PLAYLIST, SMART, VIBE -> children(PLAYLISTS)?.firstOrNull { it.id == id }
            else -> null
        }
    }

    /** What playing [id] means: a song plays with the rest of its list after it; a folder plays from its start. */
    suspend fun play(id: String): BrowsePlay? {
        val (kind, arg) = split(id)
        return when (kind) {
            SHUFFLE_ALBUMS -> source.library().albums.takeIf { it.isNotEmpty() }
                ?.shuffled()?.flatMap { a -> a.tracks.filterNot(source::hides) }?.takeIf { it.isNotEmpty() }?.let { BrowsePlay(it) }
            SHUFFLE -> source.library().tracks.takeIf { it.isNotEmpty() }
                ?.let { all -> all.filterNot(source::hides).ifEmpty { all } }
                ?.let { BrowsePlay(it.shuffled()) }
            SONG -> {
                val (parent, path) = songParts(arg) ?: return null
                val list = songsOf(parent).orEmpty()
                val at = list.indexOfFirst { it.path == path }
                when {
                    at >= 0 -> BrowsePlay(list, at)
                    else -> source.library().byPath[path]?.let { BrowsePlay(listOf(it)) }
                }
            }
            // A bare path: a song saved by an older queue or another app.
            else -> songsOf(id)?.takeIf { it.isNotEmpty() }?.let { BrowsePlay(it) }
                ?: source.library().byPath[id]?.let { BrowsePlay(listOf(it)) }
        }
    }

    /** Songs matching [query], best first, as song entries; playing one queues the results. */
    suspend fun search(query: String, limit: Int = 50): List<BrowseNode> {
        val parent = id(SEARCH, query)
        return searchTracks(query, limit).map { song(parent, it) }
    }

    /**
     * What a spoken "play [query]" means. Nothing said shuffles everything. A playlist, vibe, artist or album named
     * exactly plays that; otherwise the matching songs play, best first.
     */
    suspend fun voice(query: String): BrowsePlay? {
        val words = SearchText.words(query)
        if (words.isEmpty()) return play(SHUFFLE)
        fun same(name: String) = SearchText.words(name) == words
        source.playlists().firstOrNull { same(it.name) }?.let { p -> source.playlistTracks(p.id).takeIf { it.isNotEmpty() }?.let { return BrowsePlay(it) } }
        source.smartPlaylists().firstOrNull { same(it.name) }?.let { p -> source.smartTracks(p.id).takeIf { it.isNotEmpty() }?.let { return BrowsePlay(it) } }
        source.vibes().firstOrNull { same(it.vibe) }?.let { v -> source.vibeTracks(v.vibe).takeIf { it.isNotEmpty() }?.let { return BrowsePlay(it.shuffled()) } }
        val lib = source.library()
        lib.artists.firstOrNull { same(it.name) }?.let { return BrowsePlay(it.tracks.shuffled()) }
        lib.albums.firstOrNull { same(it.title) }?.let { return BrowsePlay(it.tracks) }
        return searchTracks(query, 50).takeIf { it.isNotEmpty() }?.let { BrowsePlay(it) }
    }

    private suspend fun searchTracks(query: String, limit: Int): List<Track> =
        source.library().search.tracks(query, plays = source::plays).take(limit)

    /** The songs in the list [parentId], in order, or null if it isn't a list of songs. */
    private suspend fun songsOf(parentId: String): List<Track>? {
        val (kind, arg) = split(parentId)
        return when (kind) {
            LIKED -> source.liked()
            RECENT -> source.recent()
            MIX -> source.mixes().firstOrNull { it.key == arg }?.tracks
            PLAYLIST -> arg.toLongOrNull()?.let { id -> source.playlistTracks(id) }
            SMART -> arg.toLongOrNull()?.let { id -> source.smartTracks(id) }
            VIBE -> source.vibeTracks(arg)
            ALBUM -> arg.toLongOrNull()?.let { source.library().albumById[it]?.tracks }
            ARTIST -> source.library().artistByName[arg]?.tracks
            SEARCH -> searchTracks(arg, 50)
            else -> null
        }
    }

    private fun song(parent: String, t: Track) =
        BrowseNode(id(SONG, "${encode(parent)}/${encode(t.path)}", encoded = true), t.title, t.artist, playable = true, art = t, track = t)

    private fun count(n: Int) = if (n == 1) "1 song" else "$n songs"

    companion object {
        const val ROOT = "root"
        const val HOME = "home"
        const val PLAYLISTS = "playlists"
        const val ALBUMS = "albums"
        const val ARTISTS = "artists"
        const val SHUFFLE = "shuffle"
        const val SHUFFLE_ALBUMS = "shuffle-albums"
        const val LIKED = "liked"
        const val RECENT = "recent"
        private const val MIX = "mix"
        private const val PLAYLIST = "playlist"
        private const val SMART = "smart"
        private const val VIBE = "vibe"
        private const val ALBUM = "album"
        private const val ARTIST = "artist"
        private const val SEARCH = "search"
        private const val SONG = "song"

        private fun encode(s: String): String = URLEncoder.encode(s, "UTF-8")
        private fun decode(s: String): String = URLDecoder.decode(s, "UTF-8")

        fun id(kind: String, arg: String, encoded: Boolean = false) = "$kind/${if (encoded) arg else encode(arg)}"

        /** `kind/arg` into its kind and decoded argument; a song's argument stays encoded (it holds two parts). */
        fun split(id: String): Pair<String, String> {
            val slash = id.indexOf('/')
            if (slash < 0) return id to ""
            val kind = id.substring(0, slash)
            val raw = id.substring(slash + 1)
            return kind to if (kind == SONG) raw else runCatching { decode(raw) }.getOrDefault(raw)
        }

        /** A song ID's list and file path. */
        private fun songParts(arg: String): Pair<String, String>? {
            val slash = arg.indexOf('/')
            if (slash < 0) return null
            return runCatching { decode(arg.substring(0, slash)) to decode(arg.substring(slash + 1)) }.getOrNull()
        }
    }
}
