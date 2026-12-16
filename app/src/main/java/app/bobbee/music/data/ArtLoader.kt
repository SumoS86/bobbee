package app.bobbee.music.data

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.disk.DiskCache
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.key.Keyer
import coil3.request.Options
import java.io.File

/** Coil request data for a track's artwork. Keyed by album so a whole album shares one cached image. */
data class ArtKey(val trackUri: Uri, val albumId: Long, val path: String)

val Track.artKey: ArtKey get() = ArtKey(uri, albumId, path)

/**
 * Finds artwork for a track: the MediaStore album thumbnail first, then the picture embedded in the file,
 * then a cover.jpg / folder.jpg next to it (only readable with all-files access).
 */
object ArtLoader {
    private val missing = LruCache<Long, Boolean>(512)

    fun load(context: Context, key: ArtKey, sizePx: Int): Bitmap? {
        if (missing.get(key.albumId) == true) return null
        val bmp = fromAlbum(context, key.albumId, sizePx)
            ?: fromEmbedded(context, key.trackUri, sizePx)
            ?: fromFolder(key.path, sizePx)
        if (bmp == null) missing.put(key.albumId, true)
        return bmp
    }

    fun forget(albumId: Long) = missing.remove(albumId)

    private fun fromAlbum(context: Context, albumId: Long, sizePx: Int): Bitmap? = runCatching {
        val uri = ContentUris.withAppendedId(MediaStore.Audio.Albums.EXTERNAL_CONTENT_URI, albumId)
        context.contentResolver.loadThumbnail(uri, Size(sizePx, sizePx), null)
    }.getOrNull()

    private fun fromEmbedded(context: Context, uri: Uri, sizePx: Int): Bitmap? = runCatching {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            r.embeddedPicture?.let { decodeSampled(it, sizePx) }
        } finally {
            r.release()
        }
    }.getOrNull()

    private fun fromFolder(path: String, sizePx: Int): Bitmap? = runCatching {
        val dir = File(path).parentFile ?: return null
        val names = listOf("cover.jpg", "cover.png", "folder.jpg", "folder.png", "front.jpg", "album.jpg")
        val f = names.map { File(dir, it) }.firstOrNull { it.canRead() } ?: return null
        decodeSampled(f.readBytes(), sizePx)
    }.getOrNull()

    private fun decodeSampled(bytes: ByteArray, sizePx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= sizePx && bounds.outHeight / (sample * 2) >= sizePx) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}

/**
 * Artwork is decoded at one of three sizes, whatever size it's drawn at, so every list shares one copy per album,
 * bigger tiles another and the player a third, instead of each size decoding its own (and a small copy failing to
 * satisfy a bigger request, which looked like the art reloading).
 */
object ArtSizes {
    const val SMALL = 256

    /** Two album tiles side by side on a sharp phone (643 px each at 560 dpi) fit this one; at LARGE only a dozen fitted in memory. */
    const val MEDIUM = 640
    const val LARGE = 1024
    val all = listOf(SMALL, MEDIUM, LARGE)

    /** The smallest size that's enough for [px]. A tenth short is enough: it can't be seen, and the next size up is far bigger. */
    fun tierFor(px: Int): Int = all.firstOrNull { px <= it * 1.1f } ?: LARGE
}

/** The larger side a request asks for, in pixels (512 when it doesn't say). */
private fun Options.requestedPx(): Int {
    val w = (size.width as? coil3.size.Dimension.Pixels)?.px
    val h = (size.height as? coil3.size.Dimension.Pixels)?.px
    return maxOf(w ?: 0, h ?: 0).takeIf { it > 0 } ?: 512
}

/** The cache key for an album's artwork at one size, in memory and on disk. */
object ArtCache {
    fun key(albumId: Long, tier: Int) = "art:$albumId:$tier"

    /** Marks an album found to have no artwork (see [ArtWarmer]). */
    fun noneKey(albumId: Long) = "art:$albumId:none"

    /**
     * Drops the cached artwork of [albumIds] (memory and disk, every size), for when a song's artwork may have changed:
     * after editing tags, or when a rescan finds changed files.
     */
    fun forget(context: Context, albumIds: Collection<Long>) {
        if (albumIds.isEmpty()) return
        val loader = coil3.SingletonImageLoader.get(context)
        val ids = albumIds.toHashSet()
        loader.memoryCache?.let { mc ->
            mc.keys.filter { k -> k.key.startsWith("art:") && k.key.split(':').getOrNull(1)?.toLongOrNull() in ids }.forEach { mc.remove(it) }
        }
        ArtThumbs.forget(albumIds)
        for (id in albumIds) {
            ArtLoader.forget(id)
            ArtSizes.all.forEach { runCatching { loader.diskCache?.remove(key(id, it)) } }
            runCatching { loader.diskCache?.remove(noneKey(id)) }
        }
    }

    /**
     * A track's artwork at [px] through the app's image loader (so it's cached), or null if it has none. It's a
     * hardware bitmap, already in GPU memory: fine to draw, but use [readable] to read its pixels.
     */
    suspend fun bitmap(context: Context, key: ArtKey, px: Int): Bitmap? {
        if (key.albumId < 0) return null
        // Inexact: the copy already in memory at its size tier will do.
        val request = coil3.request.ImageRequest.Builder(context).data(key).size(px).precision(coil3.size.Precision.INEXACT).build()
        val result = coil3.SingletonImageLoader.get(context).execute(request)
        return (result as? coil3.request.SuccessResult)?.image?.let { (it as? coil3.BitmapImage)?.bitmap }
    }

