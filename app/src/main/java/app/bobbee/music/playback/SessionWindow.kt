@file:androidx.annotation.OptIn(markerClass = [UnstableApi::class])

package app.bobbee.music.playback

import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi

/**
 * Which part of a long queue the media session shows. Everything outside the app reads the queue through the session
 * (the system's media controls, Bluetooth, Android Auto), and a queue of a whole large library is too much for them:
 * the phone's Bluetooth service runs out of memory turning 20,000 songs into its own list. So a queue longer than
 * [MAX] is shown as [MAX] songs around the current one, moving on a [PAGE] at a time; the player keeps the whole queue.
 */
internal object SessionWindow {
    const val PAGE = 100
    const val MAX = 3 * PAGE

    /** Where the shown part starts: the page before the current song's, kept whole at the end of the queue. */
    fun start(count: Int, current: Int): Int =
        if (count <= MAX) 0 else ((current / PAGE - 1) * PAGE).coerceIn(0, count - MAX)

    /** How many songs the shown part has. */
    fun size(count: Int): Int = minOf(count, MAX)
}

/** [real]'s windows from [start] on, [count] of them, with their periods, numbered from 0. */
internal class WindowedTimeline(private val real: Timeline, private val start: Int, private val count: Int) : Timeline() {
    private val firstPeriod = if (count == 0) 0 else real.getWindow(start, Window()).firstPeriodIndex
    private val periods = if (count == 0) 0 else real.getWindow(start + count - 1, Window()).lastPeriodIndex + 1 - firstPeriod

    override fun getWindowCount() = count

    override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long): Window {
        real.getWindow(start + windowIndex, window, defaultPositionProjectionUs)
        window.firstPeriodIndex -= firstPeriod
        window.lastPeriodIndex -= firstPeriod
        return window
    }

    override fun getPeriodCount() = periods

    override fun getPeriod(periodIndex: Int, period: Period, setIds: Boolean): Period {
        real.getPeriod(firstPeriod + periodIndex, period, setIds)
        period.windowIndex -= start
        return period
    }

    override fun getIndexOfPeriod(uid: Any): Int {
        val i = real.getIndexOfPeriod(uid)
        return if (i == C.INDEX_UNSET || i - firstPeriod !in 0 until periods) C.INDEX_UNSET else i - firstPeriod
    }

    override fun getUidOfPeriod(periodIndex: Int): Any = real.getUidOfPeriod(firstPeriod + periodIndex)
}

/**
 * A player that shows the media session only [SessionWindow]'s part of its queue: its timeline, item count and indexes
 * are the shown part's, and indexes given to it are turned back into the whole queue's. Nothing in the app reads the
 * queue through it; the app's own screens read the player itself.
 */
internal open class WindowedPlayer(player: Player) : ForwardingPlayer(player) {
    private val real get() = wrappedPlayer

    /** Where the shown part of [timeline] starts. */
    private fun startOf(timeline: Timeline) = SessionWindow.start(timeline.windowCount, real.currentMediaItemIndex)

    private fun start() = startOf(real.currentTimeline)

    private fun shown(timeline: Timeline, start: Int = startOf(timeline)): Timeline =
        if (timeline.windowCount <= SessionWindow.MAX) timeline else WindowedTimeline(timeline, start, SessionWindow.size(timeline.windowCount))

    /** The first period of the window [start] of the whole queue. */
    private fun firstPeriod(start: Int): Int {
        val t = real.currentTimeline
        return if (start == 0 || start >= t.windowCount) start else t.getWindow(start, Timeline.Window()).firstPeriodIndex
    }

    private fun Int.shownFrom(start: Int) =
        if (this == C.INDEX_UNSET || this - start !in 0 until mediaItemCount) C.INDEX_UNSET else this - start

    override fun getCurrentTimeline(): Timeline = shown(real.currentTimeline)
    override fun getMediaItemCount() = SessionWindow.size(real.mediaItemCount)
    override fun getMediaItemAt(index: Int): MediaItem = real.getMediaItemAt(index + start())
    override fun getCurrentMediaItemIndex() = real.currentMediaItemIndex - start()
    @Deprecated("Deprecated in Java")
    override fun getCurrentWindowIndex() = currentMediaItemIndex
    override fun getCurrentPeriodIndex() = real.currentPeriodIndex - firstPeriod(start())
    override fun getNextMediaItemIndex() = real.nextMediaItemIndex.shownFrom(start())
    @Deprecated("Deprecated in Java")
    override fun getNextWindowIndex() = nextMediaItemIndex
    override fun getPreviousMediaItemIndex() = real.previousMediaItemIndex.shownFrom(start())
    @Deprecated("Deprecated in Java")
    override fun getPreviousWindowIndex() = previousMediaItemIndex

