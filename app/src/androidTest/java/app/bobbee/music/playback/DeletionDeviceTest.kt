package app.bobbee.music.playback

import android.os.Environment
import android.provider.MediaStore
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.bobbee.music.BobbeeApp
import app.bobbee.music.MainActivity
import app.bobbee.music.data.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Deleting a song, with all-files access off (Android asks) and on (Android doesn't, so Bobbee must). Turning the
 * access off kills the app, so it's set from outside and the suite run twice:
 * `appops set app.bobbee.music MANAGE_EXTERNAL_STORAGE allow` (or `default`). Each needs its own copy of
 * /sdcard/Music/Test/deleteme.mp3, which it deletes: a song of its own, at least 30 seconds long and not a copy of
 * another, because copies are merged and the test must only ever delete its own file.
 */
@RunWith(AndroidJUnit4::class)
class DeletionDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val graph get() = (context.applicationContext as BobbeeApp).graph
    private val path = "/storage/emulated/0/Music/Test/deleteme.mp3"

    private fun waitFor(what: String, seconds: Int = 15, condition: () -> Boolean) {
        val until = System.currentTimeMillis() + seconds * 1000
        while (!condition()) {
            check(System.currentTimeMillis() < until) { "Timed out waiting for $what" }
            Thread.sleep(200)
        }
    }

    /** Every node of the window in front. Found by walking: searching by text doesn't reach into Compose. */
    private fun nodes(): Sequence<AccessibilityNodeInfo> {
        fun walk(n: AccessibilityNodeInfo): Sequence<AccessibilityNodeInfo> =
            sequenceOf(n) + (0 until n.childCount).asSequence().mapNotNull { n.getChild(it) }.flatMap { walk(it) }
        return instrumentation.uiAutomation.rootInActiveWindow?.let { walk(it) } ?: emptySequence()
    }

    /** Presses the button reading exactly [label] in the window in front. */
    private fun press(label: String): Boolean {
        var node = nodes().firstOrNull { it.text?.toString().equals(label, ignoreCase = true) }
        while (node != null && !node.isClickable) node = node.parent
        return node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    private fun shows(text: String): Boolean = nodes().any { it.text?.toString() == text }

    private fun onTheSong(block: (Track) -> Unit) {
        assumeTrue("deleteme.mp3 isn't on this device", File(path).exists())
        // Past the first-run welcome, so the app itself (which shows the confirmation) is on screen.
        graph.settings.update { it.copy(welcomeSeen = true) }
        waitFor("the welcome to be marked seen") { graph.settings.settings.value.welcomeSeen }
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("the song in the library", 30) { graph.library.library.value.byPath[path] != null }
            val track = graph.library.library.value.byPath.getValue(path)
            check(track.path == path) { "deleteme.mp3 is a copy of ${track.path}: use a song of its own" }
            block(track)
        }
    }

    private fun ask(track: Track) = instrumentation.runOnMainSync { graph.deletion.ask(listOf(track)) }

    private fun assertGone(track: Track) {
        waitFor("the file to go") { !File(path).exists() }
        val row = context.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Audio.Media._ID), "${MediaStore.Audio.Media._ID} = ?", arrayOf(track.id.toString()), null)
            ?.use { c -> c.count } ?: 0
        assertFalse(row > 0)
        waitFor("the library to drop it", 30) { graph.library.library.value.byPath[path] == null }
    }

    @Test fun withoutAllFilesAccessAndroidAsks() {
        assumeFalse("all-files access is on", Environment.isExternalStorageManager())
        onTheSong { track ->
            ask(track)
            waitFor("Android's confirmation") { press("Allow") }
            assertGone(track)
        }
    }

    @Test fun withAllFilesAccessBobbeeAsks() {
        assumeTrue("all-files access is off", Environment.isExternalStorageManager())
        onTheSong { track ->
            ask(track)
            waitFor("Bobbee's question") { shows("Delete “${track.title}”?") }
            // Waiting is never an answer.
            Thread.sleep(3000)
            assertTrue(File(path).exists())
            waitFor("Cancel") { press("Cancel") }
            waitFor("the question to close") { graph.deletion.question.value == null }
            Thread.sleep(3000)
            assertTrue("cancelling deleted the file", File(path).exists())
            ask(track)
            waitFor("Bobbee's question again") { shows("Delete “${track.title}”?") }
            waitFor("Delete") { press("Delete") }
            assertGone(track)
        }
    }

    @Test fun aSongWhoseNumberNowBelongsToAnotherFileIsLeftAlone() {
        onTheSong { track ->
            instrumentation.runOnMainSync { graph.deletion.cancel() }
            val other = graph.library.library.value.tracks.first { it.path != path }
            // The other file's number under this song's path, as if Android had renumbered them.
            ask(track.copy(id = other.id))
            Thread.sleep(3000)
            assertNull(graph.deletion.question.value)
            assertTrue(File(other.path).exists())
            assertEquals(path, track.path)
            assertTrue(File(path).exists())
        }
    }
}
