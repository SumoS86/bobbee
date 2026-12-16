package app.bobbee.music.playback

import android.media.AudioManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.bobbee.music.BobbeeApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** "Pause when muted": the music volume going to 0 pauses, and turning it back up carries on. */
@RunWith(AndroidJUnit4::class)
class PauseWhenMutedDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val graph get() = (context.applicationContext as BobbeeApp).graph
    private val am = context.getSystemService(AudioManager::class.java)

    private fun waitFor(what: String, condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 10_000
        while (!condition()) {
            check(System.currentTimeMillis() < until) { "Timed out waiting for $what" }
            Thread.sleep(100)
        }
    }

    private fun <T> main(block: () -> T): T = runBlocking { withContext(Dispatchers.Main) { block() } }

    @Test fun mutingPausesAndUnmutingCarriesOn() {
        val volume = am.getStreamVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val was = graph.settings.settings.value.pauseWhenMuted
        graph.settings.update { it.copy(pauseWhenMuted = true) }
        waitFor("the setting") { graph.settings.settings.value.pauseWhenMuted }
        try {
            main { graph.library.ensureStarted() }
            waitFor("the library") { !graph.library.library.value.isEmpty }
            main { graph.player.playTracks(graph.library.library.value.tracks.take(3)) }
            waitFor("playing") { main { graph.player.player.playWhenReady } }

            am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
            waitFor("the pause") { main { !graph.player.player.playWhenReady } }
            am.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0)
            waitFor("carrying on") { main { graph.player.player.playWhenReady } }

            // A pause by hand isn't undone by turning the volume up.
            main { graph.player.pause() }
            am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0)
            Thread.sleep(1500)
            assertTrue(main { !graph.player.player.playWhenReady })
        } finally {
            am.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0)
            main { graph.player.pause() }
            graph.settings.update { it.copy(pauseWhenMuted = was) }
        }
    }
}
