package app.bobbee.music.ui

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.bobbee.music.BobbeeApp
import app.bobbee.music.MainActivity
import app.bobbee.music.ui.components.LocalPlayerPanel
import app.bobbee.music.ui.components.LocalSelection
import app.bobbee.music.ui.components.PlayerPanelState
import app.bobbee.music.ui.components.SelectionBar
import app.bobbee.music.ui.components.TrackSelection
import app.bobbee.music.ui.theme.BobbeeTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Songs stay picked when "Add a vibe" or "Add to a playlist" is closed without adding them, and are put down once they're added. */
@RunWith(AndroidJUnit4::class)
class SelectionDeviceTest {
    private val ui = InstrumentationRegistry.getInstrumentation().uiAutomation
    private val graph = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as BobbeeApp).graph
    private val selection = TrackSelection()
    private val picked = listOf("/nowhere/One.mp3", "/nowhere/Two.mp3")
    private val list = "Picked songs test"
    private val vibe = "picked-songs-test"
    private lateinit var screen: ActivityScenario<MainActivity>

    @Before fun show() {
        screen = ActivityScenario.launch(MainActivity::class.java)
        screen.onActivity { a ->
            a.setContent {
                val scope = rememberCoroutineScope()
                val nav = rememberNavController()
                CompositionLocalProvider(
                    LocalSelection provides selection,
                    LocalActions provides remember { UiActions(nav, SnackbarHostState(), scope, { _, _ -> }) },
                    LocalPlayerPanel provides remember { PlayerPanelState(scope) },
                ) { BobbeeTheme(graph) { SelectionBar() } }
            }
            selection.paths.addAll(picked)
        }
    }

    @After fun tidy() {
        graph.history.deleteVibe(vibe)
        runBlocking { graph.history.playlists.first() }.filter { it.name == list }.forEach { graph.history.deletePlaylist(it.id) }
        screen.close()
    }

    private fun all(n: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> =
        if (n == null) emptyList() else listOf(n) + (0 until n.childCount).flatMap { all(n.getChild(it)) }

    private fun find(what: String, match: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
        val end = SystemClock.uptimeMillis() + 10_000
        while (SystemClock.uptimeMillis() < end) {
            all(ui.rootInActiveWindow).firstOrNull(match)?.let { return it }
            SystemClock.sleep(100)
        }
        error("no $what on the screen")
    }

    private fun button(n: AccessibilityNodeInfo) = generateSequence(n) { it.parent }.firstOrNull { it.isClickable }

    /** Taps [label] once it can be tapped: Add and Create can't until there's a name. */
    private fun tap(label: String) {
        val on = find(label) { (it.text?.toString() == label || it.contentDescription?.toString() == label) && button(it)?.isEnabled == true }
        button(on)!!.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun type(text: String) {
        find("text field") { it.isEditable }.performAction(
            AccessibilityNodeInfo.ACTION_SET_TEXT,
            Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) },
        )
    }

    /** The dialog is gone, and the bar is there with the same songs. */
    private fun kept(how: String) {
        find("bar after $how") { it.contentDescription?.toString() == "Stop picking" }
        assertEquals("after $how", picked, selection.paths.toList())
    }

    private fun putDown(how: String) {
        val end = SystemClock.uptimeMillis() + 5_000
        while (selection.active && SystemClock.uptimeMillis() < end) SystemClock.sleep(50)
        assertEquals("after $how", emptyList<String>(), selection.paths.toList())
    }

    /** Until the dialog has finished opening: on a slow phone, a tap outside it while it opens goes nowhere. */
    private fun settled() {
        runCatching { ui.waitForIdle(500, 5_000) }
        var last: android.graphics.Rect? = null
        val end = SystemClock.uptimeMillis() + 5_000
        while (SystemClock.uptimeMillis() < end) {
            val now = all(ui.rootInActiveWindow).firstOrNull { it.isEditable || it.text?.toString() == "Cancel" }?.let { n -> android.graphics.Rect().also(n::getBoundsInScreen) }
            if (now != null && now == last) return
            last = now
            SystemClock.sleep(300)
        }
    }

    private fun leaveEachWay(open: () -> Unit) {
        open(); tap("Cancel"); kept("Cancel")
        open(); ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK); kept("Back")
        open()
        settled()
        val m = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics
        ui.executeShellCommand("input tap ${m.widthPixels / 2} ${m.heightPixels * 9 / 10}").let { ParcelFileDescriptor.AutoCloseInputStream(it).use { s -> s.readBytes() } }
        kept("a tap outside")
    }

    @Test fun aVibe() {
        leaveEachWay { tap("Add a vibe"); find("the dialog") { it.isEditable } }
        tap("Add a vibe"); type(vibe); tap("Add")
        putDown("Add")
        runBlocking { withTimeout(5_000) { graph.history.vibesByPath.first { m -> picked.all { vibe in m[it].orEmpty() } } } }
    }

    @Test fun aPlaylist() {
        leaveEachWay { tap("Add to a playlist"); find("the dialog") { it.text?.toString() == "New playlist…" } }
        // A new one, changed their mind about, then made.
        tap("Add to a playlist"); tap("New playlist…"); find("the name") { it.isEditable }; tap("Cancel"); kept("Cancel of a new playlist")
        tap("Add to a playlist"); tap("New playlist…"); type(list); tap("Create")
        putDown("Create")
        runBlocking { withTimeout(5_000) { graph.history.playlists.first { l -> l.any { it.name == list } } } }
        // One that's there already.
        screen.onActivity { selection.paths.addAll(picked) }
        tap("Add to a playlist"); tap(list)
        putDown("a playlist")
    }
}