    override fun seekToDefaultPosition(mediaItemIndex: Int) = real.seekToDefaultPosition(mediaItemIndex + start())
    override fun seekTo(mediaItemIndex: Int, positionMs: Long) = real.seekTo(mediaItemIndex + start(), positionMs)
    override fun addMediaItem(index: Int, mediaItem: MediaItem) = real.addMediaItem(index + start(), mediaItem)
    override fun addMediaItems(index: Int, mediaItems: MutableList<MediaItem>) = real.addMediaItems(index + start(), mediaItems)
    override fun moveMediaItem(currentIndex: Int, newIndex: Int) = start().let { real.moveMediaItem(currentIndex + it, newIndex + it) }
    override fun moveMediaItems(fromIndex: Int, toIndex: Int, newIndex: Int) =
        start().let { real.moveMediaItems(fromIndex + it, toIndex + it, newIndex + it) }
    override fun removeMediaItem(index: Int) = real.removeMediaItem(index + start())
    override fun removeMediaItems(fromIndex: Int, toIndex: Int) = start().let { real.removeMediaItems(fromIndex + it, toIndex + it) }
    override fun replaceMediaItem(index: Int, mediaItem: MediaItem) = real.replaceMediaItem(index + start(), mediaItem)
    override fun replaceMediaItems(fromIndex: Int, toIndex: Int, mediaItems: MutableList<MediaItem>) =
        start().let { real.replaceMediaItems(fromIndex + it, toIndex + it, mediaItems) }

    /**
     * The wrapper each listener was added with. The player underneath finds a listener to remove by the very object it
     * was given, so the same wrapper has to go back to it, not an equal new one. Found by equality, so a listener that
     * comes wrapped itself (equal wrappers of one listener) is still found.
     */
    private val shownFor = HashMap<Player.Listener, Shown>()

    override fun addListener(listener: Player.Listener) = super.addListener(synchronized(shownFor) { shownFor.getOrPut(listener) { Shown(listener) } })

    override fun removeListener(listener: Player.Listener) {
        synchronized(shownFor) { shownFor.remove(listener) }?.let { super.removeListener(it) }
    }

    /**
     * Passes the player's events on in the shown part's terms. When the current song has moved the shown part on, the
     * listener is first told the timeline changed, whichever event comes first, so a queue it shows stays the one the
     * indexes count in.
     */
    private inner class Shown(private val listener: Player.Listener) : Player.Listener {
        private var seen = start()

        private fun catchUp() {
            val now = start()
            if (now != seen) {
                seen = now
                listener.onTimelineChanged(currentTimeline, Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED)
            }
        }

        private inline fun caughtUp(block: () -> Unit) {
            catchUp()
            block()
        }

        /**
         * When a new queue takes another's place, the old song's place can be outside the part shown now. Media3 doesn't
         * take "nowhere" for a place (it throws), so that one is given as the nearest end of the part.
         */
        private fun Player.PositionInfo.shownFrom(start: Int) = Player.PositionInfo(
            windowUid, (mediaItemIndex - start).coerceIn(0, SessionWindow.MAX - 1), mediaItem, periodUid,
            (periodIndex - firstPeriod(start)).coerceAtLeast(0),
            positionMs, contentPositionMs, adGroupIndex, adIndexInAdGroup,
        )

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            seen = startOf(timeline)
            listener.onTimelineChanged(shown(timeline, seen), reason)
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            val before = seen
            catchUp()
            listener.onPositionDiscontinuity(oldPosition.shownFrom(before), newPosition.shownFrom(seen), reason)
        }

