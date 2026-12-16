package app.bobbee.music.data

import org.json.JSONArray
import org.json.JSONObject

/** What a smart playlist rule looks at, and how it compares. */
enum class SmartField(val label: String, val ops: List<SmartOp>, val unit: String = "") {
    Vibe("Vibe", listOf(SmartOp.Has, SmartOp.Lacks)),
    Liked("Favourite", listOf(SmartOp.Is, SmartOp.IsNot)),
    Rating("Rating", listOf(SmartOp.AtLeast, SmartOp.AtMost), "stars"),
    Plays("Plays", listOf(SmartOp.AtLeast, SmartOp.AtMost)),
    LastPlayed("Last played", listOf(SmartOp.Within, SmartOp.NotWithin, SmartOp.Never), "days"),
    Added("Added", listOf(SmartOp.Within, SmartOp.NotWithin), "days"),
    Genre("Genre", listOf(SmartOp.Contains, SmartOp.NotContains)),
    Artist("Artist", listOf(SmartOp.Contains, SmartOp.NotContains)),
    Album("Album", listOf(SmartOp.Contains, SmartOp.NotContains)),
    Year("Year", listOf(SmartOp.AtLeast, SmartOp.AtMost)),
    Length("Length", listOf(SmartOp.AtLeast, SmartOp.AtMost), "minutes"),
    Lossless("Lossless", listOf(SmartOp.Is, SmartOp.IsNot)),
}

enum class SmartOp(val label: String, val needsValue: Boolean = true) {
    Has("has"), Lacks("doesn't have"), Is("is", false), IsNot("isn't", false),
    AtLeast("at least"), AtMost("at most"), Within("within the last"), NotWithin("not within the last"), Never("never", false),
    Contains("contains"), NotContains("doesn't contain"),
}

enum class SmartSort(val label: String) { MostPlayed("Most played"), RecentlyPlayed("Recently played"), RecentlyAdded("Recently added"), Title("Title"), Random("Shuffled") }

data class SmartRule(val field: SmartField, val op: SmartOp, val value: String = "") {
    /** The rule in a few words, like "Played at least 5 times" or "With #chill". */
    fun describe(): String {
        val v = value.trim()
        return when (field) {
            SmartField.Vibe -> (if (op == SmartOp.Lacks) "Without #" else "With #") + v.removePrefix("#")
            SmartField.Liked -> if (op == SmartOp.IsNot) "Not a favourite" else "Favourite"
            SmartField.Lossless -> if (op == SmartOp.IsNot) "Not lossless" else "Lossless"
            SmartField.Rating -> "Rated ${op.label} $v ${if (v == "1") "star" else "stars"}"
            SmartField.Plays -> "Played ${op.label} $v ${if (v == "1") "time" else "times"}"
            SmartField.LastPlayed -> when (op) {
                SmartOp.Never -> "Never played"
                SmartOp.Within -> "Played in the last $v ${if (v == "1") "day" else "days"}"
                else -> "Not played in the last $v ${if (v == "1") "day" else "days"}"
            }
            SmartField.Added -> (if (op == SmartOp.Within) "Added in the last " else "Added before the last ") + "$v ${if (v == "1") "day" else "days"}"
            SmartField.Year -> if (op == SmartOp.AtLeast) "From $v on" else "Up to $v"
            SmartField.Length -> (if (op == SmartOp.AtLeast) "At least " else "At most ") + "$v ${if (v == "1") "minute" else "minutes"}"
            SmartField.Genre, SmartField.Artist, SmartField.Album -> "${field.label} ${op.label} “$v”"
        }
    }

    companion object {
        /** A rule for [field] with a sensible starting value. */
        fun start(field: SmartField, vibe: String = ""): SmartRule = SmartRule(
            field, field.ops.first(),
            when (field) {
                SmartField.Vibe -> vibe
                SmartField.Rating -> "4"
                SmartField.Plays -> "5"
                SmartField.LastPlayed, SmartField.Added -> "30"
                SmartField.Year -> "2020"
                SmartField.Length -> "5"
                else -> ""
            },
        )
    }
}

/** A playlist that fills itself: songs matching all (or any) of its rules, sorted, up to a limit. */
data class SmartPlaylist(
    val id: Long = 0,
    val name: String,
    val matchAll: Boolean = true,
    val rules: List<SmartRule> = emptyList(),
    val sort: SmartSort = SmartSort.MostPlayed,
    val limit: Int = 0,
) {
    /** The rules in one line, like "Favourite · Not played in the last 90 days". */
    fun summary(): String = rules.mapIndexed { i, r ->
        // "Favourite or with #chill": after "or" the rule carries on the sentence.
        val d = r.describe()
        if (i > 0 && !matchAll) d.replaceFirstChar { it.lowercase() } else d
    }.joinToString(if (matchAll) " · " else " or ").ifEmpty { "Every song" }

    fun toJson(): String = JSONObject()
        .put("matchAll", matchAll)
        .put("sort", sort.name)
        .put("limit", limit)
        .put("rules", JSONArray().also { a -> rules.forEach { a.put(JSONObject().put("field", it.field.name).put("op", it.op.name).put("value", it.value)) } })
        .toString()

    companion object {
        fun fromJson(id: Long, name: String, json: String): SmartPlaylist {
            val o = JSONObject(json)
            val rules = o.optJSONArray("rules") ?: JSONArray()
            return SmartPlaylist(
                id = id,
                name = name,
                matchAll = o.optBoolean("matchAll", true),
                rules = (0 until rules.length()).mapNotNull { i ->
                    val r = rules.getJSONObject(i)
                    val field = SmartField.entries.firstOrNull { it.name == r.optString("field") } ?: return@mapNotNull null
                    val op = SmartOp.entries.firstOrNull { it.name == r.optString("op") } ?: return@mapNotNull null
                    SmartRule(field, op, r.optString("value"))
                },
                sort = SmartSort.entries.firstOrNull { it.name == o.optString("sort") } ?: SmartSort.MostPlayed,
                limit = o.optInt("limit", 0),
            )
        }
    }
}

