package app.bobbee.music.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.room.OnConflictStrategy
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "listens", indices = [Index("path"), Index("timestamp")])
data class ListenEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val path: String,
    val timestamp: Long,
)

@Entity(tableName = "track_meta")
data class TrackMetaEntity(
    @PrimaryKey val path: String,
    val liked: Boolean = false,
    val rating: Int = 0,
    val lyricsOffsetMs: Long = 0,
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val created: Long,
)

@Entity(tableName = "playlist_items", indices = [Index("playlistId")])
data class PlaylistItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val path: String,
    val position: Int,
)

@Entity(tableName = "saved_queues")
data class SavedQueueEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val created: Long,
    /** Newline separated file paths. */
    val paths: String,
    val index: Int,
)

/** A "vibe" is a free-form #tag on a track, like #happy or #late-night. */
@Entity(tableName = "track_vibes", primaryKeys = ["path", "vibe"], indices = [Index("vibe")])
data class VibeEntity(
    val path: String,
    val vibe: String,
    val added: Long,
)

data class VibeCount(val vibe: String, val count: Int)

/** A playlist that fills itself from [rules] (a [SmartPlaylist] as JSON). */
@Entity(tableName = "smart_playlists")
data class SmartPlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val created: Long,
    val rules: String,
)

data class PathCount(val path: String, val count: Int, val firstAt: Long, val lastAt: Long)
data class PlaylistWithCount(val id: Long, val name: String, val created: Long, val count: Int)

@Dao
interface ListenDao {
    @Insert suspend fun insert(listen: ListenEntity)

    @Query("SELECT * FROM listens ORDER BY timestamp DESC LIMIT :limit")
    fun recent(limit: Int): Flow<List<ListenEntity>>

    @Query("SELECT path, COUNT(*) AS count, MIN(timestamp) AS firstAt, MAX(timestamp) AS lastAt FROM listens GROUP BY path")
    fun counts(): Flow<List<PathCount>>

    /**
     * Most played since [from], counting your own music's listens when [own], and the YouTube page's (`yt:` paths)
     * when [youtube], so the one left out can't push the other off the end of the list.
     */
    @Query(
        "SELECT path, COUNT(*) AS count, MIN(timestamp) AS firstAt, MAX(timestamp) AS lastAt FROM listens WHERE timestamp >= :from " +
            "AND ((:own AND path NOT LIKE 'yt:%') OR (:youtube AND path LIKE 'yt:%')) GROUP BY path ORDER BY count DESC LIMIT :limit",
    )
    fun topOf(from: Long, own: Boolean, youtube: Boolean, limit: Int): Flow<List<PathCount>>

    /** Whether any listen is of a song from the YouTube page whose details are kept, so History can show it. */
    @Query("SELECT EXISTS(SELECT 1 FROM listens l JOIN online_tracks t ON t.path = l.path)")
    fun anyOnline(): Flow<Boolean>

    @Query("SELECT * FROM listens WHERE timestamp BETWEEN :from AND :to ORDER BY timestamp ASC")
    fun between(from: Long, to: Long): Flow<List<ListenEntity>>

    @Query("DELETE FROM listens WHERE id = :id")
    suspend fun delete(id: Long)

    /** Years (local time) with any listens, newest first. */
    @Query("SELECT DISTINCT CAST(strftime('%Y', timestamp / 1000, 'unixepoch', 'localtime') AS INTEGER) AS year FROM listens ORDER BY year DESC")
    fun years(): Flow<List<Int>>
}

@Dao
interface MetaDao {
    @Query("SELECT * FROM track_meta")
    fun all(): Flow<List<TrackMetaEntity>>

    @Query("SELECT * FROM track_meta WHERE path = :path")
    suspend fun get(path: String): TrackMetaEntity?

    @Upsert suspend fun upsert(meta: TrackMetaEntity)
}

@Dao
interface PlaylistDao {
    @Query("SELECT p.id, p.name, p.created, (SELECT COUNT(*) FROM playlist_items i WHERE i.playlistId = p.id) AS count FROM playlists p ORDER BY p.created DESC")
    fun playlists(): Flow<List<PlaylistWithCount>>

    @Query("SELECT * FROM playlist_items WHERE playlistId = :id ORDER BY position")
    fun items(id: Long): Flow<List<PlaylistItemEntity>>

