@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package app.bobbee.music.playback

import android.content.ContentUris
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.system.Os
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.bobbee.music.data.TagWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.sin

/**
 * A song whose tags are saved while it plays plays on, wherever it's moved to ([songSources]). Needs the permissions to
 * read music and to change files (all-files access from Android 11 on).
 */
@RunWith(AndroidJUnit4::class)
class SavedWhilePlayingDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "saved-while-playing-test")
    private val song = File(dir, "steps.m4a")
    private val rate = 44_100

    private fun <T> main(block: () -> T): T = runBlocking { withContext(Dispatchers.Main) { block() } }

    @Before fun start() {
        assumeTrue("no file access", TagWriter.hasFileAccess(context))
        dir.deleteRecursively()
        dir.mkdirs()
        val made = File(context.cacheDir, "steps.m4a")
        makeSteps(made)
        made.copyTo(song)
        made.delete()
    }

    @After fun tidy() {
        dir.deleteRecursively()
        scan()
    }

    private fun scan(): Uri? {
        val done = CountDownLatch(1)
        var uri: Uri? = null
        MediaScannerConnection.scanFile(context, arrayOf(song.path), null) { _, u -> uri = u; done.countDown() }
        assertTrue("scanned", done.await(60, TimeUnit.SECONDS))
        return uri
    }

    /** Twelve seconds of sound, each with its own pitch: second n at 400 + 200n Hz. */
    private fun makeSteps(to: File) {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val muxer = MediaMuxer(to.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val info = MediaCodec.BufferInfo()
        var at = 0
        var track = -1
        var ended = false
        while (true) {
            val i = if (ended) -1 else codec.dequeueInputBuffer(10_000)
            if (i >= 0) {
                val into = codec.getInputBuffer(i)!!
                val n = minOf(into.remaining() / 2, 12 * rate - at)
                repeat(n) { into.putShort((sin(2 * PI * (400 + 200 * ((at + it) / rate)) * ((at + it) % rate) / rate) * 9_000).toInt().toShort()) }
                ended = n == 0
                codec.queueInputBuffer(i, 0, n * 2, at * 1_000_000L / rate, if (ended) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                at += n
            }
            val o = codec.dequeueOutputBuffer(info, 10_000)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                track = muxer.addTrack(codec.outputFormat)
                muxer.start()
            } else if (o >= 0) {
                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) muxer.writeSampleData(track, codec.getOutputBuffer(o)!!, info)
                codec.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        }
        codec.release()
        muxer.stop()
        muxer.release()
    }

    /** The song's files this app has open. */
    private fun openFiles(): List<String> = File("/proc/self/fd").list().orEmpty()
        .mapNotNull { runCatching { Os.readlink("/proc/self/fd/$it") }.getOrNull() }.filter { dir.name in it }

    @Test fun seeksAreStillInTheRightPlaceAfterASave() = runBlocking<Unit> {
        val id = ContentUris.parseId(scan()!!)
        val heard = ByteArrayOutputStream()
        val tee = TeeAudioProcessor(object : TeeAudioProcessor.AudioBufferSink {
            override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {}
            override fun handleBuffer(buffer: ByteBuffer) = synchronized(heard) { while (buffer.hasRemaining()) heard.write(buffer.get().toInt()) }
        })
        val renderers = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean) =
                DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(tee)).build()
        }
        val errors = ConcurrentLinkedQueue<String>()
        val player = main {
            ExoPlayer.Builder(context, renderers).setMediaSourceFactory(songSources(context)).build().apply {
                addListener(object : Player.Listener { override fun onPlayerError(error: PlaybackException) { errors += "$error: ${error.cause}" } })
                setMediaItem(MediaItem.fromUri(ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)))
                prepare()
                play()
            }
        }
        try {
            val until = System.currentTimeMillis() + 20_000
            while (main { player.currentPosition } < 1_000) {
                check(System.currentTimeMillis() < until) { "It doesn't play: $errors" }
                Thread.sleep(50)
            }
            val before = song.length()
            TagWriter.write(context, song.path, TagWriter.read(song.path)!!.copy(lyrics = "la la la\n".repeat(2_000)), keepFileDate = true).getOrThrow()
            assertTrue("the sound has moved", song.length() > before + 10_000)
            // Back and forth: what was played isn't kept, so the song is read again each time.
            for (second in listOf(5, 0, 9, 3)) {
                main { player.seekTo(second * 1_000L + 250) }
                Thread.sleep(300)
                synchronized(heard) { heard.reset() }
                // Again, so that what's heard starts right there.
                main { player.seekTo(second * 1_000L + 251) }
                Thread.sleep(1_200)
                val pcm = ByteBuffer.wrap(synchronized(heard) { heard.toByteArray() }).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                val half = rate / 2
                assertTrue("heard something", pcm.limit() >= half)
                val crossings = (1 until half).count { (pcm[it] >= 0) != (pcm[it - 1] >= 0) }
                assertEquals("pitch at second $second", 400.0 + 200 * second, crossings.toDouble(), 40.0)
            }
            assertEquals(emptyList<String>(), errors.toList())
            // The next time it's played it's the saved one.
            main { player.setMediaItem(player.currentMediaItem!!); player.prepare() }
            Thread.sleep(1_000)
            assertEquals(emptyList<String>(), openFiles().filter { "deleted" in it })
        } finally {
            main { player.release() }
        }
        val until = System.currentTimeMillis() + 5_000
        while (openFiles().isNotEmpty() && System.currentTimeMillis() < until) Thread.sleep(50)
        assertEquals("left open", emptyList<String>(), openFiles())
    }
}
