@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.bobbee.music.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bobbee.music.data.Settings
import app.bobbee.music.playback.EqBandHz
import app.bobbee.music.playback.EqPresetNames
import app.bobbee.music.playback.EqPresets
import app.bobbee.music.playback.SleepTimer
import app.bobbee.music.ui.LocalActions
import app.bobbee.music.ui.components.BandSlider
import app.bobbee.music.ui.components.ConnectedChoice
import app.bobbee.music.ui.components.GroupRow
import app.bobbee.music.ui.components.SegmentedColumn
import app.bobbee.music.ui.components.TopBar
import app.bobbee.music.ui.theme.LocalAppGraph
import kotlin.math.abs
import kotlin.math.roundToInt

private sealed class SleepChoice(val label: String) {
    data object Off : SleepChoice("Off")
    data class Min(val m: Int) : SleepChoice("$m min")
    data class Tracks(val n: Int) : SleepChoice(if (n == 1) "1 track" else "$n tracks")
}

@Composable
fun SoundScreen() {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val hub = graph.player
    val s by graph.settings.settings.collectAsStateWithLifecycle()
    val sleep by hub.sleep.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    fun edit(block: (Settings) -> Settings) = graph.settings.update(block)

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        TopBar("Sound", onBack = actions::back) {
            TextButton(onClick = {
                edit { it.copy(eqEnabled = false, eqPreset = "flat", eqBands = List(5) { 0f }, loudnessDb = 0f, speed = 1f, pitchSemitones = 0f) }
                hub.cancelSleep()
            }) { Text("Reset") }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Equalizer
            Surface(color = cs.surfaceContainer, shape = app.bobbee.music.ui.theme.corners(28.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Equalizer", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight(760))
                            if (!hub.effectsAvailable) Text("Not supported on this device", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                        }
                        Switch(checked = s.eqEnabled, onCheckedChange = { on -> edit { it.copy(eqEnabled = on) } }, enabled = hub.effectsAvailable)
                    }
                    if (s.eqEnabled && s.eqBands.any { it > 0f }) {
                        Text(
                            "Boosted bands won't distort: everything is turned down by the biggest boost to make room.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (EqPresets.keys + "custom").forEach { key ->
                            FilterChip(
                                selected = s.eqPreset == key,
                                onClick = {
                                    edit { cur -> EqPresets[key]?.let { cur.copy(eqPreset = key, eqBands = it, eqEnabled = true) } ?: cur.copy(eqPreset = "custom") }
                                },
                                label = { Text(EqPresetNames[key] ?: key) },
                                shape = app.bobbee.music.ui.components.animatedCorner(s.eqPreset == key),
                            )
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 4.dp).alpha(if (s.eqEnabled) 1f else 0.45f),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        s.eqBands.forEachIndexed { i, v ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(signed(v), style = MaterialTheme.typography.labelLarge, color = cs.primary)
                                val hz = EqBandHz[i]
                                val name = if (hz >= 1000) "${if (hz % 1000 == 0) hz / 1000 else hz / 1000f}k" else "$hz"
                                BandSlider(
                                    value = v,
                                    range = app.bobbee.music.data.SettingRanges.eqBand,
                                    enabled = s.eqEnabled,
                                    label = "$name hertz band",
                                    onChange = { nv -> edit { cur -> cur.copy(eqBands = cur.eqBands.toMutableList().also { it[i] = nv }, eqPreset = "custom") } },
                                )
                                Text("$name Hz", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                            }
                        }
                    }
                    if (hub.preciseEqAvailable) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(app.bobbee.music.ui.theme.corners(16.dp))
                                .toggleable(value = s.preciseEq, role = androidx.compose.ui.semantics.Role.Switch) { on -> edit { it.copy(preciseEq = on) } }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Precise equalizer", style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    "Ten smooth bands following these five, and a limiter that stops peaks distorting. Turn off if it sounds wrong on your phone.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                            Switch(checked = s.preciseEq, onCheckedChange = null, modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                }
            }

            // Loudness, speed, pitch
            SegmentedColumn {
                SliderRow(0, 3, "Loudness boost", { "+${it.roundToInt()} dB" }, s.loudnessDb, app.bobbee.music.data.SettingRanges.loudness, 11) { v -> edit { it.copy(loudnessDb = v) } }
                SliderRow(1, 3, "Speed", { "%.2f×".format((it * 20).roundToInt() / 20f) }, s.speed, app.bobbee.music.data.SettingRanges.speed, 0) { v -> edit { it.copy(speed = (v * 20).roundToInt() / 20f) } }
                SliderRow(2, 3, "Pitch", { "${signed(it)} st" }, s.pitchSemitones, app.bobbee.music.data.SettingRanges.pitch, 11) { v -> edit { it.copy(pitchSemitones = v.roundToInt().toFloat()) } }
            }

            // Sleep timer
            Surface(color = cs.surfaceContainer, shape = app.bobbee.music.ui.theme.corners(28.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.Bedtime, null, tint = cs.primary)
                        Text("Sleep timer", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight(760), modifier = Modifier.weight(1f))
                        Text(
                            when (val t = sleep) {
                                SleepTimer.Off -> "Not set"
                                is SleepTimer.Minutes -> "Stops at " + java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(t.endsAt)
                                is SleepTimer.Tracks -> "After ${t.remaining} more ${if (t.remaining == 1) "track" else "tracks"}"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    val selected: SleepChoice = when (val t = sleep) {
                        SleepTimer.Off -> SleepChoice.Off
                        is SleepTimer.Minutes -> SleepChoice.Min(t.minutes)
                        is SleepTimer.Tracks -> SleepChoice.Tracks(t.total)
                    }
                    fun pick(c: SleepChoice) = when (c) {
                        SleepChoice.Off -> hub.cancelSleep()
                        is SleepChoice.Min -> hub.setSleepMinutes(c.m)
                        is SleepChoice.Tracks -> hub.setSleepTracks(c.n)
                    }
                    ConnectedChoice(listOf(SleepChoice.Off, SleepChoice.Min(15), SleepChoice.Min(30), SleepChoice.Min(60)), selected, { it.label }, ::pick, Modifier.fillMaxWidth())
                    ConnectedChoice(listOf(SleepChoice.Tracks(1), SleepChoice.Tracks(3), SleepChoice.Tracks(5)), selected, { it.label }, ::pick, Modifier.fillMaxWidth())
                }
            }
            // Set-once options (fades, crossfade, ReplayGain) live in Settings › Playback.
            GroupRow(
                0, 1, "More in Settings",
                subtitle = "Fades, crossfade and volume normalisation, under Playback",
                icon = Icons.Rounded.PlayCircle,
                onClick = { actions.settings(app.bobbee.music.data.SettingsPage.Playback) },
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

private fun signed(v: Float): String {
    val r = v.roundToInt()
    return when {
        r > 0 -> "+$r"
        r < 0 -> "−${abs(r)}"
        else -> "0"
    }
}

@Composable
private fun SliderRow(index: Int, count: Int, label: String, value: (Float) -> String, v: Float, range: ClosedFloatingPointRange<Float>, steps: Int, onChange: (Float) -> Unit) {
    val cs = MaterialTheme.colorScheme
    // Follow the slider locally while dragging and save once it is let go.
    var local by remember(v) { mutableFloatStateOf(v) }
    Surface(color = cs.surfaceContainer, shape = app.bobbee.music.ui.components.segmentShape(index, count)) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text(value(local), style = MaterialTheme.typography.labelLarge, color = cs.primary)
            }
            Slider(value = local, onValueChange = { local = it }, onValueChangeFinished = { onChange(local) }, valueRange = range, steps = steps)
        }
    }
}