    @Query("SELECT * FROM playlist_items ORDER BY playlistId, position")
    fun allItems(): Flow<List<PlaylistItemEntity>>

    @Insert suspend fun insertPlaylist(p: PlaylistEntity): Long

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_items WHERE playlistId = :id")
    suspend fun maxPosition(id: Long): Int

    @Insert suspend fun insertItems(items: List<PlaylistItemEntity>)

    @Query("DELETE FROM playlist_items WHERE id = :itemId")
    suspend fun deleteItem(itemId: Long)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylistRow(id: Long)

    @Query("DELETE FROM playlist_items WHERE playlistId = :id")
    suspend fun deleteItemsOf(id: Long)

    @Transaction
    suspend fun deletePlaylist(id: Long) {
        deleteItemsOf(id)
        deletePlaylistRow(id)
    }

    @Transaction
    suspend fun append(id: Long, paths: List<String>) {
        val start = maxPosition(id) + 1
        insertItems(paths.mapIndexed { i, p -> PlaylistItemEntity(playlistId = id, path = p, position = start + i) })
    }
}

@Dao
interface VibeDao {
    @Query("SELECT vibe, COUNT(*) AS count FROM track_vibes GROUP BY vibe ORDER BY count DESC, vibe ASC")
    fun counts(): Flow<List<VibeCount>>

    @Query("SELECT * FROM track_vibes ORDER BY added ASC")
    fun all(): Flow<List<VibeEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(items: List<VibeEntity>)

    @Query("SELECT vibe FROM track_vibes WHERE path = :path ORDER BY added ASC")
    suspend fun of(path: String): List<String>

    @Query("SELECT path FROM track_vibes WHERE vibe = :vibe")
    suspend fun paths(vibe: String): List<String>

    @Query("DELETE FROM track_vibes WHERE path = :path AND vibe = :vibe")
    suspend fun delete(path: String, vibe: String)

    @Query("UPDATE OR IGNORE track_vibes SET vibe = :to WHERE vibe = :from")
    suspend fun rename(from: String, to: String)

    @Query("DELETE FROM track_vibes WHERE vibe = :vibe")
    suspend fun deleteVibe(vibe: String)
}

/**
 * Lyrics found online or chosen by hand, per track. [kind] is "synced", "plain", "instrumental" or "none" (looked
 * up and not found, so it isn't asked again for a while). [pinned] marks lyrics you chose or pasted yourself,
 * which come before anything else.
 */
@Entity(tableName = "lyrics_cache")
data class LyricsCacheEntity(
    @PrimaryKey val path: String,
    val kind: String,
    val text: String,
    val source: String,
    val fetchedAt: Long,
    val pinned: Boolean,
)

@Dao
interface LyricsCacheDao {
    @Query("SELECT * FROM lyrics_cache WHERE path = :path")
    suspend fun get(path: String): LyricsCacheEntity?

    @Upsert suspend fun put(entry: LyricsCacheEntity)

    @Query("DELETE FROM lyrics_cache WHERE path = :path")
    suspend fun delete(path: String)
}

/**
 * The library as last scanned, one row per audio file, so it shows at once on launch and only changes need
 * rescanning. The MediaStore columns come first; the rest is read from the file's own tags ([tagsReadAt] > 0)
 * where MediaStore drops it.
 */
@Entity(tableName = "library_tracks", indices = [Index("mediaId")])
data class LibraryTrackEntity(
    @PrimaryKey val path: String,
    val mediaId: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val albumArtist: String,
    val durationMs: Long,
    val trackNumber: Int,
    val discNumber: Int,
    val year: Int,
    val genre: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val bitrateKbps: Int,
    val dateAdded: Long,
    val dateModified: Long,
    /** MediaStore's GENERATION_MODIFIED (0 before Android 11). */
    val generation: Long,
    val tagsReadAt: Long = 0,
    /** Multi-value tags, one value per line, when the file has them. */
    val artistsTag: String? = null,
    val genresTag: String? = null,
    val composer: String? = null,
    val bpm: Int? = null,
    val comment: String? = null,
    val rgTrackGain: Float? = null,
    val rgAlbumGain: Float? = null,
    val rgTrackPeak: Float? = null,
    val rgAlbumPeak: Float? = null,
    val sampleRate: Int? = null,
    val bitDepth: Int? = null,
    /** The MOOD tag's values, one per line (where vibes are kept when that's turned on). */
    val moodTag: String? = null,
)

