package app.bobbee.music.playback

import android.content.ComponentName
import android.os.Handler
import android.os.HandlerThread
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The library as a car or watch sees it, through the real service: Media3's browser (what Media3 controllers use)
 * and Android's own MediaBrowser (what Android Auto and Bluetooth use). Needs a device with some music and the
 * music permission granted.
 */
@RunWith(AndroidJUnit4::class)
class BrowseDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val thread = HandlerThread("browser").apply { start() }
    private val handler = Handler(thread.looper)
    private lateinit var browser: MediaBrowser

    /** Runs [block] on the browser's thread, as Media3 requires, and waits for it. */
    private fun <T> on(block: () -> T): T {
        val result = CompletableFuture<T>()
        handler.post { runCatching(block).fold(result::complete, result::completeExceptionally) }
        return result.get(20, TimeUnit.SECONDS)
    }

    @Before fun connect() {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        browser = on { MediaBrowser.Builder(context, token).setApplicationLooper(thread.looper).buildAsync() }.get(20, TimeUnit.SECONDS)
    }

    @After fun disconnect() {
        on { browser.pause(); browser.release() }
        thread.quitSafely()
    }

    private fun children(id: String): List<MediaItem> = on { browser.getChildren(id, 0, 500, null) }.get(20, TimeUnit.SECONDS).value!!

    @Test fun rootHasFourTabsAndSearch() {
        val root = on { browser.getLibraryRoot(null) }.get(20, TimeUnit.SECONDS)
        assertEquals("root", root.value!!.mediaId)
        assertTrue(root.params!!.extras.getBoolean("android.media.browse.SEARCH_SUPPORTED"))
        assertEquals(listOf("home", "playlists", "albums", "artists"), children("root").map { it.mediaId })
    }

    @Test fun aSongFromAnAlbumPlaysTheAlbumFromThatSong() {
        val album = children("albums").first { children(it.mediaId).size >= 2 }
        val songs = children(album.mediaId)
        assertTrue(songs.all { it.mediaMetadata.isPlayable == true && it.mediaMetadata.artworkUri != null })
        on {
            browser.setMediaItem(MediaItem.Builder().setMediaId(songs[1].mediaId).build())
            browser.prepare()
            browser.play()
        }
        waitFor { on { browser.mediaItemCount == songs.size && browser.currentMediaItemIndex == 1 } }
        assertEquals(songs[1].mediaMetadata.title.toString(), on { browser.mediaMetadata.title.toString() })
    }

    @Test fun albumArtOpensThroughTheProvider() {
        val arts = children("albums").mapNotNull { it.mediaMetadata.artworkUri }
        assertTrue(arts.isNotEmpty())
        val decoded = arts.count { uri ->
            runCatching { context.contentResolver.openInputStream(uri)!!.use { android.graphics.BitmapFactory.decodeStream(it) } }.getOrNull() != null
        }
        assertTrue("no album art could be opened", decoded > 0)
    }

    @Test fun searchFindsSongs() {
        val song = children(children("albums").first().mediaId).first()
        val query = song.mediaMetadata.title.toString()
        on { browser.search(query, null) }.get(20, TimeUnit.SECONDS)
        val results = on { browser.getSearchResult(query, 0, 50, null) }.get(20, TimeUnit.SECONDS).value!!
        assertTrue(results.any { it.mediaMetadata.title.toString() == query })
    }

    @Test fun voicePlaysAnArtist() {
        val artist = children("artists").first()
        val count = children(artist.mediaId).size
        val request = MediaItem.Builder().setRequestMetadata(
            MediaItem.RequestMetadata.Builder().setSearchQuery(artist.mediaMetadata.title.toString()).build(),
        ).build()
        on {
            browser.setMediaItem(request)
            browser.prepare()
        }
        // Every song by the artist, shuffled.
        waitFor { on { browser.mediaItemCount == count } }
    }

    @Test fun androidsOwnBrowserSeesTheSameTree() {
        val got = CompletableFuture<List<String>>()
        val connected = CountDownLatch(1)
        lateinit var legacy: android.media.browse.MediaBrowser
        handler.post {
            legacy = android.media.browse.MediaBrowser(
                context, ComponentName(context, PlaybackService::class.java),
                object : android.media.browse.MediaBrowser.ConnectionCallback() {
                    override fun onConnected() = connected.countDown()
                },
                null,
            )
            legacy.connect()
        }
        assertTrue(connected.await(20, TimeUnit.SECONDS))
        handler.post {
            legacy.subscribe(legacy.root, object : android.media.browse.MediaBrowser.SubscriptionCallback() {
                override fun onChildrenLoaded(parentId: String, children: MutableList<android.media.browse.MediaBrowser.MediaItem>) {
                    got.complete(children.map { it.mediaId!! })
                }
            })
        }
        assertEquals(listOf("home", "playlists", "albums", "artists"), got.get(20, TimeUnit.SECONDS))
        handler.post { legacy.disconnect() }
    }

    private fun waitFor(condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 10_000
        while (!condition()) {
            check(System.currentTimeMillis() < until) { "Timed out" }
            Thread.sleep(100)
        }
    }
}
