package app.bobbee.music.playback

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.bobbee.music.BobbeeApp
import app.bobbee.music.data.SavedPlayback
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Edits to the queue while paused are saved by themselves, so they're still there if the app is stopped before anything
 * plays. Needs at least five songs on the device and the music permission granted.
 */
@RunWith(AndroidJUnit4::class)
class QueueSaveDeviceTest {
    private val graph = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as BobbeeApp).graph
    private val hub get() = graph.player

    private fun <T> main(block: () -> T): T = runBlocking { withContext(Dispatchers.Main) { block() } }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 10_000
        while (!condition()) {
            check(System.currentTimeMillis() < until) { "Timed out waiting for $what" }
            Thread.sleep(100)
        }
    }

    private fun saved(): SavedPlayback? = runBlocking { graph.settings.loadPlayback() }

    /** Makes one edit, waits past the save's delay, and checks that what's saved is [expected]. */
    private fun edit(what: String, expected: List<String>, inserted: Set<Int> = emptySet(), block: () -> Unit) {
        main(block)
        Thread.sleep(2_000)
        assertEquals(what, expected, saved()?.paths)
        assertEquals("$what: inserted", inserted, saved()?.inserted)
        assertEquals("$what: still on the first song", 0, saved()?.index)
    }

    @Test fun editsWhilePausedAreSaved() {
        main { graph.library.ensureStarted() }
        waitFor("the library") { graph.library.library.value.tracks.size >= 5 }
        // Let the last queue come back first, or it would count as there already.
        Thread.sleep(2_000)
        val songs = graph.library.library.value.tracks.take(5)
        val (a, b, c, d, e) = songs.map { it.path }
        main { hub.playTracks(songs.take(4)) }
        main { hub.player.pause() }
        waitFor("the pause") { main { !hub.player.playWhenReady } }
        // The pause saves too: let that one go by, so only the edits can save after it.
        Thread.sleep(2_000)
        assertEquals(listOf(a, b, c, d), saved()?.paths)

        var removed: QueueEntry? = null
        edit("remove", listOf(a, b, d)) { removed = hub.removeAt(2) }
        edit("undo", listOf(a, b, c, d)) { hub.restoreAt(2, removed!!) }
        edit("drag", listOf(a, d, b, c)) { hub.move(3, 1) }
        edit("play next", listOf(a, e, d, b, c), inserted = setOf(1)) { hub.playAfterInserted(songs.takeLast(1)) }
        edit("clear upcoming", listOf(a)) { hub.clearUpcoming() }
    }
}
