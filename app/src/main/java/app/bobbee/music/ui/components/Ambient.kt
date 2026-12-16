package app.bobbee.music.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.delay

/**
 * One clock for the small motions that go on while music plays: the mini player's artwork turning, its glow breathing
 * and the playing bars. It steps about 30 times a second, and they all step in the same frames: each running on its
 * own asked for its own frames, which added up to three streams of redraws.
 */
object AmbientClock {
    /** The wait after a step's frame before the next: about 30 steps a second, as the glow and the bars always had. */
    const val STEP_MS = 33L

    private val frame = mutableLongStateOf(0L)
    private var users by mutableIntStateOf(0)

    /** The latest step's frame time (System.nanoTime). Read it while drawing, or in a graphics layer: the reader redraws each step. */
    val nanos: Long get() = frame.longValue

    /** Runs the clock while anything uses it. Once, at the app's root. */
    @Composable
    fun Run() {
        val on = users > 0 && covers == 0
        LaunchedEffect(on) {
            if (!on) return@LaunchedEffect
            while (true) {
                withFrameNanos { frame.longValue = it }
                delay(STEP_MS)
            }
        }
    }

    private var covers by mutableIntStateOf(0)

    /**
     * Stops the clock while [covering]: a page is all the way over everything it moves (the lyrics page over the
     * player hides the mini player and the playing row's bars), so stepping would only redraw what can't be seen.
     */
    @Composable
    fun Cover(covering: Boolean) {
        DisposableEffect(covering) {
            if (covering) covers++
            onDispose { if (covering) covers-- }
        }
    }

    /** Keeps the clock stepping while [active] and the caller is on screen. */
    @Composable
    fun Use(active: Boolean) {
        DisposableEffect(active) {
            if (active) users++
            onDispose { if (active) users-- }
        }
    }
}
