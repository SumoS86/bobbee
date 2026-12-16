package app.bobbee.music.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.flac.FlacTag
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Tags and covers written into real files on a device, where desktop-Java classes jaudiotagger sometimes reaches for
 * (javax.imageio, for FLAC and Ogg covers) aren't there. The files are tiny ones made with ffmpeg, in the test's assets.
 */
@RunWith(AndroidJUnit4::class)
class TagWriterDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val formats = listOf("tiny.flac", "tiny.ogg", "tiny.mp3", "tiny.m4a")

    private fun copy(name: String): File {
        val f = File(context.cacheDir, "tag-writer-test/$name")
        f.parentFile!!.mkdirs()
        InstrumentationRegistry.getInstrumentation().context.assets.open("tags/$name").use { i -> f.outputStream().use { i.copyTo(it) } }
        return f
    }

    private fun jpeg(w: Int, h: Int, color: Int): ArtworkData {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        return ArtworkData(ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray(), "image/jpeg")
    }

    @Test fun aCoverAndTagsSaveInEveryFormat() = runBlocking {
        for (name in formats) {
            val f = copy(name)
            val art = jpeg(64, 48, Color.RED)
            val r = TagWriter.write(context, f.path, TagFields(title = "EditA", artist = "Someone"), keepFileDate = false, ArtworkChange.Set(art))
            assertTrue("$name: ${r.exceptionOrNull()}", r.isSuccess)
            assertEquals("$name: title", "EditA", TagWriter.read(f.path)?.title)
            assertArrayEquals("$name: cover", art.bytes, TagWriter.readArtwork(f.path)?.bytes)
        }
    }

    /** FLAC's picture block says how big the picture is; it's filled in from the image, as jaudiotagger can't measure it here. */
    @Test fun aFlacCoverKnowsItsSize() = runBlocking {
        val f = copy("tiny.flac")
        TagWriter.write(context, f.path, TagFields(title = "Sized"), keepFileDate = false, ArtworkChange.Set(jpeg(64, 48, Color.BLUE))).getOrThrow()
        val picture = (AudioFileIO.read(f).tag as FlacTag).images.single()
        assertEquals(64 to 48, picture.width to picture.height)
        assertEquals(3, picture.pictureType)
    }

    /**
     * Each kind of edit to a file that has a cover (a new cover, the cover taken off, only the title changed), then Undo,
     * in every format: Undo puts the cover back as well, so it goes through the same cover writing.
     */
    @Test fun eachEditOfAFileWithACoverCanBeUndone() = runBlocking {
        val edits = listOf<Pair<String, (ArtworkData) -> ArtworkChange>>(
            "new cover" to { _ -> ArtworkChange.Set(jpeg(16, 16, Color.RED)) },
            "cover removed" to { _ -> ArtworkChange.Remove },
            "title only" to { _ -> ArtworkChange.Keep },
        )
        for (name in formats) for ((edit, change) in edits) {
            val what = "$name, $edit"
            val f = copy(name)
            val old = jpeg(32, 32, Color.GREEN)
            TagWriter.write(context, f.path, TagFields(title = "Before"), keepFileDate = false, ArtworkChange.Set(old)).getOrThrow()
            val r = TagWriter.writeForUndo(context, f.path, TagFields(title = "After"), keepFileDate = false, change(old))
            assertTrue("$what: ${r.exceptionOrNull()}", r.isSuccess)
            val saved = r.getOrThrow()
            assertTrue(what, saved.canUndo)
            assertEquals("$what: after", "After", TagWriter.read(f.path)?.title)
            assertEquals("$what: undo", Result.success<Long?>(0L), TagWriter.undo(context, saved, keepFileDate = false))
            assertEquals("$what: title back", "Before", TagWriter.read(f.path)?.title)
            assertArrayEquals("$what: cover back", old.bytes, TagWriter.readArtwork(f.path)?.bytes)
        }
    }

    /** An MP3 with a big cover first and its sizes written as another version of tag has them: the library alone sees none of it. */
    @Test fun anOddMp3sCoverAndTagsComeBackWithUndo() = runBlocking {
        val art = jpeg(600, 600, Color.CYAN).let { ArtworkData(it.bytes + ByteArray(20_000), it.mimeType) }
        fun sevenBits(n: Int) = byteArrayOf((n shr 21 and 127).toByte(), (n shr 14 and 127).toByte(), (n shr 7 and 127).toByte(), (n and 127).toByte())
        fun frame(id: String, body: ByteArray) = id.toByteArray() + sevenBits(body.size) + ByteArray(2) + body
        val frames = frame("APIC", byteArrayOf(0) + "image/jpeg\u0000".toByteArray() + byteArrayOf(3, 0) + art.bytes) +
            frame("TIT2", "\u0000Greensleeves".toByteArray()) + frame("TPE1", "\u0000Trad.".toByteArray()) + frame("TRCK", "\u0000A1".toByteArray())
        val f = copy("tiny.mp3")
        val sound = f.readBytes().let { b -> b.drop(10 + (6..9).fold(0) { n, i -> (n shl 7) or b[i].toInt() }) }.toByteArray()
        f.writeBytes("ID3".toByteArray() + byteArrayOf(3, 0, 0) + sevenBits(frames.size) + frames + sound)
        val shown = TagWriter.show(f.path)!!
        assertEquals(TagFields(title = "Greensleeves", artist = "Trad."), shown.fields)
        assertEquals(setOf(FieldKey.TRACK), shown.unseen)
        val edits = listOf(
            TagWriter.writeForUndo(context, f.path, shown.fields.copy(album = "Airs", track = "1"), keepFileDate = false).getOrThrow(),
            TagWriter.writeForUndo(context, f.path, shown.fields.copy(album = "Airs", track = "1"), keepFileDate = false, ArtworkChange.Set(jpeg(16, 16, Color.RED))).getOrThrow(),
        )
        TagWriter.edit(context, f.path) { tag -> TagWriter.set(tag, FieldKey.MOOD, "calm"); true }.getOrThrow()
        for (e in edits.reversed()) assertEquals(Result.success<Long?>(0L), TagWriter.undo(context, e, keepFileDate = false))
        assertEquals(shown.fields to shown.unseen, TagWriter.show(f.path)!!.let { it.fields to it.unseen })
        assertArrayEquals(art.bytes, TagWriter.readArtwork(f.path)?.bytes)
        assertEquals(listOf("calm"), AudioFileIO.read(f).tag.getAll(FieldKey.MOOD))
    }

    /** "Keep the file's date": after the save, the file has its old date again and nothing is left in the note of dates. */
    @Test fun aKeptDateStaysAndTheNoteClears() = runBlocking {
        val f = copy("tiny.mp3")
        val old = 1_577_836_800_000L // 1 January 2020
        f.setLastModified(old)
        TagWriter.write(context, f.path, TagFields(title = "Dated"), keepFileDate = true).getOrThrow()
        assertEquals("Dated", TagWriter.read(f.path)?.title)
        assertEquals(old / 1000, f.lastModified() / 1000)
        assertTrue(DateJournal.entries(context.filesDir).isEmpty())
    }

    /** Stopped between the scan with today's date and putting the old one back: the next start puts it back. */
    @Test fun anEditStoppedBeforeItsDateWentBackIsPutRightAtTheNextStart() = runBlocking {
        val f = copy("tiny.flac")
        val old = 1_577_836_800_000L
        f.setLastModified(old)
        TagWriter.beforeDatesBack = { throw IllegalStateException("stopped here") }
        try {
            runCatching { TagWriter.write(context, f.path, TagFields(title = "Stopped"), keepFileDate = true) }
        } finally {
            TagWriter.beforeDatesBack = null
        }
        assertTrue("today's date, for now", f.lastModified() / 1000 > old / 1000 + 86_400)
        assertEquals(mapOf(f.path to old), DateJournal.entries(context.filesDir))
        // The next start: a new run of the app.
        DateJournal.newRun()
        TagWriter.replayDates(context)
        assertEquals(old / 1000, f.lastModified() / 1000)
        assertTrue(DateJournal.entries(context.filesDir).isEmpty())
    }

    /**
     * Writes to a file a tag save hasn't settled yet: a vibe (written straight away) and lyrics (settled after the save)
     * keep the file's old date, not the save's today's, and the save's note stays until the save has settled.
     */
    @Test fun writesBeforeASaveSettlesKeepTheOldDate() = runBlocking {
        val f = copy("tiny.mp3")
        val old = 1_577_836_800_000L
        f.setLastModified(old)
        val saved = TagWriter.writeForUndo(context, f.path, TagFields(title = "Saved"), keepFileDate = true).getOrThrow()
        assertEquals(old, saved.date)
        TagWriter.edit(context, f.path) { tag -> tag.setField(FieldKey.COMMENT, "a vibe"); true }.getOrThrow()
        assertEquals("the vibe puts the old date back", old / 1000, f.lastModified() / 1000)
        assertEquals("the save's note stays for the save", mapOf(f.path to old), DateJournal.entries(context.filesDir))
        val lyrics = TagWriter.writeForUndo(context, f.path, TagFields(title = "Saved", lyrics = "la la"), keepFileDate = true).getOrThrow()
        assertEquals("the lyrics keep the noted date", old, lyrics.date)
        TagWriter.settle(context, listOf(f.path to saved.date))
        assertEquals("the lyrics' note stays for them", mapOf(f.path to old), DateJournal.entries(context.filesDir))
        TagWriter.settle(context, listOf(f.path to lyrics.date))
        assertEquals(old / 1000, f.lastModified() / 1000)
        assertTrue(DateJournal.entries(context.filesDir).isEmpty())
    }

    /** A cover can be taken off, in every format. */
    @Test fun aCoverCanBeRemoved() = runBlocking {
        for (name in formats) {
            val f = copy(name)
            TagWriter.write(context, f.path, TagFields(title = "With"), keepFileDate = false, ArtworkChange.Set(jpeg(8, 8, Color.RED))).getOrThrow()
            TagWriter.write(context, f.path, TagFields(title = "Without"), keepFileDate = false, ArtworkChange.Remove).getOrThrow()
            assertNull(name, TagWriter.readArtwork(f.path))
        }
    }
}