/** Rows per page when reading the whole library: comfortably inside one cursor window. */
private const val PAGE = 2_000

@Dao
interface LibraryDao {
    @Query("SELECT * FROM library_tracks ORDER BY rowid LIMIT :limit OFFSET :offset")
    suspend fun page(offset: Int, limit: Int): List<LibraryTrackEntity>

    /**
     * Every saved file, read in pages. One query over a big library overflows Android's 2 MB cursor window, and each
     * refill runs the query again from the top; pages that each fit in a window read it once.
     */
    @Transaction
    suspend fun all(): List<LibraryTrackEntity> {
        val out = ArrayList<LibraryTrackEntity>()
        while (true) {
            val page = page(out.size, PAGE)
            out += page
            if (page.size < PAGE) return out
        }
    }

    @Upsert suspend fun upsert(rows: List<LibraryTrackEntity>)

    @Query("DELETE FROM library_tracks WHERE path IN (:paths)")
    suspend fun deletePaths(paths: List<String>)

    @Query("DELETE FROM library_tracks")
    suspend fun clear()

    /** Replaces the whole library (after a full scan). */
    @Transaction
    suspend fun replaceAll(rows: List<LibraryTrackEntity>) {
        clear()
        rows.chunked(500).forEach { upsert(it) }
    }
}

/** Where the last scan of each storage volume got to (MediaStore's generation), and MediaStore's version then. */
@Entity(tableName = "scan_state")
data class ScanStateEntity(
    @PrimaryKey val volume: String,
    val generation: Long,
    val mediaStoreVersion: String,
)

@Dao
interface ScanStateDao {
    @Query("SELECT * FROM scan_state")
    suspend fun all(): List<ScanStateEntity>

    @Upsert suspend fun put(rows: List<ScanStateEntity>)

    @Query("DELETE FROM scan_state")
    suspend fun clear()
}

/** Whole-table reads and writes for backups, restores and relinking moved files. */
@Dao
interface KeepingDao {
    @Query("SELECT * FROM listens") suspend fun listens(): List<ListenEntity>
    @Query("SELECT * FROM track_meta") suspend fun meta(): List<TrackMetaEntity>
    @Query("SELECT * FROM playlists") suspend fun playlists(): List<PlaylistEntity>
    @Query("SELECT * FROM playlist_items ORDER BY playlistId, position") suspend fun playlistItems(): List<PlaylistItemEntity>
    @Query("SELECT * FROM track_vibes") suspend fun vibes(): List<VibeEntity>
    @Query("SELECT * FROM saved_queues") suspend fun savedQueues(): List<SavedQueueEntity>
    @Query("SELECT * FROM lyrics_cache WHERE pinned = 1") suspend fun ownLyrics(): List<LyricsCacheEntity>
    @Query("SELECT * FROM smart_playlists") suspend fun smartPlaylists(): List<SmartPlaylistEntity>
    @Insert suspend fun insertSmartPlaylist(p: SmartPlaylistEntity): Long

