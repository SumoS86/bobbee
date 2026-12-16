@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.bobbee.music.ui.screens.settings

import android.os.Build
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Swipe
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bobbee.music.data.MotionStyle
import app.bobbee.music.data.SettingsPage
import app.bobbee.music.data.VelvetFinish
import app.bobbee.music.ui.components.ConnectedChoice
import app.bobbee.music.ui.theme.LocalAppGraph

/**
 * Appearance › Effects: each effect on its own, with what it costs. Changing one by hand turns the look into Custom
 * unless it happens to match a preset again.
 */
@Composable
fun EffectsSettings(focus: String?) {
    val graph = LocalAppGraph.current
    val s by graph.settings.settings.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    fun edit(block: (app.bobbee.music.data.Settings) -> app.bobbee.music.data.Settings) = graph.settings.update(block)

    SettingsScaffold(SettingsPage.Effects.title, focus) {
        SettingsGroup("Preset", first = true)
        LookPresetChooser(0, 1, id = "look-preset")

        SettingsGroup("Surfaces")
        Block(0, 1, "velvet") {
            Text("Velvet finish", style = MaterialTheme.typography.bodyLarge)
            Text(
                when (s.lookVelvet) {
                    VelvetFinish.Off -> "Plain surfaces"
                    VelvetFinish.Sheen -> "A soft sheen across cards and backgrounds"
                    VelvetFinish.Full -> "Sheen and a fine fabric grain, drawn over every card and background"
                },
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
            )
            ConnectedChoice(VelvetFinish.entries, s.lookVelvet, { it.label }, { v -> edit { it.copy(lookVelvet = v) } }, Modifier.fillMaxWidth())
        }

        SettingsGroup("Motion")
        Block(0, 3, "motion-style") {
            Text("Motion", style = MaterialTheme.typography.bodyLarge)
            Text(
                when (s.lookMotion) {
                    MotionStyle.Reduced -> "Quick and plain: screens fade rather than slide"
                    MotionStyle.Standard -> "Smooth, settling without a bounce"
                    MotionStyle.Expressive -> "Springy, with a little bounce"
                },
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
            )
            ConnectedChoice(MotionStyle.entries, s.lookMotion, { it.label }, { m -> edit { it.copy(lookMotion = m) } }, Modifier.fillMaxWidth())
        }
        SwitchRow(
            1, 3, "entrances", "Staggered entrances", "Rows and cards fade and lift in one after another as a screen opens",
            Icons.Rounded.Animation, s.lookEntrances,
        ) { on -> edit { it.copy(lookEntrances = on) } }
        SwitchRow(
            2, 3, "artwork-motion", "Artwork motion", "The artwork morphs into a circle on pause and turns slowly while playing",
            Icons.Rounded.Album, s.lookArtworkMotion,
        ) { on -> edit { it.copy(lookArtworkMotion = on) } }

        SettingsGroup("While playing")
        SwitchRow(
            0, 3, "wave-animation", "Wave animation", "The wave drifts along while a song plays: the seekbar in the player and on the lyrics page (when it's Wavy), and the mini player's. While it moves, the seekbar redraws every frame and the mini player about 30 times a second",
            Icons.Rounded.Waves, s.lookWave,
        ) { on -> edit { it.copy(lookWave = on) } }
        SwitchRow(
            1, 3, "playing-bars", "Playing bars", "The bars on the playing song bounce. Redraws every frame while they're on screen",
            Icons.Rounded.BarChart, s.lookBars,
        ) { on -> edit { it.copy(lookBars = on) } }
        val warpWorks = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        SwitchRow(
            2, 3, "warp", "Mini player warp", "The mini player bends as you swipe it. Without it, it stretches and fades",
            Icons.Rounded.Swipe, s.lookWarp && warpWorks,
            enabled = warpWorks, reason = "Needs Android 13 or newer",
        ) { on -> edit { it.copy(lookWarp = on) } }
        SettingsFooter(
            "Battery Saver and heat can switch these down for a while (see Appearance), and Android's Remove animations " +
                "setting always turns the motion off. Nothing here changes your colours or theme.",
        )
    }
}
