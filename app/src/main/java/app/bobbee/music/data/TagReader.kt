package app.bobbee.music.data

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import com.kyant.taglib.AudioPropertiesReadStyle
import com.kyant.taglib.TagLib
import kotlin.math.roundToInt

/**
 * Reads the tags MediaStore drops, straight from the file (through its content URI, so no all-files access is
 * needed): every value of multi-value tags (several artists or genres as separate values), composer, BPM, comment,
 * ReplayGain, the sample rate, and for FLAC and WAV the bit depth.
 */
object TagReader {
    /** Fills in a saved row with what its file's tags say. Always sets [LibraryTrackEntity.tagsReadAt], so a file is read once. */
    fun enrich(context: Context, row: LibraryTrackEntity, now: Long = System.currentTimeMillis()): LibraryTrackEntity {
        val read = runCatching { read(context, row.mediaId, headerBits = row.fileName.substringAfterLast('.').lowercase() in setOf("flac", "wav")) }.getOrNull()
            ?: return row.copy(tagsReadAt = now)
        return row.copy(
            tagsReadAt = now,
            artistsTag = read.artists.takeIf { it.size > 1 }?.joinToString("\n"),
            genresTag = read.genres.takeIf { it.size > 1 }?.joinToString("\n"),
            composer = read.composer,
            bpm = read.bpm,
            comment = read.comment,
            rgTrackGain = read.rg.trackGainDb,
            rgAlbumGain = read.rg.albumGainDb,
            rgTrackPeak = read.rg.trackPeak,
            rgAlbumPeak = read.rg.albumPeak,
            sampleRate = read.sampleRate,
            bitDepth = read.bitDepth,
            moodTag = read.moods.takeIf { it.isNotEmpty() }?.joinToString("\n"),
        )
    }

    /** Just the file's MOOD values (null if it can't be read). */
    fun readMoods(context: Context, mediaId: Long): List<String>? = runCatching { read(context, mediaId)?.moods }.getOrNull()

    private class Read(
        val artists: List<String>,
        val genres: List<String>,
        val composer: String?,
        val bpm: Int?,
        val comment: String?,
        val rg: app.bobbee.music.playback.ReplayGain,
        val sampleRate: Int?,
        val moods: List<String>,
        val bitDepth: Int? = null,
    )

    /** [headerBits]: also read the bits per sample from the file's header (FLAC and WAV; see [AudioHeader]). */
    private fun read(context: Context, mediaId: Long, headerBits: Boolean = false): Read? {
        val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, mediaId)
        return context.contentResolver.openFileDescriptor(uri, "r")?.use { file ->
            // TagLib takes ownership of the descriptor it's given (and closes it), so it gets duplicates.
            val metadata = TagLib.getMetadata(file.dup().detachFd(), false) ?: return null
            val props = runCatching { TagLib.getAudioProperties(file.dup().detachFd(), AudioPropertiesReadStyle.Fast) }.getOrNull()
            val map = metadata.propertyMap
            fun all(key: String) = map[key].orEmpty().flatMap { it.split('\u0000') }.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            fun first(key: String) = all(key).firstOrNull()
            Read(
                artists = all("ARTIST"),
                genres = all("GENRE"),
                composer = all("COMPOSER").takeIf { it.isNotEmpty() }?.joinToString(", "),
                bpm = first("BPM")?.replace(',', '.')?.toFloatOrNull()?.roundToInt()?.takeIf { it > 0 },
                comment = first("COMMENT"),
                rg = app.bobbee.music.playback.ReplayGain.fromTags(map.mapValues { (_, v) -> v.firstOrNull().orEmpty() }),
                sampleRate = props?.sampleRate?.takeIf { it > 0 },
                moods = all("MOOD"),
                bitDepth = if (headerBits) runCatching {
                    // A positional read: TagLib's duplicates share this descriptor's file offset.
                    val head = ByteArray(AudioHeader.READ)
                    val n = android.system.Os.pread(file.fileDescriptor, head, 0, head.size, 0L)
                    AudioHeader.bitsPerSample(head.copyOf(n.coerceAtLeast(0)))
                }.getOrNull()?.takeIf { it in 8..64 } else null,
            )
        }
    }
}
