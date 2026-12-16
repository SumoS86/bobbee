package app.bobbee.music.lyrics

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs
import kotlin.random.Random

/** What a lyrics source is asked about. Only these four facts are ever sent. */
data class LyricsQuery(val title: String, val artist: String, val album: String?, val durationSec: Int)

/** One lyrics record. */
data class LyricsRecord(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val durationSec: Double,
    val instrumental: Boolean,
    val plain: String?,
    val synced: String?,
) {
    val hasSynced get() = !synced.isNullOrBlank()
}

sealed interface LyricsLookup {
    data class Found(val record: LyricsRecord) : LyricsLookup
    data object NotFound : LyricsLookup

    /** The source couldn't be asked (no connection, an error, or it asked us to slow down). Don't remember this. */
    data class Failed(val reason: String) : LyricsLookup
}

/** A place lyrics can come from online. Only LRCLIB is built in. */
interface LyricsProvider {
    val name: String

    /** Finds [query]'s lyrics on its own. [fromVideo]: the song is a YouTube upload, whose title may be "Artist - Song (Official Video)". */
    suspend fun find(query: LyricsQuery, fromVideo: Boolean = false): LyricsLookup
    suspend fun search(text: String): Result<List<LyricsRecord>>
}

/**
 * LRCLIB (lrclib.net): a free, open lyrics database with no account. Following its rules: the app identifies
 * itself in the User-Agent (with no personal details), asks one thing at a time, and waits when told to.
 */
class Lrclib(private val userAgent: String) : LyricsProvider {
    override val name = "LRCLIB"
    private val base = "https://lrclib.net/api"
    private val gate = Mutex()
    private var lastRequestAt = 0L
    private var blockedUntil = 0L

    /**
     * Works through [LrclibPlan]'s few lookups (at most four), one at a time and a little apart, and stops at the first
     * that finds timed lyrics, or any exact match. Plain lyrics from a search are kept while the rest are tried.
     */
    override suspend fun find(query: LyricsQuery, fromVideo: Boolean): LyricsLookup {
        var plain: LyricsRecord? = null
        for (step in LrclibPlan.steps(query, fromVideo)) {
            when (step) {
                is LrclibPlan.Step.Get -> when (val r = request("/get", step.params())) {
                    is Response.Ok -> return runCatching { LyricsLookup.Found(LrclibJson.record(JSONObject(r.body))) }
                        .getOrElse { plain?.let { LyricsLookup.Found(it) } ?: LyricsLookup.Failed("Unreadable answer") }
                    Response.NotFound -> {}
                    is Response.Error -> return plain?.let { LyricsLookup.Found(it) } ?: LyricsLookup.Failed(r.reason)
                }
                is LrclibPlan.Step.Search -> {
                    val results = search(step.text).getOrElse {
                        return plain?.let { p -> LyricsLookup.Found(p) } ?: LyricsLookup.Failed(it.message ?: "Search failed")
                    }
                    // Off the main thread: matching an artist written in another script builds an ICU transliterator.
                    val pick = withContext(Dispatchers.Default) { LrclibMatch.pick(step.wanted, results, step.live) } ?: continue
                    if (pick.timed) return LyricsLookup.Found(pick.record)
                    if (plain == null) plain = pick.record
                }
            }
        }
        return plain?.let { LyricsLookup.Found(it) } ?: LyricsLookup.NotFound
    }

    override suspend fun search(text: String): Result<List<LyricsRecord>> =
        when (val r = request("/search", listOf("q" to text))) {
            is Response.Ok -> runCatching { LrclibJson.records(JSONArray(r.body)) }
            Response.NotFound -> Result.success(emptyList())
            is Response.Error -> Result.failure(IllegalStateException(r.reason))
        }

    private sealed interface Response {
        data class Ok(val body: String) : Response
        data object NotFound : Response
        data class Error(val reason: String) : Response
    }

