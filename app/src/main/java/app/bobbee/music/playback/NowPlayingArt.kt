package app.bobbee.music.playback

import android.content.Context
import android.graphics.Bitmap
import app.bobbee.music.data.ArtCache
import app.bobbee.music.data.ArtSizes
import app.bobbee.music.data.artKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The playing song's artwork, decoded once at the player's size and shared by the mini player, the artwork that
 * travels between it and the full player, and the full player, so opening or closing the player never reloads it.
 * The next and previous songs' artwork is loaded too, so a skip or a swipe brings its art in ready.
 */
class NowPlayingArt(private val context: Context, scope: CoroutineScope, state: StateFlow<PlaybackState>) {
    private val _art = MutableStateFlow<Map<Long, Bitmap>>(emptyMap())

    /** Artwork by album id, for the current song and its neighbours in the queue. */
    val art: StateFlow<Map<Long, Bitmap>> = _art.asStateFlow()

    init {
        scope.launch {
            state
                .map { s -> listOf(s.index, s.index + 1, s.index - 1).mapNotNull { s.queue.getOrNull(it)?.track?.artKey }.filter { it.albumId >= 0 }.distinctBy { it.albumId } }
                .distinctUntilChanged()
                .collectLatest { keys ->
                    val wanted = keys.map { it.albumId }.toSet()
                    _art.update { it.filterKeys { id -> id in wanted } }
                    // The current song first, then its neighbours.
                    for (key in keys) {
                        if (key.albumId in _art.value) continue
                        val bmp = withContext(Dispatchers.IO) { ArtCache.bitmap(context, key, ArtSizes.LARGE) } ?: continue
                        _art.update { it + (key.albumId to bmp) }
                    }
                }
        }
    }

    /** Forgets artwork that may have changed (after editing tags), so it's loaded again. */
    fun forget(albumIds: Collection<Long>) = _art.update { it - albumIds.toSet() }
}
