package app.bobbee.music.playback

import androidx.media3.common.C
import androidx.media3.common.FlagSet
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Random queue changes through the session's window: new queues of any size, seeks, songs taken
 * out, added and moved, and songs ending, mostly near the window's edges (100, 200, 300) and the queue's end. After each
 * change, what the session hears must keep Media3's rules: no position below 0 (Player.PositionInfo refuses one, and
 * the app stops), the current song inside each part it's shown, and that part matching the player's.
 */
class SessionWindowFuzzTest {
    @Test fun `any run of queue changes keeps what the session hears within Media3's rules`() {
        val problems = (1..SEEDS).flatMap { windowFuzz(it, skipInside = false, ::WindowedPlayer) }
        assertTrue("${problems.size} problems, first: ${problems.take(5).joinToString("\n")}", problems.isEmpty())
    }

    @Test fun `so does a skip made while the session is still being told of a change`() {
        // As watchFailures does: a listener ahead of the session moves on while a change is being passed round.
        val problems = (1..SEEDS).flatMap { windowFuzz(it, skipInside = true, ::WindowedPlayer) }
        assertTrue("${problems.size} problems, first: ${problems.take(5).joinToString("\n")}", problems.isEmpty())
    }

    private companion object {
        const val SEEDS = 300
    }
}

/** [windows] windows of one period each, with uids "w<window>" and "p<period>". */
private class FuzzTimeline(private val windows: Int) : Timeline() {
    override fun getWindowCount() = windows
    override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long): Window = window.apply {
        uid = "w$windowIndex"
        firstPeriodIndex = windowIndex
        lastPeriodIndex = windowIndex
    }
    override fun getPeriodCount() = windows
    override fun getPeriod(periodIndex: Int, period: Period, setIds: Boolean): Period = period.apply {
        uid = "p$periodIndex"
        windowIndex = periodIndex
    }
    override fun getIndexOfPeriod(uid: Any) = (uid as String).removePrefix("p").toIntOrNull()?.takeIf { it in 0 until periodCount } ?: C.INDEX_UNSET
    override fun getUidOfPeriod(periodIndex: Int): Any = "p$periodIndex"
}

/** A player with [count] songs, on [current]; it keeps the listeners it's given. */
private class FuzzPlayer(var count: Int, var current: Int) {
    val listeners = mutableListOf<Player.Listener>()
    val player = java.lang.reflect.Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, m, args ->
        when (m.name) {
            "getCurrentTimeline" -> FuzzTimeline(count)
            "getMediaItemCount" -> count
            "getCurrentMediaItemIndex", "getCurrentPeriodIndex" -> current
            "getNextMediaItemIndex" -> if (current + 1 < count) current + 1 else C.INDEX_UNSET
            "getPreviousMediaItemIndex" -> if (current > 0) current - 1 else C.INDEX_UNSET
            "addListener" -> listeners.add(args[0] as Player.Listener).let { null }
            "removeListener" -> listeners.remove(args[0] as Player.Listener).let { null }
            "hashCode" -> 1
            "equals" -> false
            else -> when (m.returnType) { Int::class.java -> 0; Long::class.java -> 0L; Boolean::class.java -> false; else -> null }
        }
    } as Player
}

private fun at(index: Int) = Player.PositionInfo(null, index, null, null, index, 0, 0, C.INDEX_UNSET, C.INDEX_UNSET)

/** What the media session (MediaSessionImpl, PlayerInfo.Builder.build) needs of the player it's given, as it hears it. */
private class FuzzSession(val shown: WindowedPlayer, val log: List<String>) : Player.Listener {
    var timeline: Timeline? = null
    val problems = mutableListOf<String>()
    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        this.timeline = timeline
        val i = shown.currentMediaItemIndex
        if (!timeline.isEmpty && i !in 0 until timeline.windowCount) problems += "song $i of ${timeline.windowCount} shown :: ${log.takeLast(4)}"
        if (shown.currentPeriodIndex < 0) problems += "part ${shown.currentPeriodIndex} :: ${log.takeLast(4)}"
    }
    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        val t = timeline ?: return
        if (!t.isEmpty && newPosition.mediaItemIndex >= t.windowCount) problems += "moved to ${newPosition.mediaItemIndex} of ${t.windowCount} :: ${log.takeLast(4)}"
    }
    override fun onEvents(player: Player, events: Player.Events) {
        val t = timeline ?: return
        // After every batch, the part the session holds is the player's (its position updates compare the two).
        val now = shown.currentTimeline
        if (t.windowCount != now.windowCount || (!t.isEmpty && t.getWindow(0, Timeline.Window()).uid != now.getWindow(0, Timeline.Window()).uid))
            problems += "stale part ${t.windowCount} vs ${now.windowCount} :: ${log.takeLast(4)}"
    }
}