    private suspend fun request(path: String, params: List<Pair<String, String>>): Response = gate.withLock {
        val now = System.currentTimeMillis()
        if (now < blockedUntil) return@withLock Response.Error("LRCLIB asked to wait ${(blockedUntil - now + 999) / 1000} s")
        // One request at a time, a little apart.
        val wait = lastRequestAt + 300 - now
        if (wait > 0) delay(wait)
        lastRequestAt = System.currentTimeMillis()
        withContext(Dispatchers.IO) {
            val query = params.joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, "UTF-8") }
            val conn = URL("$base$path?$query").openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 8_000
                conn.readTimeout = 12_000
                conn.setRequestProperty("User-Agent", userAgent)
                conn.setRequestProperty("Accept", "application/json")
                when (val code = conn.responseCode) {
                    200 -> {
                        // Malformed queries come back as plain text, so check before reading JSON.
                        val type = conn.contentType.orEmpty()
                        if (!type.contains("json")) Response.Error("Unexpected answer")
                        else Response.Ok(conn.inputStream.bufferedReader().use { it.readText() })
                    }
                    404 -> Response.NotFound
                    429, 503 -> {
                        val seconds = conn.getHeaderField("Retry-After")?.trim()?.toLongOrNull() ?: 60L
                        blockedUntil = System.currentTimeMillis() + (seconds * 1000 * (1.0 + Random.nextDouble(0.0, 0.3))).toLong()
                        Response.Error("LRCLIB is busy")
                    }
                    else -> Response.Error("LRCLIB error $code")
                }
            } catch (e: Exception) {
                Response.Error(e.message ?: "No connection")
            } finally {
                conn.disconnect()
            }
        }
    }
}

/** Reading LRCLIB's JSON. */
object LrclibJson {
    fun record(o: JSONObject) = LyricsRecord(
        id = o.optLong("id"),
        title = o.optString("trackName"),
        artist = o.optString("artistName"),
        album = o.optString("albumName"),
        durationSec = o.optDouble("duration", 0.0),
        instrumental = o.optBoolean("instrumental"),
        plain = o.optString("plainLyrics").takeUnless { o.isNull("plainLyrics") || it.isBlank() },
        synced = o.optString("syncedLyrics").takeUnless { o.isNull("syncedLyrics") || it.isBlank() },
    )

    fun records(a: JSONArray): List<LyricsRecord> = (0 until a.length()).map { record(a.getJSONObject(it)) }
}

/**
 * The lookups tried for a song, in order, with repeats left out, at most [MOST]:
 * 1. an exact match for the song as tagged (as tidied, for YouTube uploads);
 * 2. a search for the tidied artist and title;
 * 3. an exact match for the tidied title and main artist, without the album;
 * 4. a search for the tidied title alone, keeping only the same artist's songs.
 * Only the title, artist, album and length are ever sent, as before.
 */
object LrclibPlan {
    const val MOST = 4

    sealed interface Step {
        data class Get(val query: LyricsQuery) : Step {
            fun params() = buildList {
                add("track_name" to query.title)
                add("artist_name" to query.artist)
                query.album?.takeIf { it.isNotBlank() }?.let { add("album_name" to it) }
                add("duration" to query.durationSec.toString())
            }
        }

        /** A search for [text], taking the result that's really [wanted] ([live] when the song is a live recording). */
        data class Search(val text: String, val wanted: LyricsQuery, val live: Boolean) : Step
    }

    fun steps(query: LyricsQuery, fromVideo: Boolean): List<Step> {
        val clean = LyricsClean.query(query, fromVideo)
        val live = LyricsClean.isLive(query.title) || LyricsClean.isLiveAlbum(query.album)
        val album = query.album?.takeIf { it.isNotBlank() }
        val steps = LinkedHashSet<Step>()
        steps += Step.Get(if (fromVideo) clean.copy(album = album) else query.copy(album = album))
        steps += Step.Search("${clean.artist} ${clean.title}".trim(), clean, live)
        steps += Step.Get(clean.copy(album = null))
        steps += Step.Search(clean.title, clean, live)
        return steps.take(MOST)
    }
}

/**
 * Picks the search result that's really the same song, best first:
 * 1. timed lyrics (or a song marked instrumental) with the same title and main artist, within 2 s of its length;
 * 2. timed lyrics within 4 s, but only with exactly the same title and main artist, the closest first;
 * 3. plain lyrics: within 2 s, or within 10 s with exactly the same title and main artist. Timed lyrics that far
 *    out would be out of step, so only their words are kept.
 * A live recording only matches live records, and a studio one never does.
 */
