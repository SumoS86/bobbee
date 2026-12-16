package app.bobbee.music.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** A song (by path) or an artist (by name, in lower case) kept out of shuffle, mixes and suggestions. */
@Entity(tableName = "hidden", primaryKeys = ["kind", "key"])
data class HiddenEntity(val kind: String, val key: String, val at: Long) {
    companion object {
        const val SONG = "song"
        const val ARTIST = "artist"
    }
}

@Dao
interface HiddenDao {
    @Query("SELECT * FROM hidden ORDER BY at DESC")
    fun all(): Flow<List<HiddenEntity>>

    @Query("SELECT * FROM hidden")
    suspend fun list(): List<HiddenEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun add(rows: List<HiddenEntity>)

    @Query("DELETE FROM hidden WHERE kind = :kind AND `key` = :key")
    suspend fun remove(kind: String, key: String)
}

/**
 * What's hidden. A hidden song or artist stays in the library and plays when picked directly (a tap, an album in
 * order), but is left out of everything Bobbee picks itself: shuffle, mixes, smart playlists, lost memories, the
 * car's shuffle, and the listening stats.
 */
data class HiddenSet(val songs: Set<String> = emptySet(), val artists: Set<String> = emptySet()) {
    val isEmpty: Boolean get() = songs.isEmpty() && artists.isEmpty()

    fun hides(t: Track): Boolean =
        !isEmpty && (t.path in songs || t.artist.lowercase() in artists || t.artists.any { it.lowercase() in artists })

    /** [tracks] without what's hidden, unless that would leave nothing (then they all play). */
    fun filter(tracks: List<Track>): List<Track> = if (isEmpty) tracks else tracks.filterNot(::hides).ifEmpty { tracks }
}

class HiddenRepository(private val db: BobbeeDatabase, private val scope: CoroutineScope) {
    val rows: StateFlow<List<HiddenEntity>> = db.hidden().all().stateIn(scope, SharingStarted.Eagerly, emptyList())

    val hidden: StateFlow<HiddenSet> = rows.map { list ->
        HiddenSet(
            songs = list.filter { it.kind == HiddenEntity.SONG }.map { it.key }.toSet(),
            artists = list.filter { it.kind == HiddenEntity.ARTIST }.map { it.key }.toSet(),
        )
    }.stateIn(scope, SharingStarted.Eagerly, HiddenSet())

    fun hideSong(path: String) = add(HiddenEntity.SONG, path)
    fun showSong(path: String) = remove(HiddenEntity.SONG, path)
    fun hideArtist(name: String) = add(HiddenEntity.ARTIST, name.lowercase())
    fun showArtist(name: String) = remove(HiddenEntity.ARTIST, name.lowercase())
    fun show(row: HiddenEntity) = remove(row.kind, row.key)

    private fun add(kind: String, key: String) {
        scope.launch { db.hidden().add(listOf(HiddenEntity(kind, key, System.currentTimeMillis()))) }
    }

    private fun remove(kind: String, key: String) {
        scope.launch { db.hidden().remove(kind, key) }
    }
}
