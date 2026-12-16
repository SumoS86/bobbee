@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package app.bobbee.music.playback

import android.os.Bundle
import androidx.media3.common.Player
import androidx.media3.session.CommandButton
import androidx.media3.session.SessionCommand
import app.bobbee.music.data.NotificationButtons

/**
 * The extra buttons in the media notification and on the lock screen (Android shows two beside previous, play and
 * next): like, shuffle and repeat, as chosen in Settings › Playback. They're the app's own commands rather than the
 * player's, because shuffle and repeat are Bobbee's queue (see [PlayerHub.toggleShuffle]), not ExoPlayer's modes.
 */
object NotificationControls {
    const val LIKE = "app.bobbee.music.LIKE"
    const val SHUFFLE = "app.bobbee.music.SHUFFLE"
    const val REPEAT = "app.bobbee.music.REPEAT"

    private val like = SessionCommand(LIKE, Bundle.EMPTY)
    private val shuffle = SessionCommand(SHUFFLE, Bundle.EMPTY)
    private val repeat = SessionCommand(REPEAT, Bundle.EMPTY)
    val commands = listOf(like, shuffle, repeat)

    fun buttons(which: NotificationButtons, liked: Boolean, canLike: Boolean, shuffled: Boolean, repeat: Int): List<CommandButton> = buildList {
        if (which.like && canLike) {
            add(
                CommandButton.Builder(if (liked) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED)
                    .setDisplayName(if (liked) "In favourites" else "Favourite")
                    .setSessionCommand(like)
                    .setSlots(CommandButton.SLOT_OVERFLOW)
                    .build(),
            )
        }
        if (which.shuffle) {
            add(
                CommandButton.Builder(if (shuffled) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF)
                    .setDisplayName(if (shuffled) "Shuffle on" else "Shuffle")
                    .setSessionCommand(shuffle)
                    .setSlots(CommandButton.SLOT_OVERFLOW)
                    .build(),
            )
        }
        if (which.repeat) {
            val (icon, name) = when (repeat) {
                Player.REPEAT_MODE_ALL -> CommandButton.ICON_REPEAT_ALL to "Repeat all"
                Player.REPEAT_MODE_ONE -> CommandButton.ICON_REPEAT_ONE to "Repeat one"
                else -> CommandButton.ICON_REPEAT_OFF to "Repeat"
            }
            add(CommandButton.Builder(icon).setDisplayName(name).setSessionCommand(this@NotificationControls.repeat).setSlots(CommandButton.SLOT_OVERFLOW).build())
        }
    }
}
