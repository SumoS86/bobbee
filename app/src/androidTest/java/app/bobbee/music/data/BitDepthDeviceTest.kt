package app.bobbee.music.data

import android.content.Context
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** A real FLAC's bit depth, read through TagReader as a scan does. Needs /sdcard/Music/Test/t24.flac (24-bit/96 kHz). */
@RunWith(AndroidJUnit4::class)
class BitDepthDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun flacBitDepthAndSampleRate() {
        val id = context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Audio.Media._ID),
            "${MediaStore.Audio.Media.DATA} LIKE ?", arrayOf("%/Music/Test/t24.flac"), null,
        )?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }
        assumeTrue("t24.flac isn't on this device", id != null)
        val row = LibraryTrackEntity(
            path = "/storage/emulated/0/Music/Test/t24.flac", mediaId = id!!, title = "t24", artist = "", album = "", albumId = 0,
            albumArtist = "", durationMs = 1000, trackNumber = 0, discNumber = 0, year = 0, genre = "", fileName = "t24.flac",
            mimeType = "audio/flac", sizeBytes = 0, bitrateKbps = 0, dateAdded = 0, dateModified = 0, generation = 0,
        )
        val read = TagReader.enrich(context, row)
        assertEquals(24, read.bitDepth)
        assertEquals(96_000, read.sampleRate)
    }
}
