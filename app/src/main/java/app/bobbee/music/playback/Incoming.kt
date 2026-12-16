package app.bobbee.music.playback

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import app.bobbee.music.data.HistoryRepository
import app.bobbee.music.data.Keeping
import app.bobbee.music.data.Library
import app.bobbee.music.data.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Audio files and playlists that other apps open with Bobbee ("Open with", a file manager, a chat app's attachment)
 * or share to it. A file that's in the library plays as that song. One that isn't plays as it is, kept out of the
 * library and History. A playlist plays the songs of it that are in the library, and can then be saved.
 */
class Incoming(
    private val context: Context,
    private val scope: CoroutineScope,
    private val library: StateFlow<Library>,
    private val player: PlayerHub,
    private val keeping: Keeping,
    private val history: HistoryRepository,
) {
    /** A line to show after opening something; [playlist] offers to save what was opened as a playlist. */
    data class Note(val message: String, val playlist: Pair<String, List<Track>>? = null)

    private val _notes = MutableSharedFlow<Note>(extraBufferCapacity = 4)
    val notes: SharedFlow<Note> = _notes

    /** Whether [intent] is something to play, from another app. */
    fun accepts(intent: Intent?): Boolean = intent != null && uris(intent).isNotEmpty()

    fun handle(intent: Intent) {
        val uris = uris(intent)
        if (uris.isEmpty()) return
        val type = intent.type
        scope.launch {
            // Opened while Bobbee wasn't running: give the saved library a moment to load, so files in it are found.
            val lib = withTimeoutOrNull(3_000) { library.first { !it.isEmpty } } ?: library.value
            if (uris.size == 1 && isPlaylist(uris[0], type)) {
                openPlaylist(uris[0], lib)
                return@launch
            }
            val tracks = withContext(Dispatchers.IO) { uris.filterNot { isPlaylist(it, null) }.mapNotNull { find(it, lib) ?: temporary(it, type) } }
            if (tracks.isEmpty()) {
                _notes.tryEmit(Note("Bobbee couldn't open that"))
                return@launch
            }
            player.playTracks(tracks)
        }
    }

    private suspend fun openPlaylist(uri: Uri, lib: Library) {
        val (name, tracks) = keeping.importM3u(uri, lib).getOrNull() ?: run {
            _notes.tryEmit(Note("Bobbee couldn't read that playlist"))
            return
        }
        if (tracks.isEmpty()) {
            _notes.tryEmit(Note("None of the songs in “$name” are in your library"))
            return
        }
        player.playTracks(tracks)
        _notes.tryEmit(Note("Playing “$name”", playlist = name to tracks))
    }

    /** Saves a playlist that was opened (the "Save" on its note). */
    fun save(playlist: Pair<String, List<Track>>) = history.createPlaylist(playlist.first, playlist.second.map { it.path })

    private fun uris(intent: Intent): List<Uri> = when (intent.action) {
        Intent.ACTION_VIEW -> listOfNotNull(intent.data)
        Intent.ACTION_SEND -> listOfNotNull(stream(intent))
        Intent.ACTION_SEND_MULTIPLE -> streams(intent)
        else -> emptyList()
    }.filter { it.scheme == "content" || it.scheme == "file" }

    @Suppress("DEPRECATION")
    private fun stream(intent: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else intent.getParcelableExtra(Intent.EXTRA_STREAM)

    @Suppress("DEPRECATION")
    private fun streams(intent: Intent): List<Uri> =
        (if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)).orEmpty()

    private fun isPlaylist(uri: Uri, type: String?): Boolean {
        val mime = (type ?: runCatching { context.contentResolver.getType(uri) }.getOrNull()).orEmpty().lowercase()
        if ("mpegurl" in mime) return true
        val name = (displayName(uri) ?: uri.lastPathSegment).orEmpty().lowercase()
        return name.endsWith(".m3u") || name.endsWith(".m3u8")
    }

    /** The library's song for [uri]: by MediaStore id, by file path, or by name and size. */
    private fun find(uri: Uri, lib: Library): Track? {
        if (uri.scheme == "file") return uri.path?.let { lib.byPath[it] }
        if (uri.authority == MediaStore.AUTHORITY) {
            val id = runCatching { ContentUris.parseId(uri) }.getOrNull()
            if (id != null && id >= 0) lib.tracks.firstOrNull { it.id == id }?.let { return it }
        }
        if (uri.authority == "com.android.externalstorage.documents" && runCatching { DocumentsContract.isDocumentUri(context, uri) }.getOrDefault(false)) {
            // "primary:Music/song.flac", or "1A2B-3C4D:Music/song.flac" on an SD card.
            val doc = DocumentsContract.getDocumentId(uri)
            val volume = doc.substringBefore(':')
            val rel = doc.substringAfter(':', "")
            val root = if (volume.equals("primary", ignoreCase = true)) "/storage/emulated/0" else "/storage/$volume"
            lib.byPath["$root/$rel"]?.let { return it }
        }
        val name = displayName(uri) ?: return null
        val size = size(uri)
        return lib.tracks.firstOrNull { it.fileName == name && (size == null || it.sizeBytes == size) }
    }

    /** A song that isn't in the library, played from [uri] as it is, with what its tags say. */
    private fun temporary(uri: Uri, type: String?): Track? {
        val name = displayName(uri) ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Audio"
        val mime = (type?.takeIf { it.startsWith("audio/") } ?: runCatching { context.contentResolver.getType(uri) }.getOrNull()).orEmpty()
        val r = MediaMetadataRetriever()
        val readable = runCatching { r.setDataSource(context, uri) }.isSuccess
        fun tag(key: Int) = if (readable) runCatching { r.extractMetadata(key) }.getOrNull()?.takeIf { it.isNotBlank() } else null
        // Something that isn't audio at all (a shared image, say) has no duration and no audio track.
        if (readable && tag(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == null && !mime.startsWith("audio/")) {
            r.release()
            return null
        }
        val artist = tag(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: "Unknown artist"
        val track = Track(
            id = -1, title = tag(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: name.substringBeforeLast('.'), artist = artist,
            album = tag(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty(), albumId = -1,
            albumArtist = tag(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST) ?: artist,
            durationMs = tag(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L,
            trackNumber = 0, discNumber = 1, year = 0, genre = "", path = uri.toString(), folder = "", fileName = name,
            mimeType = mime, sizeBytes = size(uri) ?: 0L,
            bitrateKbps = (tag(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0) / 1000,
            dateAdded = 0, dateModified = 0,
        )
        r.release()
        return track
    }

    private fun displayName(uri: Uri): String? = if (uri.scheme == "file") uri.lastPathSegment else
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()

    private fun size(uri: Uri): Long? = if (uri.scheme == "file") uri.path?.let { java.io.File(it).length() } else
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null }
        }.getOrNull()
}