    @Insert suspend fun insertListens(rows: List<ListenEntity>)
    @Upsert suspend fun upsertMeta(rows: List<TrackMetaEntity>)
    @Insert suspend fun insertPlaylist(p: PlaylistEntity): Long
    @Insert suspend fun insertPlaylistItems(rows: List<PlaylistItemEntity>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertVibes(rows: List<VibeEntity>)
    @Insert suspend fun insertSavedQueue(q: SavedQueueEntity): Long
    @Upsert suspend fun upsertLyrics(rows: List<LyricsCacheEntity>)

    @Query("UPDATE listens SET path = :to WHERE path = :from") suspend fun moveListens(from: String, to: String)
    @Query("UPDATE playlist_items SET path = :to WHERE path = :from") suspend fun movePlaylistItems(from: String, to: String)
    @Query("UPDATE OR IGNORE track_meta SET path = :to WHERE path = :from") suspend fun moveMeta(from: String, to: String)
    @Query("DELETE FROM track_meta WHERE path = :path") suspend fun deleteMeta(path: String)
    @Query("UPDATE OR IGNORE track_vibes SET path = :to WHERE path = :from") suspend fun moveVibes(from: String, to: String)
    @Query("DELETE FROM track_vibes WHERE path = :path") suspend fun deleteVibesOf(path: String)
    @Query("UPDATE OR IGNORE lyrics_cache SET path = :to WHERE path = :from") suspend fun moveLyrics(from: String, to: String)
    @Query("DELETE FROM lyrics_cache WHERE path = :path") suspend fun deleteLyrics(path: String)
    @Query("UPDATE saved_queues SET paths = :paths WHERE id = :id") suspend fun setSavedQueuePaths(id: Long, paths: String)

    /**
     * Moves everything kept about each old path (listens, likes and ratings, playlist entries, vibes, lyrics and saved
     * queues) to its new path, all at once. Where the new path already has a like, vibe or lyrics, those are kept.
     */
    @Query("UPDATE OR IGNORE hidden SET `key` = :to WHERE kind = 'song' AND `key` = :from")
    suspend fun moveHidden(from: String, to: String)

    @Query("DELETE FROM hidden WHERE kind = 'song' AND `key` = :path")
    suspend fun deleteHidden(path: String)

    @Query("SELECT * FROM hidden")
    suspend fun hidden(): List<HiddenEntity>

    // The YouTube page's own data: its kept songs (saved, or in its playlists, its history or the listens), its history
    // and its playlists. Songs kept only for the queue are left out.
    @Query(
        "SELECT * FROM online_tracks WHERE savedAt IS NOT NULL OR path IN (SELECT path FROM online_plays) " +
            "OR path IN (SELECT path FROM online_playlist_items) OR path IN (SELECT path FROM listens)",
    )
    suspend fun onlineTracks(): List<OnlineTrackEntity>
    @Query("SELECT * FROM online_plays") suspend fun onlinePlays(): List<OnlinePlayEntity>
    @Query("SELECT * FROM online_playlists") suspend fun onlinePlaylists(): List<OnlinePlaylistEntity>
    @Query("SELECT * FROM online_playlist_items ORDER BY playlistId, position") suspend fun onlinePlaylistItems(): List<OnlinePlaylistItemEntity>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertOnlineTracks(rows: List<OnlineTrackEntity>): List<Long>
    @Query("SELECT path FROM online_tracks WHERE savedAt IS NOT NULL") suspend fun onlineSavedPaths(): List<String>
    @Query("SELECT * FROM online_tracks WHERE path IN (:paths)") suspend fun onlineTracksAt(paths: List<String>): List<OnlineTrackEntity>
    /** Marks a song saved, unless it already is here (its own date stays). Returns 1 if it was newly saved. */
    @Query("UPDATE online_tracks SET savedAt = :at WHERE path = :path AND savedAt IS NULL") suspend fun markOnlineSaved(path: String, at: Long): Int
    @Insert suspend fun insertOnlinePlays(rows: List<OnlinePlayEntity>)
    @Insert suspend fun insertOnlinePlaylist(p: OnlinePlaylistEntity): Long
    @Insert suspend fun insertOnlinePlaylistItems(rows: List<OnlinePlaylistItemEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertHidden(rows: List<HiddenEntity>)

    @Transaction
    suspend fun relink(moves: Map<String, String>) {
        for ((from, to) in moves) {
            moveListens(from, to)
            movePlaylistItems(from, to)
            moveMeta(from, to)
            deleteMeta(from)
            moveVibes(from, to)
            deleteVibesOf(from)
            moveLyrics(from, to)
            deleteLyrics(from)
            moveHidden(from, to)
            deleteHidden(from)
        }
        for (q in savedQueues()) {
            val paths = q.paths.split('\n')
            if (paths.any { it in moves }) setSavedQueuePaths(q.id, paths.joinToString("\n") { moves[it] ?: it })
        }
    }
}

@Dao
interface SmartPlaylistDao {
    @Query("SELECT * FROM smart_playlists ORDER BY created DESC")
    fun all(): Flow<List<SmartPlaylistEntity>>

    @Insert suspend fun insert(p: SmartPlaylistEntity): Long

    @Query("UPDATE smart_playlists SET name = :name, rules = :rules WHERE id = :id")
    suspend fun update(id: Long, name: String, rules: String)

    @Query("DELETE FROM smart_playlists WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface SavedQueueDao {
    @Query("SELECT * FROM saved_queues ORDER BY created DESC")
    fun all(): Flow<List<SavedQueueEntity>>

    @Insert suspend fun insert(q: SavedQueueEntity): Long

    @Query("DELETE FROM saved_queues WHERE id = :id")
    suspend fun delete(id: Long)
}

/**
 * A song from the optional YouTube page that Bobbee keeps: one saved to the page's "Saved" list ([savedAt] set), or
 * ([savedAt] null) one in the page's playlists or history, one History's listens refer to, or one in the queue,
 * remembered so the queue can be restored after a restart. Its [path] is
 * `yt:<videoId>`. Kept apart from library_tracks, which the scanner rebuilds from the phone's files.
 */
@Entity(tableName = "online_tracks")
data class OnlineTrackEntity(
    @PrimaryKey val path: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val thumbUrl: String?,
    val savedAt: Long?,
)

/** A song from the YouTube page heard, for the page's own history (its details are in online_tracks). */
@Entity(tableName = "online_plays", indices = [Index("path"), Index("timestamp")])
data class OnlinePlayEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val path: String,
    val timestamp: Long,
)

data class OnlinePlayRow(
    val id: Long,
    val timestamp: Long,
    @androidx.room.Embedded val track: OnlineTrackEntity,
)

data class OnlinePlayCount(
    val count: Int,
    @androidx.room.Embedded val track: OnlineTrackEntity,
)

@Dao
interface OnlineTrackDao {
    @Query("SELECT * FROM online_tracks WHERE savedAt IS NOT NULL ORDER BY savedAt DESC")
    fun saved(): Flow<List<OnlineTrackEntity>>

    @Query("SELECT * FROM online_tracks WHERE path IN (:paths)")
    suspend fun byPaths(paths: List<String>): List<OnlineTrackEntity>

    /** Remembers songs without changing ones already kept (so a saved song stays saved). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun remember(rows: List<OnlineTrackEntity>)

    @Query("UPDATE online_tracks SET savedAt = :at WHERE path = :path")
    suspend fun setSaved(path: String, at: Long?)

    /** Keeps [row]'s details and marks it saved at [at], in one go (see [forgetUnsaved]). */
    @Transaction
    suspend fun save(row: OnlineTrackEntity, at: Long) {
        remember(listOf(row))
        setSaved(row.path, at)
    }

    /** Songs not saved and in none of the page's playlists, its history or the listens. */
    @Query(
        "SELECT path FROM online_tracks WHERE savedAt IS NULL AND path NOT IN (SELECT path FROM online_plays) " +
            "AND path NOT IN (SELECT path FROM online_playlist_items) " +
            "AND NOT EXISTS (SELECT 1 FROM listens l WHERE l.path = online_tracks.path)",
    )
    suspend fun unkept(): List<String>

    @Query("SELECT paths FROM saved_queues")
    suspend fun savedQueuePaths(): List<String>

    @Query("DELETE FROM online_tracks WHERE savedAt IS NULL AND path IN (:paths)")
    suspend fun deleteUnsaved(paths: List<String>)

    /**
     * Forgets songs that were only kept for the queue and are no longer in it ([keep]), in a saved queue, in the page's
     * history, in one of its playlists, or among the listens History shows. [keep] can be any length: it's compared
     * here rather than bound into the SQL, which before Android 12 allows only 999 values.
     */
    @Transaction
    suspend fun forgetUnsaved(keep: Collection<String>) {
        val kept = keep.toHashSet()
        savedQueuePaths().forEach { q -> q.split('\n').filterTo(kept) { it.startsWith("yt:") } }
        unkept().filter { it !in kept }.chunked(500).forEach { deleteUnsaved(it) }
    }

    /** The kept songs that listens refer to (counted plays from the page, see Settings › YouTube). */
    @Query("SELECT * FROM online_tracks t WHERE EXISTS (SELECT 1 FROM listens l WHERE l.path = t.path)")
    fun listened(): Flow<List<OnlineTrackEntity>>

    @Insert suspend fun insertPlay(play: OnlinePlayEntity)

    /** Keeps [row]'s details (as they are, if they're already kept) and adds a play of it. */
    @Transaction
    suspend fun played(row: OnlineTrackEntity, at: Long) {
        remember(listOf(row))
        insertPlay(OnlinePlayEntity(path = row.path, timestamp = at))
    }

    @Query(
        "SELECT p.id AS id, p.timestamp AS timestamp, t.* FROM online_plays p JOIN online_tracks t ON t.path = p.path " +
            "ORDER BY p.timestamp DESC, p.id DESC LIMIT :limit",
    )
    fun recentPlays(limit: Int): Flow<List<OnlinePlayRow>>

    @Query(
        "SELECT COUNT(*) AS count, t.* FROM online_plays p JOIN online_tracks t ON t.path = p.path WHERE p.timestamp >= :from " +
            "GROUP BY p.path ORDER BY count DESC, MAX(p.timestamp) DESC LIMIT :limit",
    )
    fun topPlays(from: Long, limit: Int): Flow<List<OnlinePlayCount>>

    @Query("DELETE FROM online_plays")
    suspend fun clearPlays()
}

/**
 * A playlist made on the YouTube page, kept on this phone only (nothing is written to anyone's YouTube account). Its
 * songs' details are in online_tracks. [source] is the link it was imported from, if it was; it's a copy taken then,
 * never synced.
 */
@Entity(tableName = "online_playlists")
data class OnlinePlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val created: Long,
    val source: String? = null,
)

/** A song in a YouTube page playlist, by its `yt:` path, in [position] order. */
@Entity(tableName = "online_playlist_items", indices = [Index("playlistId"), Index("path"), Index(value = ["playlistId", "position"])])
data class OnlinePlaylistItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val path: String,
    val position: Int,
)

