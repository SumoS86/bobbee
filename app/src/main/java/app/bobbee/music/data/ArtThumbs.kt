package app.bobbee.music.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Process
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * A little picture of every album's artwork, kept in memory for as long as Bobbee runs (about 20 KB each), so a list
 * flicked through fast always has the right cover to show: the sharp one is drawn over it a moment later.
 */
object ArtThumbs {
    /** The shorter side. The shape is kept, so it's cropped just as the sharp one is. */
    const val PX = 80
    private const val MAX_BYTES = 24 * 1024 * 1024

    private val thumbs = object : LruCache<Long, ImageBitmap>(MAX_BYTES) {
        override fun sizeOf(key: Long, value: ImageBitmap) = value.width * value.height * 2
    }

    operator fun get(albumId: Long): ImageBitmap? = thumbs.get(albumId)

    /** Keeps a little copy of [bmp], unless it's see-through (the copy would show behind it). */
    fun put(albumId: Long, bmp: Bitmap) {
        if (bmp.hasAlpha()) return
        val fit = ArtDisk.fitTo(bmp, PX)
        val longest = PX * 2
        val cut = if (maxOf(fit.width, fit.height) <= longest) fit else Bitmap.createBitmap(
            fit, ((fit.width - longest) / 2).coerceAtLeast(0), ((fit.height - longest) / 2).coerceAtLeast(0),
            minOf(fit.width, longest), minOf(fit.height, longest),
        )
        val small = cut.copy(Bitmap.Config.RGB_565, false) ?: return
        thumbs.put(albumId, small.asImageBitmap())
    }

    fun forget(albumIds: Collection<Long>) = albumIds.forEach { thumbs.remove(it) }
}

/**
 * Gets every album's artwork ready while Bobbee is open, quietly in the background: its sizes for lists and tiles on
 * disk (read from the songs once, which is the slow part), and its [ArtThumbs] in memory. Scrolling then never waits for
 * a song file to be read.
 */
class ArtWarmer(private val context: Context, private val scope: CoroutineScope, private val library: StateFlow<Library>) {
    private var started = false

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    fun start() {
        if (started) return
        started = true
        scope.launch {
            library
                .map { lib -> lib.tracks.filter { it.albumId >= 0 }.distinctBy { it.albumId } }
                .distinctUntilChangedBy { tracks -> tracks.map { it.albumId } }
                .debounce(800)
                .collectLatest { tracks -> if (tracks.isNotEmpty()) warm(tracks.map { it.artKey }) }
        }
    }

    private suspend fun warm(keys: List<ArtKey>) = withContext(quiet) {
        val disk = SingletonImageLoader.get(context).diskCache ?: return@withContext
        // Tiles as well as rows, while they fit comfortably on disk.
        val tiles = keys.size * TILE_BYTES < disk.maxSize * 0.6
        for (key in keys) {
            ensureActive()
            runCatching { ready(disk, key, tiles) }
        }
    }

    private suspend fun ready(disk: DiskCache, key: ArtKey, tiles: Boolean) {
        val id = key.albumId
        if (ArtThumbs[id] == null) {
            // Decoded small straight away: the file is 256 px.
            val quick = ArtDisk.read(disk, id, ArtSizes.SMALL) { BitmapFactory.decodeFile(it.path, BitmapFactory.Options().apply { inSampleSize = 2 }) }
            if (quick != null) ArtThumbs.put(id, quick)
        }
        val wantTile = tiles && !ArtDisk.has(disk, id, ArtSizes.MEDIUM)
        if (ArtThumbs[id] != null && !wantTile) return
        if (knownMissing(disk, id)) return
        val tile = if (wantTile) ArtDisk.make(context, disk, key, ArtSizes.MEDIUM) else null
        if (!ArtDisk.has(disk, id, ArtSizes.SMALL)) {
            val small = tile?.let { ArtDisk.fitTo(it, ArtSizes.SMALL).also { s -> ArtDisk.save(disk, id, ArtSizes.SMALL, s) } }
                ?: ArtDisk.make(context, disk, key, ArtSizes.SMALL)
            if (small == null) markMissing(disk, id) else ArtThumbs.put(id, small)
        }
        // Reading a song for its picture is real work: leave room for everything else.
        delay(20)
    }

    /** Albums without artwork are only looked at again after a week (or when their songs change, see [ArtCache.forget]). */
    private fun knownMissing(disk: DiskCache, id: Long): Boolean =
        runCatching { disk.openSnapshot(ArtCache.noneKey(id)) }.getOrNull()?.use {
            System.currentTimeMillis() - it.data.toFile().lastModified() < TimeUnit.DAYS.toMillis(7)
        } ?: false

    private fun markMissing(disk: DiskCache, id: Long) {
        val editor = runCatching { disk.openEditor(ArtCache.noneKey(id)) }.getOrNull() ?: return
        runCatching {
            editor.data.toFile().writeBytes(byteArrayOf(0))
            editor.commit()
        }.onFailure { runCatching { editor.abort() } }
    }

    private companion object {
        /** About what a tile takes on disk. */
        const val TILE_BYTES = 110_000L

        val quiet = Executors.newSingleThreadExecutor { r ->
            Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                r.run()
            }, "art-warmer").apply { isDaemon = true }
        }.asCoroutineDispatcher()
    }
}