    /**
     * A track's artwork at [px] as pixels to read (for colours) or to send elsewhere (the notification, the widget), or
     * null if it has none. Decoded from the copy on disk: reading [bitmap]'s back from GPU memory takes megabytes of it at
     * the very moment a new song is fading in, enough to push out layers that are then made again, late.
     */
    suspend fun pixels(context: Context, key: ArtKey, px: Int): Bitmap? {
        if (key.albumId < 0) return null
        val kept = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            coil3.SingletonImageLoader.get(context).diskCache?.let { d ->
                ArtDisk.read(d, key.albumId, ArtSizes.tierFor(px)) { BitmapFactory.decodeFile(it.path) }
            }
        }
        return kept ?: bitmap(context, key, px)?.let(::readable)
    }
}

/** A copy of [bmp] whose pixels can be read (for colours) or sent elsewhere (the notification), if it's a hardware bitmap. */
fun readable(bmp: Bitmap): Bitmap = if (bmp.config == Bitmap.Config.HARDWARE) bmp.copy(Bitmap.Config.ARGB_8888, false) ?: bmp else bmp

class ArtKeyer : Keyer<ArtKey> {
    override fun key(data: ArtKey, options: Options): String = ArtCache.key(data.albumId, ArtSizes.tierFor(options.requestedPx()))
}

/** Set on requests made ahead of scrolling, which wait behind what's on screen. */
val ArtAhead = coil3.Extras.Key(default = false)

/**
 * Artwork kept on disk between runs, by album and size: reading it, and making a size from a bigger one or from the
 * song. Only a few are decoded at once, so while flicking through a list the ones that have already gone by are dropped
 * before they start instead of holding up the ones on screen.
 */
object ArtDisk {
    val onScreen: kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.IO.limitedParallelism(4)
    val ahead: kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.IO.limitedParallelism(2)

    private fun open(disk: DiskCache, key: String) = runCatching { disk.openSnapshot(key) }.getOrNull()

    fun has(disk: DiskCache, albumId: Long, tier: Int): Boolean = open(disk, ArtCache.key(albumId, tier))?.use { true } ?: false

    fun <T> read(disk: DiskCache, albumId: Long, tier: Int, decode: (File) -> T?): T? =
        open(disk, ArtCache.key(albumId, tier))?.use { decode(it.data.toFile()) }

    fun save(disk: DiskCache, albumId: Long, tier: Int, bmp: Bitmap) {
        val editor = runCatching { disk.openEditor(ArtCache.key(albumId, tier)) }.getOrNull() ?: return
        runCatching {
            java.io.FileOutputStream(editor.data.toFile()).use { out ->
                if (bmp.hasAlpha()) bmp.compress(Bitmap.CompressFormat.PNG, 100, out) else bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
            }
            editor.commit()
        }.onFailure { runCatching { editor.abort() } }
    }

    /** The album's artwork at [tier], made from a bigger size on disk if there is one, otherwise read from the song; and saved. */
    fun make(context: Context, disk: DiskCache?, key: ArtKey, tier: Int): Bitmap? {
        val bigger = disk?.let { d ->
            ArtSizes.all.filter { it > tier }.firstNotNullOfOrNull { t -> read(d, key.albumId, t) { BitmapFactory.decodeFile(it.path) } }
        }
        val bmp = (bigger ?: ArtLoader.load(context, key, tier))?.let { fitTo(it, tier) } ?: return null
        disk?.let { save(it, key.albumId, tier, bmp) }
        return bmp
    }

    /**
     * No bigger than the size needs: the shorter side brought down to [tier] (covers are cropped to squares, so the
     * shorter side is what's shown). MediaStore often returns the full 1280×720 or 1400×1400 picture.
     */
    fun fitTo(bmp: Bitmap, tier: Int): Bitmap {
        val short = minOf(bmp.width, bmp.height)
        if (short <= tier) return bmp
        val k = tier.toFloat() / short
        return Bitmap.createScaledBitmap(bmp, (bmp.width * k).toInt().coerceAtLeast(1), (bmp.height * k).toInt().coerceAtLeast(1), true)
    }
}

/**
 * Loads artwork at its size tier: from the disk cache when it's there (a quick file read), otherwise from a bigger copy
 * there, MediaStore, the file's tags or the folder (slow, especially the tags), saving the result for next time.
 */
class ArtFetcher(
    private val key: ArtKey,
    private val options: Options,
    private val context: Context,
    private val imageLoader: ImageLoader,
) : Fetcher {
    override suspend fun fetch(): FetchResult? =
        kotlinx.coroutines.withContext(if (options.extras[ArtAhead] == true) ArtDisk.ahead else ArtDisk.onScreen) {
            val tier = ArtSizes.tierFor(options.requestedPx())
            val disk = imageLoader.diskCache
            // Straight into GPU memory: drawing it never has to upload it (that took up to 17 ms a frame).
            val kept = disk?.let { d ->
                ArtDisk.read(d, key.albumId, tier) {
                    BitmapFactory.decodeFile(it.path, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.HARDWARE })
                }
            }
            if (kept != null) return@withContext result(kept)
            val bmp = ArtDisk.make(context, disk, key, tier) ?: throw NoArtworkException()
            result(bmp.copy(Bitmap.Config.HARDWARE, false) ?: bmp)
        }

    // Never "sampled", which would have Coil load it again for anything over a pixel bigger than it (as a 643 px tile is):
    // the key says which tier it is, and every request with that key gets this same picture.
    private fun result(bmp: Bitmap) = ImageFetchResult(image = bmp.asImage(), isSampled = false, dataSource = DataSource.DISK)

    class Factory(private val context: Context) : Fetcher.Factory<ArtKey> {
        override fun create(data: ArtKey, options: Options, imageLoader: ImageLoader): Fetcher = ArtFetcher(data, options, context, imageLoader)
    }
}

class NoArtworkException : RuntimeException("No artwork")
