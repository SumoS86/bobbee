@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package app.bobbee.music.playback

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.system.ErrnoException
import android.system.Os
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.WrappingMediaSource
import androidx.media3.exoplayer.upstream.Allocator
import java.io.FileNotFoundException
import java.io.IOException

/**
 * Where a player gets its songs: as Media3 does it, but a song is opened once and read from that until the player is done
 * with it. Saving a song's tags puts a new file in its place, with the sound further along in it or less far. Media3
 * opens a song again for each seek, and read the new file where the old one had the sound: after a save, an M4A was
 * silent from the next seek to its end. Anything but a song of the library is read through [others]. Each player needs
 * its own.
 */
internal fun songSources(context: Context, others: DataSource.Factory = DefaultDataSource.Factory(context)): MediaSource.Factory {
    val files = SongFiles(context, others)
    val media = DefaultMediaSourceFactory(files)
    return object : MediaSource.Factory by media {
        override fun createMediaSource(mediaItem: MediaItem): MediaSource = SongSource(files, media.createMediaSource(mediaItem))
    }
}

private class SongSource(private val files: SongFiles, song: MediaSource) : WrappingMediaSource(song) {
    private val open = HashMap<MediaPeriod, SongFile>()

    override fun createPeriod(id: MediaSource.MediaPeriodId, allocator: Allocator, startPositionUs: Long): MediaPeriod {
        files.made = null
        val period = super.createPeriod(id, allocator, startPositionUs)
        files.made?.let { open[period] = it }
        return period
    }

    override fun releasePeriod(mediaPeriod: MediaPeriod) {
        super.releasePeriod(mediaPeriod)
        open.remove(mediaPeriod)?.release()
    }
}

private class SongFiles(private val context: Context, private val others: DataSource.Factory) : DataSource.Factory {
    /** The last one made. Media3 makes one as it creates a period, and a player creates all of those on one thread. */
    var made: SongFile? = null

    override fun createDataSource(): DataSource = SongFile(context, others.createDataSource()).also { made = it }
}

/** A song of the library, opened at most once until [release], or anything else, read by [others]. */
private class SongFile(private val context: Context, private val others: DataSource) : BaseDataSource(false) {
    @Volatile private var file: ParcelFileDescriptor? = null
    private var uri: Uri? = null
    private var other = false
    private var at = 0L
    private var left = 0L
    private var started = false
    private var opened = false
    private var released = false

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        other = dataSpec.uri.scheme != ContentResolver.SCHEME_CONTENT || dataSpec.uri.authority != MediaStore.AUTHORITY
        if (other) return others.open(dataSpec)
        transferInitializing(dataSpec)
        synchronized(this) { opened = true }
        val size = reading {
            val f = file ?: context.contentResolver.openFileDescriptor(dataSpec.uri, "r")?.also { file = it }
            Os.fstat((f ?: throw FileNotFoundException("Can't open ${dataSpec.uri}")).fileDescriptor).st_size
        }
        at = dataSpec.position
        left = size - at
        if (left < 0) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        if (dataSpec.length != C.LENGTH_UNSET.toLong()) left = minOf(left, dataSpec.length)
        started = true
        transferStarted(dataSpec)
        return if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length else left
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (other) return others.read(buffer, offset, length)
        if (length == 0) return 0
        if (left == 0L) return C.RESULT_END_OF_INPUT
        // At a place of its own: the file's isn't moved, and an interrupted read doesn't close it.
        val n = reading { Os.pread(file!!.fileDescriptor, buffer, offset, minOf(left, length.toLong()).toInt(), at) }
        if (n <= 0) return C.RESULT_END_OF_INPUT
        at += n
        left -= n
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri? = if (other) others.uri else uri

    override fun getResponseHeaders(): Map<String, List<String>> = if (other) others.responseHeaders else emptyMap()

    override fun close() {
        uri = null
        if (other) return others.close()
        if (started) {
            started = false
            transferEnded()
        }
        synchronized(this) {
            opened = false
            if (released) shut()
        }
    }

    /** The player is done with the song. It may still be reading it on another thread, which then closes it. */
    fun release() = synchronized(this) {
        released = true
        if (!opened) shut()
    }

    private fun shut() {
        runCatching { file?.close() }
        file = null
    }

    /** With the errors Media3's own gives (see [PlayFailures]). */
    private inline fun <T> reading(block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        throw DataSourceException(e, if (e is FileNotFoundException) PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND else PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
    } catch (e: ErrnoException) {
        throw DataSourceException(e, PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
    }
}
