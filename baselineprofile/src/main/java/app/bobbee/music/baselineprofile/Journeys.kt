package app.bobbee.music.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import android.graphics.Rect
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.Until

/**
 * The app being measured: the "targetAppId" instrumentation argument when the build sets one (a build of Bobbee under
 * another id), else Bobbee.
 */
val PACKAGE: String
    get() = androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("targetAppId") ?: "app.bobbee.music"

/** Music access granted from the shell, as the welcome would ask for it. */
fun MacrobenchmarkScope.grantAccess() {
    device.executeShellCommand("pm grant $PACKAGE android.permission.READ_MEDIA_AUDIO")
    device.executeShellCommand("pm grant $PACKAGE android.permission.POST_NOTIFICATIONS")
}

/** Where [selector] is on screen, found afresh each try: Compose lists replace their nodes as they update. */
private fun MacrobenchmarkScope.boundsOf(selector: BySelector): Rect? {
    repeat(5) {
        try {
            device.findObject(selector)?.let { return it.visibleBounds }
        } catch (_: StaleObjectException) {
        }
        Thread.sleep(300)
    }
    return null
}

private fun MacrobenchmarkScope.tap(selector: BySelector): Boolean {
    val b = boundsOf(selector) ?: return false
    device.click(b.centerX(), b.centerY())
    device.waitForIdle()
    return true
}

/** Through the first-run welcome, if it's showing. */
fun MacrobenchmarkScope.pastWelcome() {
    if (device.wait(Until.hasObject(By.text("Get started")), 3_000) == true) tap(By.text("Get started"))
    if (device.wait(Until.hasObject(By.text("Start listening")), 3_000) == true) tap(By.text("Start listening"))
}

/** A quick swipe through the middle of the screen: no element to hold on to, so nothing goes stale as lists update. */
private fun MacrobenchmarkScope.fling(direction: Direction) {
    val x = device.displayWidth / 2
    val high = device.displayHeight / 4
    val low = device.displayHeight * 3 / 4
    if (direction == Direction.DOWN) device.swipe(x, low, x, high, 8) else device.swipe(x, high, x, low, 8)
    device.waitForIdle()
}

/**
 * The paths people take most: Home, the library's albums and tracks, playing a song, the full player and back, and
 * Settings. What runs here is what the profile compiles ahead of time.
 */
fun MacrobenchmarkScope.mainJourneys() {
    device.wait(Until.hasObject(By.text("Library")), 15_000)
    fling(Direction.DOWN)
    fling(Direction.UP)

    tap(By.text("Library"))
    device.wait(Until.hasObject(By.text("Albums")), 5_000)
    fling(Direction.DOWN)
    tap(By.text("Tracks"))
    device.wait(Until.hasObject(By.descStartsWith("More for")), 10_000)
    fling(Direction.DOWN)
    fling(Direction.UP)

    // Play the first song in the list, skip from the mini player, then the full player: skips there, and the queue.
    boundsOf(By.descStartsWith("More for"))?.let { b -> device.click(b.left / 2, b.centerY()) }
    if (device.wait(Until.hasObject(By.descStartsWith("Now playing")), 5_000) == true) {
        miniSkips()
        tap(By.descStartsWith("Now playing"))
        device.waitForIdle()
        Thread.sleep(1_500)
        repeat(3) {
            tap(By.desc("Next track"))
            Thread.sleep(700)
        }
        tap(By.desc("Previous track"))
        Thread.sleep(700)
        // The queue, from the "1 of 20" over the player.
        if (tap(By.textContains(" of "))) {
            Thread.sleep(1_200)
            fling(Direction.DOWN)
            fling(Direction.UP)
            device.pressBack()
            device.waitForIdle()
            Thread.sleep(600)
        }
        device.pressBack()
        device.waitForIdle()
    }

    tap(By.text("Home"))
    device.wait(Until.hasObject(By.desc("Settings")), 5_000)
    miniSkips()
    tap(By.desc("Settings"))
    device.waitForIdle()
    fling(Direction.DOWN)
    device.pressBack()
    device.waitForIdle()
}

/** Skips from the mini player, as people do on Home and Library: its Next button, then swipes across it both ways. */
private fun MacrobenchmarkScope.miniSkips() {
    repeat(3) {
        tap(By.desc("Next track"))
        Thread.sleep(700)
    }
    val b = boundsOf(By.descStartsWith("Now playing")) ?: return
    repeat(2) {
        device.swipe(b.right - b.width() / 6, b.centerY(), b.left + b.width() / 6, b.centerY(), 12)
        device.waitForIdle()
        Thread.sleep(700)
    }
    device.swipe(b.left + b.width() / 6, b.centerY(), b.right - b.width() / 6, b.centerY(), 12)
    device.waitForIdle()
    Thread.sleep(700)
}