        @Deprecated("Deprecated in Java")
        override fun onPositionDiscontinuity(reason: Int) = caughtUp { listener.onPositionDiscontinuity(reason) }
        override fun onEvents(player: Player, events: Player.Events) = caughtUp { listener.onEvents(player, events) }
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = caughtUp { listener.onMediaItemTransition(mediaItem, reason) }
        override fun onTracksChanged(tracks: Tracks) = caughtUp { listener.onTracksChanged(tracks) }
        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) = caughtUp { listener.onMediaMetadataChanged(mediaMetadata) }
        override fun onPlaylistMetadataChanged(mediaMetadata: MediaMetadata) = caughtUp { listener.onPlaylistMetadataChanged(mediaMetadata) }
        override fun onIsLoadingChanged(isLoading: Boolean) = caughtUp { listener.onIsLoadingChanged(isLoading) }
        @Deprecated("Deprecated in Java")
        override fun onLoadingChanged(isLoading: Boolean) = caughtUp { listener.onLoadingChanged(isLoading) }
        override fun onAvailableCommandsChanged(availableCommands: Player.Commands) = caughtUp { listener.onAvailableCommandsChanged(availableCommands) }
        override fun onTrackSelectionParametersChanged(parameters: TrackSelectionParameters) = caughtUp { listener.onTrackSelectionParametersChanged(parameters) }
        @Deprecated("Deprecated in Java")
        override fun onPlayerStateChanged(playWhenReady: Boolean, playbackState: Int) = caughtUp { listener.onPlayerStateChanged(playWhenReady, playbackState) }
        override fun onPlaybackStateChanged(playbackState: Int) = caughtUp { listener.onPlaybackStateChanged(playbackState) }
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = caughtUp { listener.onPlayWhenReadyChanged(playWhenReady, reason) }
        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) = caughtUp { listener.onPlaybackSuppressionReasonChanged(playbackSuppressionReason) }
        override fun onIsPlayingChanged(isPlaying: Boolean) = caughtUp { listener.onIsPlayingChanged(isPlaying) }
        override fun onRepeatModeChanged(repeatMode: Int) = caughtUp { listener.onRepeatModeChanged(repeatMode) }
        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = caughtUp { listener.onShuffleModeEnabledChanged(shuffleModeEnabled) }
        override fun onPlayerError(error: PlaybackException) = caughtUp { listener.onPlayerError(error) }
        override fun onPlayerErrorChanged(error: PlaybackException?) = caughtUp { listener.onPlayerErrorChanged(error) }
        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) = caughtUp { listener.onPlaybackParametersChanged(playbackParameters) }
        override fun onSeekBackIncrementChanged(seekBackIncrementMs: Long) = caughtUp { listener.onSeekBackIncrementChanged(seekBackIncrementMs) }
        override fun onSeekForwardIncrementChanged(seekForwardIncrementMs: Long) = caughtUp { listener.onSeekForwardIncrementChanged(seekForwardIncrementMs) }
        override fun onMaxSeekToPreviousPositionChanged(maxSeekToPreviousPositionMs: Long) = caughtUp { listener.onMaxSeekToPreviousPositionChanged(maxSeekToPreviousPositionMs) }
        override fun onAudioSessionIdChanged(audioSessionId: Int) = caughtUp { listener.onAudioSessionIdChanged(audioSessionId) }
        override fun onAudioAttributesChanged(audioAttributes: AudioAttributes) = caughtUp { listener.onAudioAttributesChanged(audioAttributes) }
        override fun onVolumeChanged(volume: Float) = caughtUp { listener.onVolumeChanged(volume) }
        override fun onSkipSilenceEnabledChanged(skipSilenceEnabled: Boolean) = caughtUp { listener.onSkipSilenceEnabledChanged(skipSilenceEnabled) }
        override fun onDeviceInfoChanged(deviceInfo: DeviceInfo) = caughtUp { listener.onDeviceInfoChanged(deviceInfo) }
        override fun onDeviceVolumeChanged(volume: Int, muted: Boolean) = caughtUp { listener.onDeviceVolumeChanged(volume, muted) }
        override fun onVideoSizeChanged(videoSize: VideoSize) = caughtUp { listener.onVideoSizeChanged(videoSize) }
        override fun onSurfaceSizeChanged(width: Int, height: Int) = caughtUp { listener.onSurfaceSizeChanged(width, height) }
        override fun onRenderedFirstFrame() = caughtUp { listener.onRenderedFirstFrame() }
        @Deprecated("Deprecated in Java")
        override fun onCues(cues: MutableList<Cue>) = caughtUp { listener.onCues(cues) }
        override fun onCues(cueGroup: CueGroup) = caughtUp { listener.onCues(cueGroup) }
        override fun onMetadata(metadata: Metadata) = caughtUp { listener.onMetadata(metadata) }

        override fun equals(other: Any?) = other is Shown && other.listener == listener
        override fun hashCode() = listener.hashCode()
    }
}