/**
 * One run of 400 random changes from [seed] through the window [make] puts on a player, as the session hears them; the
 * problems found. [skipInside]: now and then a listener ahead of the session skips while a change is being told.
 */
internal fun windowFuzz(seed: Int, skipInside: Boolean, make: (Player) -> WindowedPlayer): List<String> {
    val r = Random(seed)
    val sizes = listOf(0, 1, 5, 299, 300, 301, 302, 399, 400, 482, 1000, 20_239)
    val fake = FuzzPlayer(482, 0)
    val log = mutableListOf<String>()
    val shown = make(fake.player)
    val session = FuzzSession(shown, log)
    shown.addListener(session)
    val inner = fake.listeners.single()
    fun near(n: Int) = if (n <= 0) 0 else listOf(0, 99, 100, 101, 199, 200, 201, 299, 300, 301, n - 301, n - 300, n - 1, n - 2, r.nextInt(n))
        .map { it.coerceIn(0, n - 1) }.random(r)
    val none = Player.Events(FlagSet.Builder().build())
    repeat(400) {
        val oldCount = fake.count
        val oldCurrent = fake.current
        val op = r.nextInt(6)
        when (op) {
            0 -> { fake.count = sizes.random(r); fake.current = near(fake.count) } // a new queue
            1 -> if (fake.count > 0) fake.current = near(fake.count) // a seek or skip
            2 -> if (fake.count > 1) { // a song taken out
                val at = near(fake.count)
                fake.count--
                if (at < fake.current || fake.current >= fake.count) fake.current = (fake.current - 1).coerceAtLeast(0)
            }
            3 -> { // songs added
                val at = near(fake.count + 1)
                val n = 1 + r.nextInt(3)
                if (fake.count > 0 && at <= fake.current) fake.current += n
                fake.count += n
            }
            4 -> if (fake.count > 1) { // a song moved
                val from = near(fake.count)
                val to = near(fake.count)
                fake.current = when {
                    from == fake.current -> to
                    from < fake.current && to >= fake.current -> fake.current - 1
                    from > fake.current && to <= fake.current -> fake.current + 1
                    else -> fake.current
                }
            }
            5 -> if (fake.current < fake.count - 1) fake.current++ // a song ends
        }
        if (fake.count == 0) fake.current = 0
        val queueChanged = fake.count != oldCount || op == 0 || op == 4
        val moved = fake.current != oldCurrent || op == 0
        val count = fake.count
        val current = fake.current
        log += "op$op $oldCount@$oldCurrent -> $count@$current"
        val skip = skipInside && count > 1 && r.nextInt(3) == 0
        if (skip) {
            fake.current = near(count)
            log += "  skip inside -> $count@${fake.current}"
        }
        if (queueChanged) inner.onTimelineChanged(FuzzTimeline(count), Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED)
        if (moved) inner.onPositionDiscontinuity(at(oldCurrent), at(current), Player.DISCONTINUITY_REASON_REMOVE)
        if (moved) inner.onMediaItemTransition(MediaItem.EMPTY, Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)
        inner.onEvents(fake.player, none)
        if (skip) {
            inner.onPositionDiscontinuity(at(current), at(fake.current), Player.DISCONTINUITY_REASON_SEEK)
            inner.onMediaItemTransition(MediaItem.EMPTY, Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
            inner.onEvents(fake.player, none)
        }
    }
    return session.problems
}