data class OnlinePlaylistSummary(
    val id: Long,
    val name: String,
    val created: Long,
    val count: Int,
    val durationMs: Long,
)

data class OnlinePlaylistRow(
    val itemId: Long,
    val playlistId: Long,
    val position: Int,
    @androidx.room.Embedded val track: OnlineTrackEntity,
)

@Dao
interface OnlinePlaylistDao {
    @Query(
        "SELECT p.id, p.name, p.created, COUNT(t.path) AS count, COALESCE(SUM(t.durationMs), 0) AS durationMs FROM online_playlists p " +
            "LEFT JOIN online_playlist_items i ON i.playlistId = p.id LEFT JOIN online_tracks t ON t.path = i.path " +
            "GROUP BY p.id ORDER BY p.created DESC",
    )
    fun playlists(): Flow<List<OnlinePlaylistSummary>>

    /** The first four songs of each playlist, in order, for the cards' covers. */
    @Query(
        "SELECT i.id AS itemId, i.playlistId AS playlistId, i.position AS position, t.* FROM online_playlist_items i " +
            "JOIN online_tracks t ON t.path = i.path WHERE i.id IN (SELECT j.id FROM online_playlist_items j " +
            "WHERE j.playlistId = i.playlistId ORDER BY j.position LIMIT 4) ORDER BY i.playlistId, i.position",
    )
    fun covers(): Flow<List<OnlinePlaylistRow>>

