@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.bobbee.music.ui.screens.settings

import app.bobbee.music.ui.components.AccentButton

import app.bobbee.music.data.SettingsPage
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.CallSplit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bobbee.music.data.NameSplitter
import app.bobbee.music.data.TagWriter
import app.bobbee.music.ui.LocalActions
import app.bobbee.music.ui.components.GroupRow
import app.bobbee.music.ui.components.PolygonShape
import app.bobbee.music.ui.components.segmentShape
import app.bobbee.music.ui.theme.LocalAppGraph
import app.bobbee.music.ui.theme.velvet
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.text.NumberFormat

/** [TagWriter.hasFileAccess], checked again whenever the screen comes back. */
@Composable
fun rememberFileAccess(): Boolean {
    val context = LocalContext.current
    var access by remember { mutableStateOf(TagWriter.hasFileAccess(context)) }
    LifecycleResumeEffect(Unit) {
        access = TagWriter.hasFileAccess(context)
        onPauseOrDispose {}
    }
    return access
}

/**
 * Asks for [TagWriter.hasFileAccess]: opens Android's page for all-files access. Android 10 has a question to answer
 * instead, or the app's page in Android's settings once it's been refused for good and Android no longer asks.
 */
@Composable
fun rememberAskFileAccess(): () -> Unit {
    val context = LocalContext.current
    val activity = androidx.activity.compose.LocalActivity.current
    val actions = LocalActions.current
    // Some devices leave the page for all-files access out; the app's own page is the next best.
    fun open(vararg pages: String) {
        val opened = pages.any { page -> runCatching { context.startActivity(Intent(page, Uri.parse("package:${context.packageName}"))) }.isSuccess }
        if (!opened) actions.snack("Couldn't open Android's settings")
    }
    // Android says so after a first refusal, and no longer once it's for good.
    fun refusedOnce() = activity?.shouldShowRequestPermissionRationale(TagWriter.WRITE_PERMISSION) == true
    var before by remember { mutableStateOf(false) }
    val question = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { allowed -> if (!allowed && !before && !refusedOnce()) open(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS) }
    return {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            open(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        } else {
            before = refusedOnce()
            question.launch(TagWriter.WRITE_PERMISSION)
        }
    }
}

