@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.bobbee.music.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bobbee.music.data.MiniArtwork
import app.bobbee.music.data.MiniSeekbar
import app.bobbee.music.data.PlayerBackground
import app.bobbee.music.data.PlayerLayout
import app.bobbee.music.data.PlayerButton
import app.bobbee.music.data.SeekbarStyle
import app.bobbee.music.data.Settings
import app.bobbee.music.data.SettingsPage
import app.bobbee.music.ui.components.ConnectedChoice
import app.bobbee.music.ui.theme.LocalAppGraph

val PlayerButton.icon: ImageVector
    get() = when (this) {
        PlayerButton.Lyrics -> Icons.Rounded.Lyrics
        PlayerButton.Queue -> Icons.AutoMirrored.Rounded.QueueMusic
        PlayerButton.Shuffle -> Icons.Rounded.Shuffle
        PlayerButton.Repeat -> Icons.Rounded.Repeat
        PlayerButton.Sound -> Icons.Rounded.Tune
    }

/**
 * The player: its layout and background, the mini player's artwork and progress, how the seekbar and time look, and
 * which buttons sit under the play button.
 */
@Composable
fun PlayerSettings(focus: String?) {
    val graph = LocalAppGraph.current
    val s by graph.settings.settings.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    fun edit(block: (Settings) -> Settings) = graph.settings.update(block)

    SettingsScaffold(SettingsPage.Player.title, focus) {
        SettingsGroup("Layout", first = true)
        Block(0, 2, "player-layout") {
            Text("Layout", style = MaterialTheme.typography.bodyLarge)
            Text(
                when (s.playerLayout) {
                    PlayerLayout.Immersive -> "Large artwork over a background of its own colours"
                    PlayerLayout.FullBleed -> "The artwork edge to edge across the top, fading into the song's colour"
                },
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
            )
            ConnectedChoice(PlayerLayout.entries, s.playerLayout, { it.label }, { v -> edit { it.copy(playerLayout = v) } }, Modifier.fillMaxWidth())
        }
        Block(1, 2, "player-background") {
            Text("Background", style = MaterialTheme.typography.bodyLarge)
            Text(
                if (s.playerLayout == PlayerLayout.FullBleed) {
                    "Behind the Immersive player. Full-bleed has the song's colour behind its artwork"
                } else {
                    when (s.playerBackground) {
                        PlayerBackground.Artwork -> "The artwork, blurred, fading into the page"
                        PlayerBackground.Velvet -> "Velvet with a glow of the song's colour"
                        PlayerBackground.Accent -> "An even wash of the song's colour"
                        PlayerBackground.Gradient -> "The song's colour fading down into the page"
                    }
                },
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
            )
            ConnectedChoice(PlayerBackground.entries, s.playerBackground, { it.label }, { v -> edit { it.copy(playerBackground = v) } }, Modifier.fillMaxWidth(), fitLabels = true)
        }

        SettingsGroup("Mini player")
        Block(0, 2, "mini-artwork") {
            Text("Mini player artwork", style = MaterialTheme.typography.bodyLarge)
            Text(
                when (s.miniArtwork) {
                    MiniArtwork.Glow -> "Round, with its colours glowing behind the title"
                    MiniArtwork.Spinning -> "The artwork shape, turning while it plays, with the same glow"
                },
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
            )
            ConnectedChoice(MiniArtwork.entries, s.miniArtwork, { it.label }, { v -> edit { it.copy(miniArtwork = v) } }, Modifier.fillMaxWidth())
        }
        Block(1, 2, "mini-seekbar") {
            Text("Mini player seek bar", style = MaterialTheme.typography.bodyLarge)
            Text(
                when (s.miniSeekbar) {
                    MiniSeekbar.Ring -> "A ring around play that fills as the song goes"
                    MiniSeekbar.Wave -> "A wavy seek bar in its own pill above the mini player. Drag anywhere on it to move through the song"
                },
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
            )
            ConnectedChoice(MiniSeekbar.entries, s.miniSeekbar, { it.label }, { v -> edit { it.copy(miniSeekbar = v) } }, Modifier.fillMaxWidth())
        }

        SettingsGroup("Seekbar and time")
        Block(0, 2, "player-seekbar") {
            Text("Seekbar", style = MaterialTheme.typography.bodyLarge)
            Text(
                when (s.playerSeekbar) {
                    SeekbarStyle.Wavy -> "A wave while a song plays (it drifts, see Effects), and a thin line while it's paused"
                    SeekbarStyle.Straight -> "A thin line that opens into a plain one while you touch it"
                    SeekbarStyle.Thick -> "A thin line that opens into a bold one while you touch it, easier to see"
                },
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
            )
            ConnectedChoice(SeekbarStyle.entries, s.playerSeekbar, { it.label }, { v -> edit { it.copy(playerSeekbar = v) } }, Modifier.fillMaxWidth())
        }
        SwitchRow(
            1, 2, "player-time-left", "Show time left", "The right-hand time counts down instead of showing the song's length",
            Icons.Rounded.Timer, s.playerTimeLeft,
        ) { on -> edit { it.copy(playerTimeLeft = on) } }

        SettingsGroup("Buttons")
        ButtonsEditor(s.playerButtons) { buttons -> edit { it.copy(playerButtons = buttons) } }
        SettingsFooter(
            "The row under the play button shows the buttons that are on, in this order. With all of them off, there's no row. " +
                "The queue opens from the Up next pill or by dragging the player up, and the Sound panel is also in Settings › Playback.",
        )
    }
}

/**
 * Which buttons show, and in what order: every button in one list, the shown ones first in their order. A switch shows
 * or hides each, and the arrows move a shown one along.
 */
@Composable
private fun ButtonsEditor(shown: List<PlayerButton>, onChange: (List<PlayerButton>) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val hidden = PlayerButton.choices.filter { it !in shown }
    val all = shown + hidden
    Block(0, 1, "player-buttons") {
        all.forEach { b ->
            val on = b in shown
            val at = shown.indexOf(b)
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .toggleable(on, role = Role.Switch) { now -> onChange(if (now) shown + b else shown - b) }
                    .semantics { stateDescription = if (on) "Shown, ${at + 1} of ${shown.size}" else "Hidden" },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(b.icon, null, tint = if (on) cs.primary else cs.onSurfaceVariant, modifier = Modifier.size(22.dp))
                Text(b.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).alpha(if (on) 1f else 0.6f))
                if (on) {
                    IconButton(
                        onClick = { onChange(shown.toMutableList().apply { add(at - 1, removeAt(at)) }) },
                        enabled = at > 0,
                        modifier = Modifier.semantics { contentDescription = "Move ${b.label} earlier" },
                    ) { Icon(Icons.Rounded.KeyboardArrowUp, null) }
                    IconButton(
                        onClick = { onChange(shown.toMutableList().apply { add(at + 1, removeAt(at)) }) },
                        enabled = at < shown.lastIndex,
                        modifier = Modifier.semantics { contentDescription = "Move ${b.label} later" },
                    ) { Icon(Icons.Rounded.KeyboardArrowDown, null) }
                }
                Switch(checked = on, onCheckedChange = null)
            }
        }
    }
}