/** Ready-made smart playlists to start from. */
object SmartStarters {
    val all: List<SmartPlaylist> = listOf(
        SmartPlaylist(
            name = "Forgotten gems",
            rules = listOf(SmartRule(SmartField.Plays, SmartOp.AtLeast, "5"), SmartRule(SmartField.LastPlayed, SmartOp.NotWithin, "90")),
            sort = SmartSort.MostPlayed, limit = 50,
        ),
        SmartPlaylist(name = "Never played", rules = listOf(SmartRule(SmartField.LastPlayed, SmartOp.Never)), sort = SmartSort.Random, limit = 100),
        SmartPlaylist(
            name = "Favourites, rarely played",
            rules = listOf(SmartRule(SmartField.Liked, SmartOp.Is), SmartRule(SmartField.Plays, SmartOp.AtMost, "2")),
            sort = SmartSort.Random,
        ),
        SmartPlaylist(name = "Top rated", rules = listOf(SmartRule(SmartField.Rating, SmartOp.AtLeast, "4")), sort = SmartSort.MostPlayed),
        SmartPlaylist(name = "New this month", rules = listOf(SmartRule(SmartField.Added, SmartOp.Within, "30")), sort = SmartSort.RecentlyAdded),
        SmartPlaylist(name = "Lossless", rules = listOf(SmartRule(SmartField.Lossless, SmartOp.Is)), sort = SmartSort.Title),
    )
}

/** Works out a smart playlist's songs from the library and what's been kept about them. */
object SmartEval {
    private const val DAY = 86_400_000L

    fun tracks(
        p: SmartPlaylist,
        tracks: List<Track>,
        stats: Map<String, TrackStats>,
        meta: Map<String, TrackMetaEntity>,
        vibes: Map<String, List<String>>,
        now: Long = System.currentTimeMillis(),
        seed: Long = now / DAY,
    ): List<Track> {
        fun matches(t: Track, r: SmartRule): Boolean {
            val v = r.value.trim()
            val n = v.toDoubleOrNull()
            val s = stats[t.path]
            return when (r.field) {
                SmartField.Vibe -> (vibes[t.path].orEmpty().any { it.equals(v.removePrefix("#"), ignoreCase = true) }).let { if (r.op == SmartOp.Lacks) !it else it }
                SmartField.Liked -> (meta[t.path]?.liked == true).let { if (r.op == SmartOp.IsNot) !it else it }
                SmartField.Lossless -> t.isLossless.let { if (r.op == SmartOp.IsNot) !it else it }
                SmartField.Rating -> compare((meta[t.path]?.rating ?: 0).toDouble(), r.op, n)
                SmartField.Plays -> compare((s?.count ?: 0).toDouble(), r.op, n)
                SmartField.Year -> t.year > 0 && compare(t.year.toDouble(), r.op, n)
                SmartField.Length -> compare(t.durationMs / 60_000.0, r.op, n)
                SmartField.LastPlayed -> when (r.op) {
                    SmartOp.Never -> s == null
                    SmartOp.Within -> s != null && n != null && s.last >= now - (n * DAY).toLong()
                    else -> s == null || (n != null && s.last < now - (n * DAY).toLong())
                }
                SmartField.Added -> {
                    // MediaStore's date added is in seconds.
                    val added = t.dateAdded * 1000
                    val within = n != null && added >= now - (n * DAY).toLong()
                    if (r.op == SmartOp.Within) within else !within
                }
                SmartField.Genre -> text(t.genres + t.genre, r.op, v)
                SmartField.Artist -> text(t.artists + t.artist, r.op, v)
                SmartField.Album -> text(listOf(t.album), r.op, v)
            }
        }
        val rules = p.rules.filter { !it.op.needsValue || it.value.isNotBlank() }
        val picked = tracks.filter { t -> rules.isEmpty() || if (p.matchAll) rules.all { matches(t, it) } else rules.any { matches(t, it) } }
        val sorted = when (p.sort) {
            SmartSort.MostPlayed -> picked.sortedByDescending { stats[it.path]?.count ?: 0 }
            SmartSort.RecentlyPlayed -> picked.sortedByDescending { stats[it.path]?.last ?: 0L }
            SmartSort.RecentlyAdded -> picked.sortedByDescending { it.dateAdded }
            SmartSort.Title -> picked.sortedBy { it.title.lowercase() }
            SmartSort.Random -> picked.shuffled(java.util.Random(seed))
        }
        return if (p.limit > 0) sorted.take(p.limit) else sorted
    }

    private fun compare(x: Double, op: SmartOp, n: Double?): Boolean = n != null && when (op) {
        SmartOp.AtLeast -> x >= n
        SmartOp.AtMost -> x <= n
        else -> false
    }

    private fun text(values: List<String>, op: SmartOp, v: String): Boolean {
        val has = values.any { it.contains(v, ignoreCase = true) }
        return if (op == SmartOp.NotContains) !has else has
    }
}