@Composable
fun LibrarySettings(focus: String?) {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by graph.settings.settings.collectAsStateWithLifecycle()
    val indexer by graph.library.indexer.collectAsStateWithLifecycle()
    val library by graph.library.library.collectAsStateWithLifecycle()
    val fileAccess = rememberFileAccess()
    val askFileAccess = rememberAskFileAccess()
    val cs = MaterialTheme.colorScheme

    SettingsScaffold(SettingsPage.Library.title, focus) {
        SettingsGroup("Scan", first = true)
        Surface(
            color = cs.primaryContainer, contentColor = cs.onPrimaryContainer, shape = segmentShape(0, 1),
            modifier = Modifier.fillMaxWidth().settingAnchor("rescan", segmentShape(0, 1)),
        ) {
            Column(Modifier.velvet(1.3f).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (indexer.scanning) {
                        LoadingIndicator(Modifier.size(48.dp), color = cs.primary)
                    } else {
                        Box(Modifier.size(44.dp).clip(PolygonShape(MaterialShapes.Cookie9Sided)).background(cs.primary))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (indexer.scanning) "Indexing" else "${NumberFormat.getIntegerInstance().format(library.tracks.size)} songs",
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight(760),
                        )
                        Text("${library.albums.size} albums · ${library.folders.size} folders", style = MaterialTheme.typography.bodyMedium)
                        if (indexer.lastScan > 0) {
                            Text(
                                "Scanned " + DateFormat.getTimeInstance(DateFormat.SHORT).format(indexer.lastScan) +
                                    (if (indexer.duplicates > 0) " · ${indexer.duplicates} duplicate ${if (indexer.duplicates == 1) "copy" else "copies"} merged" else "") +
                                    (if (indexer.tagsPending > 0) " · reading tags, ${indexer.tagsPending} left" else "") +
                                    if (indexer.skippedShort > 0) " · ${indexer.skippedShort} short files skipped" else "",
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                    AccentButton(
                        onClick = { scope.launch { graph.library.rescan(full = true) } },
                        enabled = !indexer.scanning,
                    ) { Text("Rescan") }
                }
                if (indexer.scanning) LinearWavyProgressIndicator(Modifier.fillMaxWidth(), color = cs.primary, trackColor = cs.surfaceContainerLowest)
            }
        }
        SettingsFooter("New and changed songs are picked up by themselves. Rescan reads every file again from the start.")

        SettingsGroup("Sources")
        val access = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        val rows = if (access) 3 else 2
        LinkRow(
            0, rows, null, SettingsPage.Folders.title,
            when (val n = s.excludedFolders.size) {
                0 -> "Every folder with music is included"
                1 -> "1 folder left out"
                else -> "$n folders left out"
            },
            Icons.Rounded.Folder,
        ) { actions.go(SettingsPage.Folders.route) }
        SliderRow(
            1, rows, "min-length", "Minimum track length", "Shorter files (ringtones, voice notes) are left out",
            s.minTrackSeconds.toFloat(), with(app.bobbee.music.data.SettingRanges) { minTrackSeconds.floats }, 11, { if (it < 1) "Off" else "${it.toInt()} s" },
        ) { v -> graph.settings.update { it.copy(minTrackSeconds = v.toInt()) } }
        if (access) {
            GroupRow(
                2, rows, "All-files access",
                modifier = Modifier.settingAnchor("file-access", segmentShape(2, rows)),
                subtitle = if (fileAccess) "Allowed" else "Not allowed: tap to allow it in Android's settings",
                subtitleMaxLines = 5,
                icon = Icons.Rounded.FolderOpen,
                trailing = { if (!fileAccess) Text("Allow", color = cs.primary, style = MaterialTheme.typography.labelLarge) },
                onClick = askFileAccess,
            )
            SettingsFooter("All-files access lets Bobbee read .lrc lyric files and folder covers, edit tags, and save vibes and ratings into files.")
        }

        SettingsGroup("Names")
        LinkRow(
            0, 1, null, SettingsPage.Names.title,
            "Split at " + (s.artistSeparators ?: NameSplitter.DEFAULT_ARTIST_SEPARATORS).joinToString("  "),
            Icons.Rounded.CallSplit,
        ) { actions.go(SettingsPage.Names.route) }

        SettingsGroup("Hidden")
        val hiddenRows by graph.hidden.rows.collectAsStateWithLifecycle()
        var showHidden by remember { mutableStateOf(false) }
        LinkRow(
            0, 1, "hidden", "Hidden songs and artists",
            if (hiddenRows.isEmpty()) "None. Hide a song or artist from its menu to keep it out of shuffle and mixes"
            else "${hiddenRows.size} kept out of shuffle, mixes and suggestions",
            Icons.Rounded.VisibilityOff, enabled = hiddenRows.isNotEmpty(),
        ) { showHidden = true }
        if (showHidden) HiddenDialog(hiddenRows) { showHidden = false }
    }
}

/**
 * What's hidden, as a sheet: each song with its cover and each artist with their avatar, and a Show button that brings
 * it back into shuffle and mixes. It closes itself once nothing is left.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun HiddenDialog(rows: List<app.bobbee.music.data.HiddenEntity>, onDismiss: () -> Unit) {
    val graph = LocalAppGraph.current
    val library by graph.library.library.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss, containerColor = cs.surfaceContainerLow) {
        androidx.compose.foundation.layout.Column(Modifier.padding(horizontal = 16.dp)) {
            Text("Hidden", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 4.dp))
            Text(
                "Kept out of shuffle, mixes, smart playlists and suggestions. They still play when you pick them.",
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 12.dp),
            )
            androidx.compose.foundation.lazy.LazyColumn(
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(2.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
            ) {
                items(rows.size, key = { rows[it].kind + rows[it].key }) { i ->
                    val r = rows[i]
                    val song = r.kind == app.bobbee.music.data.HiddenEntity.SONG
                    val track = if (song) library.byPath[r.key] else null
                    val name = if (song) track?.title ?: r.key.substringAfterLast('/') else library.findArtist(r.key)?.name ?: r.key
                    app.bobbee.music.ui.components.GroupRow(
                        i, rows.size, name,
                        modifier = Modifier.animateItem(),
                        subtitle = if (song) track?.artist ?: "Song" else "Artist",
                        leading = {
                            if (song) app.bobbee.music.ui.components.Artwork(track, Modifier.size(44.dp), app.bobbee.music.ui.theme.corners(12.dp))
                            else app.bobbee.music.ui.screens.ArtistAvatar(name, 44)
                        },
                        trailing = {
                            androidx.compose.material3.FilledTonalButton(onClick = { graph.hidden.show(r) }) { Text("Show") }
                        },
                        container = cs.surfaceContainerHigh,
                        role = null,
                    )
                }
            }
        }
    }
    // Everything shown again: nothing left to list.
    androidx.compose.runtime.LaunchedEffect(rows.isEmpty()) { if (rows.isEmpty()) onDismiss() }
}
