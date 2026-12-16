@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.bobbee.music.ui.screens.settings

import app.bobbee.music.data.SettingsPage
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bobbee.music.data.ArtShape
import app.bobbee.music.data.ColorSource
import app.bobbee.music.data.SchemePreset
import app.bobbee.music.data.ThemeMode
import app.bobbee.music.ui.components.ConnectedChoice
import app.bobbee.music.ui.components.PolygonShape
import app.bobbee.music.ui.components.polygon
import app.bobbee.music.ui.theme.LocalAppGraph
import app.bobbee.music.ui.theme.Schemes

val ColorSource.label: String
    get() = when (this) {
        ColorSource.Artwork -> "Artwork"
        ColorSource.Wallpaper -> "Wallpaper"
        ColorSource.Preset -> "Preset"
    }

@Composable
fun AppearanceSettings(focus: String?) {
    val graph = LocalAppGraph.current
    val s by graph.settings.settings.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    val actions = app.bobbee.music.ui.LocalActions.current
    fun edit(block: (app.bobbee.music.data.Settings) -> app.bobbee.music.data.Settings) = graph.settings.update(block)

    SettingsScaffold(SettingsPage.Appearance.title, focus) {
        SettingsGroup("Colours", first = true)
        Block(0, 4, "theme") {
            Text("Theme", style = MaterialTheme.typography.bodyLarge)
            ConnectedChoice(ThemeMode.entries.toList(), s.themeMode, { it.name }, { m -> edit { it.copy(themeMode = m) } }, Modifier.fillMaxWidth())
        }
        SwitchRow(
            1, 4, "pure-black", "Pure black", "Black backgrounds in the dark theme, for OLED screens",
            Icons.Rounded.DarkMode, s.pureBlack,
            enabled = s.themeMode != ThemeMode.Light, reason = "Only used by the dark theme",
        ) { on -> edit { it.copy(pureBlack = on) } }
        Block(2, 4, "colour-source") {
            Text("Colours from", style = MaterialTheme.typography.bodyLarge)
            ConnectedChoice(ColorSource.entries.toList(), s.colorSource, { it.label }, { c -> edit { it.copy(colorSource = c) } }, Modifier.fillMaxWidth())
            Text(
                when (s.colorSource) {
                    ColorSource.Artwork -> "The app recolours to match what's playing."
                    ColorSource.Wallpaper -> "Follows your wallpaper, or the colour picked in Wallpaper & style."
                    ColorSource.Preset -> "Always uses the preset below."
                },
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
            )
        }
        Block(3, 4, "preset") {
            Text("Preset colour", style = MaterialTheme.typography.bodyLarge)
            Text(
                if (s.colorSource == ColorSource.Preset) "Used everywhere" else "Used when nothing is playing, or the artwork or wallpaper has no colour",
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
            )
            PresetSwatches(s.preset, { p -> edit { it.copy(preset = p) } })
        }

        SettingsGroup("Effects")
        LookPresetChooser(0, 3)
        LinkRow(
            1, 3, null, SettingsPage.Effects.title, "Fine-tune each effect: the velvet finish, motion and animations",
            SettingsPage.Effects.icon,
        ) { actions.go(SettingsPage.Effects.route) }
        SwitchRow(
            2, 3, "look-auto", "Battery Saver switches to Performance", "Also while the phone is running hot",
            Icons.Rounded.BatterySaver, s.lookAuto,
        ) { on -> edit { it.copy(lookAuto = on) } }
        SettingsFooter("Android's Remove animations setting is always followed, whatever is chosen here.")

        SettingsGroup("Song lists")
        SongListsPreview()
        Block(1, 5, "track-row-size") {
            Text("Row size", style = MaterialTheme.typography.bodyLarge)
            ConnectedChoice(app.bobbee.music.data.TrackRowSize.entries, s.trackRowSize, { it.label }, { v -> edit { it.copy(trackRowSize = v) } }, Modifier.fillMaxWidth())
        }
        Block(2, 5, "track-row-extra") {
            Text("Extra line", style = MaterialTheme.typography.bodyLarge)
            Text("Under the title and artist", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            ConnectedChoice(app.bobbee.music.data.TrackExtraLine.entries, s.trackRowExtra, { it.label }, { v -> edit { it.copy(trackRowExtra = v) } }, Modifier.fillMaxWidth())
        }
        SwitchRow(
            3, 5, "track-row-artwork", "Artwork in lists", "A small cover beside each song", Icons.Rounded.Image, s.trackRowArtwork,
        ) { on -> edit { it.copy(trackRowArtwork = on) } }
        SwitchRow(
            4, 5, "track-row-heart", "Heart on favourites", "A small heart beside your favourites", Icons.Rounded.FavoriteBorder, s.trackRowHeart,
        ) { on -> edit { it.copy(trackRowHeart = on) } }

        SettingsGroup("Shapes")
        Block(0, 1, "roundness") {
            Text("Roundness", style = MaterialTheme.typography.bodyLarge)
            Text("Corners of cards, rows, artwork and panels. Pill-shaped buttons stay round.", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            ConnectedChoice(app.bobbee.music.data.Roundness.entries, s.roundness, { it.label }, { v -> edit { it.copy(roundness = v) } }, Modifier.fillMaxWidth())
        }

        SettingsGroup("Player")
        Block(0, 1, "art-shape") {
            Text("Artwork shape", style = MaterialTheme.typography.bodyLarge)
            Text("Morphs into a circle when paused", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ArtShape.entries.forEach { shape ->
                    val selected = s.artShape == shape
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier
                                .size(52.dp)
                                .clip(app.bobbee.music.ui.theme.corners(16.dp))
                                .background(if (selected) cs.secondaryContainer else Color.Transparent)
                                .selectable(selected, role = Role.RadioButton) { edit { it.copy(artShape = shape) } }
                                .semantics { contentDescription = shape.label },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.size(36.dp).clip(PolygonShape(shape.polygon())).background(if (selected) cs.primary else cs.outline))
                        }
                        Text(shape.label, style = MaterialTheme.typography.labelMedium, color = if (selected) cs.primary else cs.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** A real song row at the top of the group, so changes show straight away. */
@Composable
private fun SongListsPreview() {
    val graph = LocalAppGraph.current
    val state by graph.player.state.collectAsStateWithLifecycle()
    val library by graph.library.library.collectAsStateWithLifecycle()
    val track = state.current ?: library.tracks.firstOrNull()
    androidx.compose.material3.Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = app.bobbee.music.ui.components.segmentShape(0, 5),
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (track == null) {
            Text("Your songs will show like this", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp))
        } else {
            app.bobbee.music.ui.components.TrackRow(
                track = track, swipe = false, selectable = false, showMoreButton = false, onClick = {},
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }
    }
}

/** The preset colours as swatches in a row that scrolls: each one the preset's container with its primary inside. */
@Composable
fun PresetSwatches(selected: SchemePreset, onSelect: (SchemePreset) -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SchemePreset.entries.forEach { p ->
            val sc = remember(p) { Schemes.build(p.seed, dark = false, pureBlack = false) }
            val on = selected == p
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier
                        .size(52.dp)
                        .clip(if (on) PolygonShape(MaterialShapes.Cookie9Sided) else CircleShape)
                        .background(sc.primaryContainer)
                        .selectable(on, role = Role.RadioButton) { onSelect(p) }
                        .semantics { contentDescription = p.label },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(22.dp).clip(CircleShape).background(sc.primary))
                }
                Text(p.label, style = MaterialTheme.typography.labelMedium, color = if (on) cs.primary else cs.onSurfaceVariant)
            }
        }
    }
}
