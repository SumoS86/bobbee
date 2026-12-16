package app.bobbee.music.data

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class IndexerState(
    val scanning: Boolean = false,
    val lastScan: Long = 0L,
    val found: Int = 0,
    val skippedShort: Int = 0,
    /** Extra copies of songs already in the library, merged into one. */
    val duplicates: Int = 0,
    /** Whether the last scan only looked at what changed. */
    val incremental: Boolean = false,
    /** Files still to have their own tags read (see [TagReader]). */
    val tagsPending: Int = 0,
)

/**
 * The device's audio library. The last scan is kept in the database, so the library shows at once on launch;
 * then MediaStore is asked only for what changed since (its generation numbers, Android 11 and later; a full scan
 * before that, or when MediaStore was rebuilt). Library settings (length, folders, artist splitting) rebuild the
 * library from the saved scan without rescanning. A content observer rescans when files change.
 *
 * Saving a song's tags puts a copy in its place ([SongCopies]), and then MediaStore has it as a new file: blank until
 * it's scanned, and added today. Here it's the same song: it stays in the library meanwhile ([saved]), and keeps the
 * date it was added.
 */
class LibraryRepository(
    private val context: Context,
    private val scope: CoroutineScope,
    private val settings: SettingsRepository,
    private val db: BobbeeDatabase,
) {
    private val _library = MutableStateFlow(Library())
    val library: StateFlow<Library> = _library.asStateFlow()

    private val _indexer = MutableStateFlow(IndexerState())
    val indexer: StateFlow<IndexerState> = _indexer.asStateFlow()

    /** Every folder holding audio (before any are left out) → how many songs are directly inside it. */
    private val _scannedFolders = MutableStateFlow<Map<String, Int>>(emptyMap())
    val scannedFolders: StateFlow<Map<String, Int>> = _scannedFolders.asStateFlow()

    /** The scanned files, as saved. */
    @Volatile private var rows: List<LibraryTrackEntity> = emptyList()
    private val scanLock = Mutex()
    private var observerRegistered = false
    private var pendingRescan: Job? = null

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            pendingRescan?.cancel()
            pendingRescan = scope.launch {
                delay(1500)
                rescan()
            }
        }
    }

    private var started = false

    /**
     * Starts the library if nothing has yet: for the playback service, when a car, watch or Bluetooth device asks for
     * music before the app has been opened.
     */
    fun ensureStarted() {
        if (!started) start()
    }

    fun start() {
        started = true
        if (!observerRegistered) {
            context.contentResolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer)
            observerRegistered = true
        }
        scope.launch {
            // Show the saved library straight away, then catch up with MediaStore.
            val loadStarted = android.os.SystemClock.elapsedRealtime()
            val saved = withContext(Dispatchers.IO) { db.library().all() }
            Perf.log("load", loadStarted, "${saved.size} saved files")
            if (saved.isNotEmpty()) {
                rows = saved
                rebuild(_indexer.value)
            }
            rescan()
            readTagsSoon()
        }
        // Library settings rebuild from the saved scan; no rescan needed.
        scope.launch {
            settings.settings.map { options(it) }.distinctUntilChanged().collect { if (rows.isNotEmpty()) rebuild(_indexer.value) }
        }
    }

    /**
     * Catches up after Bobbee wrote tags into [paths]. Their own tags (several artists, genres, ReplayGain, and so on)
     * are read again even if the files kept their date and size, which otherwise marks them as unchanged; then MediaStore
     * is asked what changed, as usual.
     */
    suspend fun retagged(paths: Collection<String>) {
        scanLock.withLock {
            val edited = paths.toHashSet()
            val again = rows.filter { it.path in edited && it.tagsReadAt != 0L }.map { it.copy(tagsReadAt = 0L) }
            if (again.isNotEmpty()) {
                db.library().upsert(again)
                val byPath = again.associateBy { it.path }
                rows = rows.map { byPath[it.path] ?: it }
            }
        }
        rescan()
    }

    /** Catches up with MediaStore ([full] rescans everything, as the Rescan button does). */
    suspend fun rescan(full: Boolean = false) = scanLock.withLock {
        _indexer.value = _indexer.value.copy(scanning = true)
        val started = android.os.SystemClock.elapsedRealtime()
        val before = rows
        val incremental = runCatching { withContext(Dispatchers.IO) { scan(full) } }.getOrNull()
        Perf.log("scan", started, "${rows.size} files, ${if (incremental == true) "changes only" else "full"}")
        if (incremental == true && rows === before && built) {
            // Nothing changed since the saved library was built: no need to build it again.
            _indexer.value = _indexer.value.copy(scanning = false, lastScan = System.currentTimeMillis(), incremental = true)
            readTagsSoon()
            return@withLock
        }
        if (incremental == null) {
            _indexer.value = _indexer.value.copy(scanning = false)
            return@withLock
        }
        rebuild(IndexerState(lastScan = System.currentTimeMillis(), incremental = incremental))
        readTagsSoon()
    }

    private var tagJob: Job? = null

    private val _tagsRead = kotlinx.coroutines.flow.MutableSharedFlow<List<LibraryTrackEntity>>(extraBufferCapacity = 16)

    /** Files whose tags were just read (new or changed since the last scan), as they're saved. */
    val tagsRead: kotlinx.coroutines.flow.SharedFlow<List<LibraryTrackEntity>> = _tagsRead

    /**
     * Reads the tags of files that haven't been read yet (new or changed ones), a few at a time in the background,
     * saving as it goes, then rebuilds the library once so multi-value artists and genres show.
     */
    private fun readTagsSoon() {
        if (tagJob?.isActive == true) return
        tagJob = scope.launch(Dispatchers.IO) {
            val todo = rows.filter { it.tagsReadAt == 0L }
            if (todo.isEmpty()) return@launch
            val started = android.os.SystemClock.elapsedRealtime()
            _indexer.value = _indexer.value.copy(tagsPending = todo.size)
            val gate = kotlinx.coroutines.sync.Semaphore(3)
            var left = todo.size
            for (chunk in todo.chunked(60)) {
                val read = kotlinx.coroutines.coroutineScope {
                    chunk.map { r -> async { gate.withPermit { TagReader.enrich(context, r) } } }.awaitAll()
                }
                scanLock.withLock {
                    // Skip files a scan has replaced or removed meanwhile.
                    val current = rows.associateBy { it.path }
                    val fresh = read.filter { r -> current[r.path]?.let { it.dateModified == r.dateModified && it.sizeBytes == r.sizeBytes } == true }
                    if (fresh.isNotEmpty()) {
                        db.library().upsert(fresh)
                        val byPath = fresh.associateBy { it.path }
                        rows = rows.map { byPath[it.path] ?: it }
                        _tagsRead.tryEmit(fresh)
                    }
                }
                left -= chunk.size
                _indexer.value = _indexer.value.copy(tagsPending = left.coerceAtLeast(0))
            }
            Perf.log("tags", started, "${todo.size} files")
            rebuild(_indexer.value.copy(tagsPending = 0))
        }
    }

    /** Whether [rows] have been built into the library at least once. */
    @Volatile private var built = false

    private suspend fun rebuild(base: IndexerState) {
        val o = options(settings.current())
        val started = android.os.SystemClock.elapsedRealtime()
        val built = withContext(Dispatchers.Default) { LibraryBuilder.build(rows.map(::toTrack), o, collation()) }
        Perf.log("build", started, "${built.library.tracks.size} tracks, ${built.library.albums.size} albums, ${built.library.artists.size} artists")
        _library.value = built.library
        this.built = true
        _scannedFolders.value = built.scannedFolders
        _indexer.value = base.copy(
            scanning = false,
            found = built.library.tracks.size,
            skippedShort = built.skippedShort,
            duplicates = built.library.aliases.size,
        )
    }

    private fun options(s: Settings) = LibraryOptions(
        minDurationMs = s.minTrackSeconds * 1000L,
        excludedFolders = s.excludedFolders,
        artistSeparators = s.artistSeparators ?: NameSplitter.DEFAULT_ARTIST_SEPARATORS,
        artistExceptions = s.artistExceptions ?: NameSplitter.DEFAULT_ARTIST_EXCEPTIONS,
        genreSeparators = s.genreSeparators ?: NameSplitter.DEFAULT_GENRE_SEPARATORS,
        genreExceptions = s.genreExceptions ?: NameSplitter.DEFAULT_GENRE_EXCEPTIONS,
    )

    /** Sorting as people expect: ignoring case and accents, and "Track 2" before "Track 10". */
    private fun collation(): Comparator<String> {
        val c = android.icu.text.Collator.getInstance().apply {
            strength = android.icu.text.Collator.SECONDARY
            (this as? android.icu.text.RuleBasedCollator)?.numericCollation = true
        }
        return Comparator { a, b -> c.compare(a, b) }
    }

    // ---------------------------------------------------------------- scanning

    /** Brings the saved scan up to date. Returns true if only changes were read. */
    private suspend fun scan(full: Boolean): Boolean {
        val dao = db.library()
        val stateDao = db.scanState()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !full && rows.isNotEmpty()) {
            val version = MediaStore.getVersion(context)
            val volumes = MediaStore.getExternalVolumeNames(context).toList()
            val states = stateDao.all().associateBy { it.volume }
            if (volumes.isNotEmpty() && volumes.all { states[it]?.mediaStoreVersion == version }) {
                // Generations are taken before reading, so nothing changed during the scan is missed next time.
                val generations = volumes.associateWith { MediaStore.getGeneration(context, it) }
                val changed = volumes.flatMap { v ->
                    query(MediaStore.Audio.Media.getContentUri(v), "${MediaStore.MediaColumns.GENERATION_MODIFIED} > ?", arrayOf(states.getValue(v).generation.toString()))
                }
                val ids = ids()
                val byId = changed.associateBy { it.mediaId }
                val missing = rows.filter { it.mediaId !in ids || (byId[it.mediaId]?.path?.let { p -> p != it.path } == true) }.map { it.path }
                val gone = missing - saved(missing)
                if (gone.isNotEmpty()) gone.chunked(500).forEach { dao.deletePaths(it) }
                if (changed.isNotEmpty()) {
                    val old = rows.associateBy { it.path }
                    dao.upsert(changed.map { merged(it, old[it.path]) })
                }
                stateDao.put(volumes.map { ScanStateEntity(it, generations.getValue(it), version) })
                if (gone.isNotEmpty() || changed.isNotEmpty()) rows = dao.all()
                return true
            }
        }
        // Full scan.
        val version = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) MediaStore.getVersion(context) else ""
        val volumes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) MediaStore.getExternalVolumeNames(context).toList() else emptyList()
        val generations = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) volumes.associateWith { MediaStore.getGeneration(context, it) } else emptyMap()
        val all = query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, null, null)
        val old = (if (rows.isEmpty()) dao.all() else rows).associateBy { it.path }
        val saved = saved(old.keys - all.mapTo(HashSet()) { it.path })
        dao.replaceAll(all.map { merged(it, old[it.path]) } + saved.mapNotNull(old::get))
        stateDao.clear()
        if (generations.isNotEmpty()) stateDao.put(volumes.map { ScanStateEntity(it, generations.getValue(it), version) })
        rows = dao.all()
        return false
    }

    /** Songs [saved] asked Android to scan, and when. */
    private val asked = HashMap<String, Long>()

    /**
     * Those of [missing] (songs of the library that MediaStore didn't list as music just now) that are still there, and
     * were only saved: by this app, or by Bobbee+ or the Nightly. Until it has scanned one, MediaStore has nothing but its
     * name. The app that saved it may have been stopped right then, so it's asked to, and after that it lists the song
     * again, or it's really gone. It may also have done so since [missing] was made.
     */
    private fun saved(missing: Collection<String>): Set<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return emptySet()
        val found = HashSet<String>()
        val blank = HashSet<String>()
        for (some in missing.filter { File(it).exists() }.chunked(100)) {
            val where = "${MediaStore.Audio.Media.DATA} IN (${some.joinToString(",") { "?" }}) AND (${MediaStore.Audio.Media.DATE_MODIFIED} IS NULL OR $base)"
            val columns = arrayOf(MediaStore.Audio.Media.DATA, MediaStore.Audio.Media.DATE_MODIFIED)
            context.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, columns, where, some.toTypedArray(), null)?.use { c ->
                while (c.moveToNext()) { found += c.getString(0); if (c.isNull(1)) blank += c.getString(0) }
            }
        }
        val now = android.os.SystemClock.elapsedRealtime()
        asked.keys.retainAll(blank)
        val again = blank.filter { now - (asked[it] ?: -ASK_AGAIN_MS) >= ASK_AGAIN_MS }
        again.forEach { asked[it] = now }
        TagWriter.scan(context, again)
        return found
    }

    /** Music, plus other audio a minute or longer (voice memos and recordings are often not marked as music). */
    private val base = "(${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.DURATION} >= 60000)"

    private fun ids(): Set<Long> {
        val out = HashSet<Long>()
        context.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Audio.Media._ID), base, null, null)?.use { c ->
            while (c.moveToNext()) out += c.getLong(0)
        }
        return out
    }

    private fun query(uri: Uri, where: String?, args: Array<String>?): List<LibraryTrackEntity> {
        val cols = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.TITLE)
            add(MediaStore.Audio.Media.ARTIST)
            add(MediaStore.Audio.Media.ALBUM)
            add(MediaStore.Audio.Media.ALBUM_ID)
            add(MediaStore.Audio.Media.ALBUM_ARTIST)
            add(MediaStore.Audio.Media.DURATION)
            add(MediaStore.Audio.Media.TRACK)
            add(MediaStore.Audio.Media.YEAR)
            add(MediaStore.Audio.Media.DATA)
            add(MediaStore.Audio.Media.DISPLAY_NAME)
            add(MediaStore.Audio.Media.MIME_TYPE)
            add(MediaStore.Audio.Media.SIZE)
            add(MediaStore.Audio.Media.DATE_ADDED)
            add(MediaStore.Audio.Media.DATE_MODIFIED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                add(MediaStore.Audio.Media.BITRATE)
                add(MediaStore.Audio.Media.GENRE)
                add(MediaStore.MediaColumns.GENERATION_MODIFIED)
            }
        }.toTypedArray()
        val out = ArrayList<LibraryTrackEntity>()
        context.contentResolver.query(uri, cols, if (where == null) base else "$base AND $where", args, null)?.use { c ->
            fun idx(name: String) = c.getColumnIndex(name)
            val iId = idx(MediaStore.Audio.Media._ID)
            val iTitle = idx(MediaStore.Audio.Media.TITLE)
            val iArtist = idx(MediaStore.Audio.Media.ARTIST)
            val iAlbum = idx(MediaStore.Audio.Media.ALBUM)
            val iAlbumId = idx(MediaStore.Audio.Media.ALBUM_ID)
            val iAlbumArtist = idx(MediaStore.Audio.Media.ALBUM_ARTIST)
            val iDur = idx(MediaStore.Audio.Media.DURATION)
            val iTrack = idx(MediaStore.Audio.Media.TRACK)
            val iYear = idx(MediaStore.Audio.Media.YEAR)
            val iData = idx(MediaStore.Audio.Media.DATA)
            val iName = idx(MediaStore.Audio.Media.DISPLAY_NAME)
            val iMime = idx(MediaStore.Audio.Media.MIME_TYPE)
            val iSize = idx(MediaStore.Audio.Media.SIZE)
            val iAdded = idx(MediaStore.Audio.Media.DATE_ADDED)
            val iModified = idx(MediaStore.Audio.Media.DATE_MODIFIED)
            val iBitrate = idx("bitrate")
            val iGenre = idx("genre")
            val iGeneration = idx("generation_modified")
            while (c.moveToNext()) {
                val path = c.getString(iData) ?: continue
                val fileName = c.getString(iName) ?: File(path).name
                val rawTrack = c.getInt(iTrack)
                val artist = c.getString(iArtist).clean() ?: "Unknown artist"
                out += LibraryTrackEntity(
                    path = path,
                    mediaId = c.getLong(iId),
                    title = c.getString(iTitle).clean() ?: fileName.substringBeforeLast('.'),
                    artist = artist,
                    album = c.getString(iAlbum).clean() ?: "Unknown album",
                    albumId = c.getLong(iAlbumId),
                    albumArtist = c.getString(iAlbumArtist).clean() ?: artist,
                    durationMs = c.getLong(iDur),
                    trackNumber = rawTrack % 1000,
                    discNumber = (rawTrack / 1000).coerceAtLeast(1),
                    year = c.getInt(iYear),
                    genre = if (iGenre >= 0) c.getString(iGenre).clean() ?: "" else "",
                    fileName = fileName,
                    mimeType = c.getString(iMime) ?: "audio/*",
                    sizeBytes = c.getLong(iSize),
                    bitrateKbps = if (iBitrate >= 0) (c.getLong(iBitrate) / 1000).toInt() else 0,
                    dateAdded = c.getLong(iAdded),
                    dateModified = c.getLong(iModified),
                    generation = if (iGeneration >= 0) c.getLong(iGeneration) else 0L,
                )
            }
        }
        return out
    }

    private fun String?.clean(): String? = this?.trim()?.takeIf { it.isNotEmpty() && it != "<unknown>" }

    companion object {
        private const val ASK_AGAIN_MS = 30_000L

        /**
         * A song as MediaStore has it now ([new]), with what's kept of it as it was ([old], the song at the same path): when
         * it was added, the earlier of the two, and what was read from its tags if the file hasn't changed since.
         */
        internal fun merged(new: LibraryTrackEntity, old: LibraryTrackEntity?): LibraryTrackEntity {
            if (old == null) return new
            val song = if (old.dateAdded > 0 && (new.dateAdded <= 0 || old.dateAdded < new.dateAdded)) new.copy(dateAdded = old.dateAdded) else new
            if (old.tagsReadAt == 0L || old.sizeBytes != new.sizeBytes || old.dateModified != new.dateModified) return song
            return song.copy(
                tagsReadAt = old.tagsReadAt, artistsTag = old.artistsTag, genresTag = old.genresTag, composer = old.composer, bpm = old.bpm,
                comment = old.comment, rgTrackGain = old.rgTrackGain, rgAlbumGain = old.rgAlbumGain, rgTrackPeak = old.rgTrackPeak,
                rgAlbumPeak = old.rgAlbumPeak, sampleRate = old.sampleRate, bitDepth = old.bitDepth,
            )
        }

        /** A saved row as a track. Multi-value tags read from the file give the separate artists and genres. */
        fun toTrack(e: LibraryTrackEntity): Track {
            fun values(s: String?) = s?.split('\n')?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct().orEmpty()
            val artists = values(e.artistsTag).takeIf { it.size > 1 } ?: listOf(e.artist)
            val genres = values(e.genresTag).takeIf { it.size > 1 } ?: if (e.genre.isBlank()) emptyList() else listOf(e.genre)
            return Track(
                id = e.mediaId, title = e.title, artist = e.artist, album = e.album, albumId = e.albumId, albumArtist = e.albumArtist,
                durationMs = e.durationMs, trackNumber = e.trackNumber, discNumber = e.discNumber, year = e.year, genre = e.genre,
                path = e.path, folder = e.path.substringBeforeLast('/'), fileName = e.fileName, mimeType = e.mimeType,
                sizeBytes = e.sizeBytes, bitrateKbps = e.bitrateKbps, dateAdded = e.dateAdded, dateModified = e.dateModified,
                artists = artists, genres = genres, sampleRate = e.sampleRate ?: 0, bitDepth = e.bitDepth ?: 0,
            )
        }
    }
}
