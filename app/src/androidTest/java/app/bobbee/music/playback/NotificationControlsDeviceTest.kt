package app.bobbee.music.playback

import android.content.ComponentName
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.bobbee.music.BobbeeApp
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The notification's Like, Shuffle and Repeat buttons, sent the way the notification and lock screen send them. */
@RunWith(AndroidJUnit4::class)
class NotificationControlsDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val graph get() = (context.applicationContext as BobbeeApp).graph
    private val thread = HandlerThread("controls").apply { start() }
    private val handler = Handler(thread.looper)
    private lateinit var browser: MediaBrowser

    private fun <T> on(block: () -> T): T {
        val result = CompletableFuture<T>()
        handler.post { runCatching(block).fold(result::complete, result::completeExceptionally) }
        return result.get(20, TimeUnit.SECONDS)
    }

    private fun waitFor(condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 10_000
        while (!condition()) {
            check(System.currentTimeMillis() < until) { "Timed out" }
            Thread.sleep(100)
        }
    }

    @Before fun connect() {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        browser = on { MediaBrowser.Builder(context, token).setApplicationLooper(thread.looper).buildAsync() }.get(20, TimeUnit.SECONDS)
        val album = on { browser.getChildren("albums", 0, 50, null) }.get(20, TimeUnit.SECONDS).value!!.first()
        val song = on { browser.getChildren(album.mediaId, 0, 50, null) }.get(20, TimeUnit.SECONDS).value!!.first()
        on { browser.setMediaItem(MediaItem.Builder().setMediaId(song.mediaId).build()); browser.prepare() }
        // The queue just set, not whatever an earlier test left playing.
        waitFor { graph.player.state.value.current?.title == song.mediaMetadata.title.toString() }
    }

    @After fun disconnect() {
        on { browser.pause(); browser.release() }
        thread.quitSafely()
    }

    private fun send(action: String) {
        val r = on { browser.sendCustomCommand(SessionCommand(action, Bundle.EMPTY), Bundle.EMPTY) }.get(20, TimeUnit.SECONDS)
        assertEquals(SessionResult.RESULT_SUCCESS, r.resultCode)
    }

    private fun names() = on { browser.mediaButtonPreferences.map { it.displayName.toString() } }

    @Test fun likeShuffleAndRepeatWork() {
        val path = graph.player.state.value.current!!.path
        val wasLiked = graph.history.meta.value[path]?.liked == true
        // The default pair: like and shuffle.
        waitFor { names().any { it == "Favourite" || it == "In favourites" } && names().any { it.startsWith("Shuffle") } }

        send(NotificationControls.LIKE)
        waitFor { (graph.history.meta.value[path]?.liked == true) != wasLiked }
        waitFor { names().contains(if (wasLiked) "Favourite" else "In favourites") }
        send(NotificationControls.LIKE)
        waitFor { (graph.history.meta.value[path]?.liked == true) == wasLiked }

        val wasShuffled = graph.player.state.value.shuffled
        send(NotificationControls.SHUFFLE)
        waitFor { graph.player.state.value.shuffled != wasShuffled }
        send(NotificationControls.SHUFFLE)
        waitFor { graph.player.state.value.shuffled == wasShuffled }

        val repeat = graph.player.state.value.repeatMode
        send(NotificationControls.REPEAT)
        waitFor { graph.player.state.value.repeatMode != repeat }
        repeat(2) { send(NotificationControls.REPEAT) } // off → all → one → off
        waitFor { graph.player.state.value.repeatMode == repeat }
        assertTrue(names().isNotEmpty())
    }
}