    @Query(
        "SELECT i.id AS itemId, i.playlistId AS playlistId, i.position AS position, t.* FROM online_playlist_items i " +
            "JOIN online_tracks t ON t.path = i.path WHERE i.playlistId = :id ORDER BY i.position",
    )
    fun items(id: Long): Flow<List<OnlinePlaylistRow>>

    @Insert suspend fun insertPlaylist(p: OnlinePlaylistEntity): Long

    @Query("UPDATE online_playlists SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("SELECT COALESCE(MAX(position), -1) FROM online_playlist_items WHERE playlistId = :id")
    suspend fun maxPosition(id: Long): Int

    @Query("SELECT path FROM online_playlist_items WHERE playlistId = :id")
    suspend fun pathsIn(id: Long): List<String>

    @Insert suspend fun insertItems(items: List<OnlinePlaylistItemEntity>)

    @Query("DELETE FROM online_playlist_items WHERE id = :itemId")
    suspend fun deleteItem(itemId: Long)

    @Query("UPDATE online_playlist_items SET position = :position WHERE id = :itemId")
    suspend fun setPosition(itemId: Long, position: Int)

    @Query("DELETE FROM online_playlist_items WHERE playlistId = :id")
    suspend fun deleteItemsOf(id: Long)

    @Query("DELETE FROM online_playlists WHERE id = :id")
    suspend fun deletePlaylistRow(id: Long)

    @Transaction
    suspend fun deletePlaylist(id: Long) {
        deleteItemsOf(id)
        deletePlaylistRow(id)
    }

    /** Adds [paths] at the end of playlist [id], leaving out any already in it. Returns how many were added. */
    @Transaction
    suspend fun append(id: Long, paths: List<String>): Int {
        val there = pathsIn(id).toHashSet()
        val fresh = paths.distinct().filter { it !in there }
        val start = maxPosition(id) + 1
        insertItems(fresh.mapIndexed { i, p -> OnlinePlaylistItemEntity(playlistId = id, path = p, position = start + i) })
        return fresh.size
    }

    /** Numbers the items of a playlist 0, 1, 2… in the order given (after a drag). */
    @Transaction
    suspend fun reorder(itemIds: List<Long>) {
        itemIds.forEachIndexed { i, id -> setPosition(id, i) }
    }

    /** Keeps songs' details, leaving ones already kept as they are. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun rememberTracks(rows: List<OnlineTrackEntity>)

    /**
     * Keeps [rows]' details and adds them to the end of playlist [id], in one go: the queue's tidying
     * ([OnlineTrackDao.forgetUnsaved]) can't come in between and forget them. Returns how many were added.
     */
    @Transaction
    suspend fun addSongs(id: Long, rows: List<OnlineTrackEntity>): Int {
        rememberTracks(rows)
        return append(id, rows.map { it.path })
    }

    /** Makes playlist [p] with [rows] in it, in one go; returns its id. */
    @Transaction
    suspend fun create(p: OnlinePlaylistEntity, rows: List<OnlineTrackEntity>): Long {
        val id = insertPlaylist(p)
        if (rows.isNotEmpty()) addSongs(id, rows)
        return id
    }

    @Query("SELECT id FROM online_playlist_items WHERE playlistId = :id ORDER BY position, id")
    suspend fun itemIds(id: Long): List<Long>

    /**
     * Puts back [item] (with [row]'s details), just taken out: after [after], the song that was before it, or at
     * [oldIndex] if that one has gone too (see [PlaylistOrder.restoreIndex]). The playlist is numbered afresh, so no
     * two songs share a place.
     */
    @Transaction
    suspend fun restoreItem(item: OnlinePlaylistItemEntity, row: OnlineTrackEntity, after: Long?, oldIndex: Int) {
        rememberTracks(listOf(row))
        val ids = itemIds(item.playlistId).filter { it != item.id }
        val at = PlaylistOrder.restoreIndex(ids, after, oldIndex)
        insertItems(listOf(item.copy(position = at)))
        reorder(ids.toMutableList().apply { add(at, item.id) })
    }
}

@Database(
    entities = [
        ListenEntity::class, TrackMetaEntity::class, PlaylistEntity::class, PlaylistItemEntity::class, SavedQueueEntity::class,
        VibeEntity::class, LyricsCacheEntity::class, LibraryTrackEntity::class, ScanStateEntity::class, SmartPlaylistEntity::class,
        OnlineTrackEntity::class, HiddenEntity::class, OnlinePlayEntity::class, OnlinePlaylistEntity::class, OnlinePlaylistItemEntity::class,
    ],
    version = 10,
    exportSchema = false,
)
abstract class BobbeeDatabase : RoomDatabase() {
    abstract fun listens(): ListenDao
    abstract fun meta(): MetaDao
    abstract fun playlists(): PlaylistDao
    abstract fun savedQueues(): SavedQueueDao
    abstract fun vibes(): VibeDao
    abstract fun lyrics(): LyricsCacheDao
    abstract fun library(): LibraryDao
    abstract fun scanState(): ScanStateDao
    abstract fun keeping(): KeepingDao
    abstract fun smartPlaylists(): SmartPlaylistDao
    abstract fun online(): OnlineTrackDao
    abstract fun hidden(): HiddenDao
    abstract fun onlinePlaylists(): OnlinePlaylistDao

