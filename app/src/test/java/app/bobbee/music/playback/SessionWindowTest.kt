package app.bobbee.music.playback

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionWindowTest {
    /** [windows] windows of [periodsEach] periods, with uids "w<window>" and "p<period>". */
    private class Plain(private val windows: Int, private val periodsEach: Int = 1) : Timeline() {
        override fun getWindowCount() = windows
        override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long): Window = window.apply {
            uid = "w$windowIndex"
            firstPeriodIndex = windowIndex * periodsEach
            lastPeriodIndex = windowIndex * periodsEach + periodsEach - 1
        }
        override fun getPeriodCount() = windows * periodsEach
        override fun getPeriod(periodIndex: Int, period: Period, setIds: Boolean): Period = period.apply {
            uid = "p$periodIndex"
            windowIndex = periodIndex / periodsEach
        }
        override fun getIndexOfPeriod(uid: Any) = (uid as String).removePrefix("p").toIntOrNull()?.takeIf { it in 0 until periodCount } ?: C.INDEX_UNSET
        override fun getUidOfPeriod(periodIndex: Int): Any = "p$periodIndex"
    }

    @Test
    fun `a queue the session can take is shown whole`() {
        for (count in listOf(0, 1, 40, SessionWindow.MAX)) {
            for (current in 0 until maxOf(count, 1)) assertEquals(0, SessionWindow.start(count, current))
            assertEquals(count, SessionWindow.size(count))
        }
    }

    @Test
    fun `a whole library in the queue is shown as the part around the current song`() {
        val count = 20_239
        assertEquals(SessionWindow.MAX, SessionWindow.size(count))
        assertEquals(0, SessionWindow.start(count, 0))
        assertEquals(0, SessionWindow.start(count, 199))
        assertEquals(100, SessionWindow.start(count, 200))
        assertEquals(count - SessionWindow.MAX, SessionWindow.start(count, count - 1))
        for (current in 0 until count) {
            val start = SessionWindow.start(count, current)
            val last = start + SessionWindow.size(count) - 1
            assertTrue(start >= 0 && last < count)
            // At least a page of songs on each side of the current one, where the queue has them.
            assertTrue("before $current", current - start >= minOf(current, SessionWindow.PAGE))
            assertTrue("after $current", last - current >= minOf(count - 1 - current, SessionWindow.PAGE))
        }
    }

    @Test
    fun `the shown part numbers its songs from 0`() {
        val shown = WindowedTimeline(Plain(1_000), 400, 300)
        assertEquals(300, shown.windowCount)
        assertEquals(300, shown.periodCount)
        val window = shown.getWindow(0, Timeline.Window())
        assertEquals("w400", window.uid)
        assertEquals(0, window.firstPeriodIndex)
        assertEquals("w699", shown.getWindow(299, Timeline.Window()).uid)
        assertEquals(0, shown.getPeriod(0, Timeline.Period()).windowIndex)
        assertEquals("p699", shown.getUidOfPeriod(299))
        assertEquals(0, shown.getIndexOfPeriod("p400"))
        assertEquals(C.INDEX_UNSET, shown.getIndexOfPeriod("p399"))
        assertEquals(C.INDEX_UNSET, shown.getIndexOfPeriod("p700"))
        assertEquals(C.INDEX_UNSET, shown.getNextWindowIndex(299, androidx.media3.common.Player.REPEAT_MODE_OFF, false))
    }

    @Test
    fun `songs with more than one part keep their parts together`() {
        val shown = WindowedTimeline(Plain(1_000, periodsEach = 2), 400, 300)
        assertEquals(600, shown.periodCount)
        val window = shown.getWindow(1, Timeline.Window())
        assertEquals(2, window.firstPeriodIndex)
        assertEquals(3, window.lastPeriodIndex)
        assertEquals(1, shown.getPeriod(3, Timeline.Period()).windowIndex)
        assertEquals("p801", shown.getUidOfPeriod(1))
    }

    /** A player with [count] songs, on [current], that records what it's asked to do. */
    private class Fake(var count: Int, var current: Int) {
        val calls = mutableListOf<String>()
        val listeners = mutableListOf<Player.Listener>()
        val player = java.lang.reflect.Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, m, args ->
            when (m.name) {
                "getCurrentTimeline" -> Plain(count)
                "getMediaItemCount" -> count
                "getCurrentMediaItemIndex", "getCurrentPeriodIndex" -> current
                "getNextMediaItemIndex" -> if (current + 1 < count) current + 1 else C.INDEX_UNSET
                "getPreviousMediaItemIndex" -> if (current > 0) current - 1 else C.INDEX_UNSET
                "addListener" -> listeners.add(args[0] as Player.Listener).let { null }
                "removeListener" -> listeners.remove(args[0] as Player.Listener).let { null }
                "hashCode" -> 1
                "equals" -> false
                else -> {
                    calls += m.name + (args?.joinToString(",", "(", ")") ?: "()")
                    when (m.returnType) { Int::class.java -> 0; Long::class.java -> 0L; Boolean::class.java -> false; else -> null }
                }
            }
        } as Player
    }

    private class Heard : Player.Listener {
        val heard = mutableListOf<String>()
        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            heard += "timeline ${timeline.windowCount} from ${if (timeline.isEmpty) "-" else timeline.getWindow(0, Timeline.Window()).uid}"
        }
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { heard += "transition" }
        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            heard += "moved ${oldPosition.mediaItemIndex} to ${newPosition.mediaItemIndex}"
        }
    }

    private fun at(index: Int) = Player.PositionInfo(null, index, null, null, index, 0, 0, C.INDEX_UNSET, C.INDEX_UNSET)

    @Test
    fun `the session sees the shown part, and its picks land on the right songs of the whole queue`() {
        val fake = Fake(count = 20_239, current = 250)
        val shown = WindowedPlayer(fake.player)
        assertEquals(300, shown.mediaItemCount)
        assertEquals(150, shown.currentMediaItemIndex)
        assertEquals(150, shown.currentPeriodIndex)
        assertEquals(151, shown.nextMediaItemIndex)
        assertEquals("w100", shown.currentTimeline.getWindow(0, Timeline.Window()).uid)
        assertEquals("w250", shown.currentTimeline.getWindow(shown.currentMediaItemIndex, Timeline.Window()).uid)
        shown.seekToDefaultPosition(10)
        shown.seekTo(20, 5_000)
        shown.removeMediaItems(30, 32)
        shown.moveMediaItem(40, 41)
        assertEquals(listOf("seekToDefaultPosition(110)", "seekTo(120,5000)", "removeMediaItems(130,132)", "moveMediaItem(140,141)"), fake.calls)
    }

    @Test
    fun `a short queue is passed on as it is`() {
        val fake = Fake(count = 40, current = 7)
        val shown = WindowedPlayer(fake.player)
        assertEquals(40, shown.mediaItemCount)
        assertEquals(7, shown.currentMediaItemIndex)
        shown.seekToDefaultPosition(3)
        assertEquals(listOf("seekToDefaultPosition(3)"), fake.calls)
    }

    @Test
    fun `when the current song moves the shown part on, the session hears of the new part first`() {
        val fake = Fake(count = 20_239, current = 199)
        val shown = WindowedPlayer(fake.player)
        val heard = Heard()
        shown.addListener(heard)
        val inner = fake.listeners.single()

        fake.current = 200
        inner.onPositionDiscontinuity(at(199), at(200), Player.DISCONTINUITY_REASON_AUTO_TRANSITION)
        inner.onMediaItemTransition(null, Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
        // The old place counts in the part the session had, the new one in the new part.
        assertEquals(listOf("timeline 300 from w100", "moved 199 to 100", "transition"), heard.heard)

        heard.heard.clear()
        fake.current = 201
        inner.onPositionDiscontinuity(at(200), at(201), Player.DISCONTINUITY_REASON_AUTO_TRANSITION)
        assertEquals(listOf("moved 100 to 101"), heard.heard)

        heard.heard.clear()
        fake.count = 40
        fake.current = 5
        inner.onTimelineChanged(Plain(40), Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED)
        assertEquals(listOf("timeline 40 from w0"), heard.heard)

        shown.removeListener(heard)
        assertTrue(fake.listeners.isEmpty())
    }

    @Test
    fun `a new queue can take the place of any other, from any song to any song`() {
        val places = listOf(1, 6, 300, 301, 1_000, 20_239).flatMap { count ->
            listOf(0, 5, 99, 299, 300, 370, 5_000, count - 1).filter { it < count }.distinct().map { count to it }
        }
        for ((oldCount, oldIndex) in places) for ((count, index) in places) {
            val fake = Fake(oldCount, oldIndex)
            val heard = Heard()
            WindowedPlayer(fake.player).addListener(heard)
            val inner = fake.listeners.single()
            fake.count = count
            fake.current = index
            inner.onTimelineChanged(Plain(count), Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED)
            // The old song's place can be outside the part of the new queue that's shown; it mustn't be turned down.
            inner.onPositionDiscontinuity(at(oldIndex), at(index), Player.DISCONTINUITY_REASON_REMOVE)
            val start = SessionWindow.start(count, index)
            assertEquals(
                listOf("timeline ${SessionWindow.size(count)} from w$start", "moved ${(oldIndex - start).coerceIn(0, 299)} to ${index - start}"),
                heard.heard,
            )
        }
    }

    @Test
    fun `whichever event comes first, the session hears of the new part before it`() {
        // Every event whose details are plain numbers and flags, which a test can make without Android.
        val events = Player.Listener::class.java.methods.filter { m ->
            m.name.startsWith("on") && m.parameterTypes.isNotEmpty() && m.parameterTypes.all { it.isPrimitive }
        }
        assertTrue("${events.size}", events.size > 15)
        for (event in events) {
            val heard = mutableListOf<String>()
            val listener = java.lang.reflect.Proxy.newProxyInstance(Player.Listener::class.java.classLoader, arrayOf(Player.Listener::class.java)) { _, m, _ ->
                when (m.name) {
                    "hashCode" -> 1
                    "equals" -> false
                    else -> heard.add(m.name).let { null }
                }
            } as Player.Listener
            val fake = Fake(count = 20_239, current = 199)
            WindowedPlayer(fake.player).addListener(listener)
            fake.current = 200
            val args = event.parameterTypes.map<Class<*>, Any> {
                when (it) { Boolean::class.java -> true; Long::class.java -> 1L; Float::class.java -> 1f; else -> 1 }
            }
            event.invoke(fake.listeners.single(), *args.toTypedArray())
            // (The event itself can come under a newer name: Media3 passes the old onLoadingChanged on as onIsLoadingChanged.)
            assertEquals("${event.name}: $heard", 2, heard.size)
            assertEquals(event.name, "onTimelineChanged", heard.first())
        }
    }

    /** Equal wrappers of one listener, like a player above this one makes. */
    private class Wrapped(val inner: Player.Listener) : Player.Listener {
        override fun equals(other: Any?) = other is Wrapped && other.inner == inner
        override fun hashCode() = inner.hashCode()
    }

    @Test
    fun `a listener taken off goes from the player underneath, even when it comes as an equal new wrapper`() {
        val fake = Fake(count = 20_239, current = 0)
        val shown = WindowedPlayer(fake.player)
        val heard = Heard()
        shown.addListener(Wrapped(heard))
        assertEquals(1, fake.listeners.size)
        shown.removeListener(Wrapped(heard))
        assertTrue(fake.listeners.isEmpty())
    }
}