object LrclibMatch {
    fun title(s: String) = LyricsClean.titleKey(s)
    fun artist(s: String) = LyricsClean.artistKey(s)

    /**
     * A key for an artist's name across scripts: its main artist read in Latin letters with [romanise], then folded the
     * way a Latin name comes back from kana (l as r, v as b, an h after a vowel dropped, a doubled letter single), so
     * "Rentaro Taki" and "レンタロー・タキ" agree, and "John Lannon" and "ジョン・ラノン".
     */
    internal fun readingKey(artist: String, romanise: (String) -> String): String {
        val k = LyricsClean.artistKey(runCatching { romanise(artist) }.getOrDefault(artist))
        val out = StringBuilder(k.length)
        for (i in k.indices) {
            val ch = when (val c = k[i]) {
                'l' -> 'r'
                'v' -> 'b'
                else -> c
            }
            if (ch == 'h' && i > 0 && k[i - 1] in "aeiou") continue
            if (out.isNotEmpty() && out.last() == ch && ch.isLetter()) continue
            out.append(ch)
        }
        return out.toString()
    }

    /** A chosen record; [timed] when it's good enough to stop looking (timed lyrics, or instrumental). */
    data class Pick(val record: LyricsRecord, val timed: Boolean)

    fun best(query: LyricsQuery, results: List<LyricsRecord>): LyricsRecord? = pick(query, results)?.record

    /**
     * [romanise] reads a name in Latin letters ([Romanise.latin] on the phone), for the same artist written in another
     * script: "Rentaro Taki" on the file, "レンタロー・タキ" on LRCLIB. That counts as the same artist only when the
     * names are in different scripts and the title is exactly the same; the rules on length don't change.
     */
    fun pick(
        query: LyricsQuery,
        results: List<LyricsRecord>,
        live: Boolean = LyricsClean.isLive(query.title) || LyricsClean.isLiveAlbum(query.album),
        romanise: (String) -> String = Romanise::latin,
    ): Pick? {
        val t = title(query.title)
        val a = artist(query.artist)
        if (t.isEmpty()) return null
        fun near(x: String, y: String, least: Int) = x == y || (minOf(x.length, y.length) >= least && (x.contains(y) || y.contains(x)))
        val reading by lazy { readingKey(query.artist, romanise) }
        fun sameReading(other: String) =
            Romanise.otherScripts(query.artist) != Romanise.otherScripts(other) && reading.isNotEmpty() && readingKey(other, romanise) == reading
        class Seen(val r: LyricsRecord, val close: Boolean, val exact: Boolean, val off: Double?)
        val seen = results
            .filter { r -> (LyricsClean.isLive(r.title) || LyricsClean.isLiveAlbum(r.album)) == live }
            .map { r ->
                val rt = title(r.title)
                val ra = artist(r.artist)
                val same = ra == a || (rt == t && sameReading(r.artist))
                Seen(r, near(rt, t, 4) && (near(ra, a, 3) || same), rt == t && same, if (r.durationSec > 0) abs(r.durationSec - query.durationSec) else null)
            }
        // 1. Timed or instrumental, within 2 s (a record without a length counts, after those with one).
        seen.filter { it.close && (it.r.hasSynced || it.r.instrumental) && (it.off ?: 0.0) <= 2.0 }
            .minByOrNull { it.off ?: 99.0 }?.let { return Pick(it.r, timed = true) }
        // 2. Timed, within 4 s, exactly the same song.
        seen.filter { it.exact && it.r.hasSynced && it.off != null && it.off <= 4.0 }
            .minByOrNull { it.off!! }?.let { return Pick(it.r, timed = true) }
        // 3. Plain words.
        return seen.filter { !it.r.plain.isNullOrBlank() && ((it.close && (it.off ?: 0.0) <= 2.0) || (it.exact && it.off != null && it.off <= 10.0)) }
            .minByOrNull { it.off ?: 99.0 }?.let { Pick(it.r.copy(synced = null), timed = false) }
    }
}