    companion object {
        /** Version 2 adds vibes. Existing listens, playlists and ratings are kept. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `track_vibes` (`path` TEXT NOT NULL, `vibe` TEXT NOT NULL, `added` INTEGER NOT NULL, PRIMARY KEY(`path`, `vibe`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_track_vibes_vibe` ON `track_vibes` (`vibe`)")
            }
        }

        /** Version 3 adds the lyrics cache. Nothing else changes. */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `lyrics_cache` (`path` TEXT NOT NULL, `kind` TEXT NOT NULL, `text` TEXT NOT NULL, " +
                        "`source` TEXT NOT NULL, `fetchedAt` INTEGER NOT NULL, `pinned` INTEGER NOT NULL, PRIMARY KEY(`path`))",
                )
            }
        }

        /** Version 4 keeps the scanned library (it starts empty and fills on the next scan). Nothing else changes. */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `library_tracks` (`path` TEXT NOT NULL, `mediaId` INTEGER NOT NULL, `title` TEXT NOT NULL, " +
                        "`artist` TEXT NOT NULL, `album` TEXT NOT NULL, `albumId` INTEGER NOT NULL, `albumArtist` TEXT NOT NULL, " +
                        "`durationMs` INTEGER NOT NULL, `trackNumber` INTEGER NOT NULL, `discNumber` INTEGER NOT NULL, `year` INTEGER NOT NULL, " +
                        "`genre` TEXT NOT NULL, `fileName` TEXT NOT NULL, `mimeType` TEXT NOT NULL, `sizeBytes` INTEGER NOT NULL, " +
                        "`bitrateKbps` INTEGER NOT NULL, `dateAdded` INTEGER NOT NULL, `dateModified` INTEGER NOT NULL, `generation` INTEGER NOT NULL, " +
                        "`tagsReadAt` INTEGER NOT NULL, `artistsTag` TEXT, `genresTag` TEXT, `composer` TEXT, `bpm` INTEGER, `comment` TEXT, " +
                        "`rgTrackGain` REAL, `rgAlbumGain` REAL, `rgTrackPeak` REAL, `rgAlbumPeak` REAL, `sampleRate` INTEGER, `bitDepth` INTEGER, " +
                        "PRIMARY KEY(`path`))",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_library_tracks_mediaId` ON `library_tracks` (`mediaId`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `scan_state` (`volume` TEXT NOT NULL, `generation` INTEGER NOT NULL, " +
                        "`mediaStoreVersion` TEXT NOT NULL, PRIMARY KEY(`volume`))",
                )
            }
        }

        /** Version 5 adds smart playlists and remembers each file's MOOD tag. Nothing else changes. */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `smart_playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                        "`created` INTEGER NOT NULL, `rules` TEXT NOT NULL)",
                )
                db.execSQL("ALTER TABLE `library_tracks` ADD COLUMN `moodTag` TEXT")
            }
        }

        /** Version 6 adds the YouTube page's saved and queued songs (online_tracks). Nothing else changes. */
        internal val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `online_tracks` (`path` TEXT NOT NULL, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, " +
                        "`album` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `thumbUrl` TEXT, `savedAt` INTEGER, PRIMARY KEY(`path`))",
                )
            }
        }

        /** Version 7 adds hidden songs and artists. Nothing else changes. */
        internal val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `hidden` (`kind` TEXT NOT NULL, `key` TEXT NOT NULL, `at` INTEGER NOT NULL, PRIMARY KEY(`kind`, `key`))",
                )
            }
        }

        /** Version 8 adds the YouTube page's history (online_plays). Nothing else changes. */
        internal val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `online_plays` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `path` TEXT NOT NULL, " +
                        "`timestamp` INTEGER NOT NULL)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_online_plays_path` ON `online_plays` (`path`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_online_plays_timestamp` ON `online_plays` (`timestamp`)")
            }
        }

        /** Version 9 adds the YouTube page's playlists (online_playlists, online_playlist_items). Nothing else changes. */
        internal val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `online_playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                        "`created` INTEGER NOT NULL, `source` TEXT)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `online_playlist_items` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`playlistId` INTEGER NOT NULL, `path` TEXT NOT NULL, `position` INTEGER NOT NULL)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_online_playlist_items_playlistId` ON `online_playlist_items` (`playlistId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_online_playlist_items_path` ON `online_playlist_items` (`path`)")
            }
        }

        /** Version 10 indexes the YouTube page's playlist songs by playlist and place, for the playlists' covers. */
        internal val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_online_playlist_items_playlistId_position` ON `online_playlist_items` (`playlistId`, `position`)",
                )
            }
        }

        val MIGRATIONS = arrayOf(
            MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9,
            MIGRATION_9_10,
        )

        fun create(context: Context, name: String = "bobbee.db"): BobbeeDatabase =
            Room.databaseBuilder(context, BobbeeDatabase::class.java, name)
                .addMigrations(*MIGRATIONS)
                .build()
    }
}
