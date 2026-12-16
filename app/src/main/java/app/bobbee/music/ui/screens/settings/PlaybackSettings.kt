@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.bobbee.music.ui.screens.settings

import app.bobbee.music.data.SettingsPage
import app.bobbee.music.data.SettingsRegistry
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Slider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bobbee.music.data.ReplayGainMode
import app.bobbee.music.data.Settings
import app.bobbee.music.ui.components.ConnectedChoice
import app.bobbee.music.ui.theme.LocalAppGraph
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * How songs play: fades and crossfade, ReplayGain, and when a listen counts. The equalizer, speed, pitch and sleep
 * timer stay in the player's Sound panel, where they're changed while listening; the last row opens it.
 */
@Composable
fun PlaybackSettings(focus: String?) {
    val graph = LocalAppGraph.current
    val s by graph.settings.settings.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    val open = rememberSettingOpener()
    val avail = rememberAvailability()
    fun edit(block: (Settings) -> Settings) = graph.settings.update(block)

    SettingsScaffold(SettingsPage.Playback.title, focus) {
        SettingsGroup("Transitions", first = true)
        SwitchRow(
            0, 2, "fade-play-pause", "Fade on play and pause", "Eases the volume in and out, and dips it when you skip",
            Icons.Rounded.VolumeDown, s.fadePlayPause,
        ) { on -> edit { it.copy(fadePlayPause = on) } }
        BetweenSongs(1, 2, s) { block -> edit(block) }
        SettingsFooter("Albums played in order stay gapless, and songs you skip to start straight away.")

        SettingsGroup("Volume normalisation")
        Block(0, 4, "replaygain") {
            Text("ReplayGain", style = MaterialTheme.typography.bodyLarge)
            Text(
                when (s.replayGain) {
                    ReplayGainMode.Off -> "Off: songs play at the level they were made"
                    ReplayGainMode.Track -> "Every song plays at its own level"
                    ReplayGainMode.Album -> "Songs play at their album's level, so quiet tracks stay quiet"
                    ReplayGainMode.Auto -> "Album levels while an album plays in order, each song's own otherwise"
                },
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
            )
            ConnectedChoice(ReplayGainMode.entries, s.replayGain, { it.label }, { mode -> edit { it.copy(replayGain = mode) } }, Modifier.fillMaxWidth())
        }
        val rgOn = s.replayGain != ReplayGainMode.Off
        val rgOff = "Turn on ReplayGain first"
        SliderRow(
            1, 4, "replaygain-preamp", "Pre-amp", "Added to every song's ReplayGain level",
            s.replayGainPreampDb, app.bobbee.music.data.SettingRanges.replayGainPreamp, 23, { "${signed(it)} dB" }, enabled = rgOn, reason = rgOff,
        ) { v -> edit { it.copy(replayGainPreampDb = v.roundToInt().toFloat()) } }
        SliderRow(
            2, 4, "replaygain-fallback", "Songs without ReplayGain", "The level for songs whose tags have none",
            s.replayGainFallbackDb, app.bobbee.music.data.SettingRanges.replayGainFallback, 11, { "${signed(it)} dB" }, enabled = rgOn, reason = rgOff,
        ) { v -> edit { it.copy(replayGainFallbackDb = v.roundToInt().toFloat()) } }
        SwitchRow(
            3, 4, "prevent-clipping", "Prevent clipping", "Never turn a song up past its loudest peak",
            Icons.Rounded.Compress, s.preventClipping, enabled = rgOn, reason = rgOff,
        ) { on -> edit { it.copy(preventClipping = on) } }
        SettingsFooter("ReplayGain evens out the volume between songs, using the levels saved in your files' tags. Files without them play as they are, or at the level set above.")

        SettingsGroup("Behaviour")
        SwitchRow(
            0, 5, "skip-silence", "Skip silence", "Trims quiet gaps inside tracks", Icons.Rounded.Speed, s.skipSilence,
        ) { on -> edit { it.copy(skipSilence = on) } }
        SwitchRow(
            1, 5, "resume-headphones", "Resume on headphones", "Carries on when headphones reconnect after unplugging",
            Icons.Rounded.Headphones, s.resumeOnHeadphones,
        ) { on -> edit { it.copy(resumeOnHeadphones = on) } }
        SwitchRow(
            2, 5, "pause-muted", "Pause when muted", "Pauses when the volume is turned right down, and carries on when it comes back up",
            Icons.AutoMirrored.Rounded.VolumeOff, s.pauseWhenMuted,
        ) { on -> edit { it.copy(pauseWhenMuted = on) } }
        SliderRow(
            3, 5, "listen-count", "Count a listen after", "Of the track, or 4 minutes, whichever comes first",
            s.listenPercent.toFloat(), with(app.bobbee.music.data.SettingRanges) { listenPercent.floats }, 13, { "${it.toInt()}%" },
        ) { v -> edit { it.copy(listenPercent = v.toInt()) } }
        Block(4, 5, "notification-buttons") {
            Text("Notification buttons", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Beside previous, play and next, in the notification and on the lock screen",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            app.bobbee.music.ui.components.ConnectedChoice(
                app.bobbee.music.data.NotificationButtons.entries, s.notificationButtons, { it.label },
                { v -> edit { it.copy(notificationButtons = v) } }, Modifier.fillMaxWidth(), fitLabels = true,
            )
        }

        SettingsGroup("In the player")
        LinkRow(
            0, 1, null, "Sound", if (avail.playerReady) "Equalizer, loudness boost, speed, pitch and sleep timer" else "Opens from the player, once something is playing",
            Icons.Rounded.GraphicEq, enabled = avail.playerReady,
        ) { SettingsRegistry.byId("equalizer")?.let(open) }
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

/** What happens between songs: nothing, one fading out before the next fades in, or the two overlapping. */
private enum class Between(val label: String) { Off("Off"), Fade("Fade"), Crossfade("Crossfade") }

private val Settings.between: Between
    get() = when {
        fadeBetweenSeconds <= 0 -> Between.Off
        crossfade -> Between.Crossfade
        else -> Between.Fade
    }

/**
 * "Between songs": Off, Fade or Crossfade, and how long. It's stored as before (a length of 0 is Off, and the crossfade
 * switch picks overlap), plus the last length, so switching Off and back on keeps it.
 */
@Composable
private fun BetweenSongs(index: Int, count: Int, s: Settings, edit: ((Settings) -> Settings) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val mode = s.between
    val on = mode != Between.Off
    val length = if (on) s.fadeBetweenSeconds else s.lastFadeSeconds
    var local by remember(length) { mutableFloatStateOf(length.toFloat()) }
    Block(index, count, "between-songs", alsoIds = listOf("crossfade")) {
        Text("Between songs", style = MaterialTheme.typography.bodyLarge)
        Text(
            when (mode) {
                Between.Off -> "Each song plays to its end, then the next starts"
                Between.Fade -> "Each song fades out, then the next fades in"
                Between.Crossfade -> "The next song fades in while this one fades out"
            },
            style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
        )
        ConnectedChoice(Between.entries, mode, { it.label }, { m ->
            edit { cur ->
                val secs = if (cur.fadeBetweenSeconds > 0) cur.fadeBetweenSeconds else cur.lastFadeSeconds.coerceIn(app.bobbee.music.data.SettingRanges.fadeLength)
                when (m) {
                    Between.Off -> cur.copy(fadeBetweenSeconds = 0, crossfade = false, lastFadeSeconds = secs)
                    Between.Fade -> cur.copy(fadeBetweenSeconds = secs, crossfade = false, lastFadeSeconds = secs)
                    Between.Crossfade -> cur.copy(fadeBetweenSeconds = secs, crossfade = true, lastFadeSeconds = secs)
                }
            }
        }, Modifier.fillMaxWidth())
        val dim = if (on) Modifier else Modifier.alpha(0.45f)
        Row(dim.padding(top = 4.dp)) {
            Text("Length", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text("${local.roundToInt()} s", style = MaterialTheme.typography.labelLarge, color = cs.primary)
        }
        if (!on) Text("Choose Fade or Crossfade first", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
        Slider(
            value = local,
            onValueChange = { local = it },
            onValueChangeFinished = {
                val v = local.roundToInt().coerceIn(app.bobbee.music.data.SettingRanges.fadeLength)
                edit { it.copy(fadeBetweenSeconds = v, lastFadeSeconds = v) }
            },
            valueRange = with(app.bobbee.music.data.SettingRanges) { fadeLength.floats },
            steps = 10,
            enabled = on,
            modifier = Modifier.semantics { contentDescription = "Length between songs" },
        )
    }
}
