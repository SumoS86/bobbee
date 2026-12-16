@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package app.bobbee.music.ui.screens

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material.icons.rounded.ArrowDropDown
import kotlinx.coroutines.launch
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bobbee.music.data.Track
import app.bobbee.music.data.Vibes
import app.bobbee.music.data.tracksCount
import app.bobbee.music.ui.LocalActions
import app.bobbee.music.ui.Routes
import app.bobbee.music.ui.components.BigTitle
import app.bobbee.music.ui.components.EmptyState
import app.bobbee.music.ui.components.GroupRow
import app.bobbee.music.ui.components.Mosaic
import app.bobbee.music.ui.components.PolygonShape
import app.bobbee.music.ui.components.SectionTitle
import app.bobbee.music.ui.components.TopBar
import app.bobbee.music.ui.components.TrackRow
import app.bobbee.music.ui.components.VibeChip
import app.bobbee.music.ui.components.enterOnce
import app.bobbee.music.ui.components.pressScale
import app.bobbee.music.ui.components.shapeFor
import app.bobbee.music.ui.theme.LocalAppGraph
import app.bobbee.music.ui.theme.velvet
import app.bobbee.music.ui.components.miniPadding

/** Playlists tab: liked songs, vibes and your playlists. */
@Composable
fun PlaylistsScreen() {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val library by graph.library.library.collectAsStateWithLifecycle()
    val playlists by graph.history.playlists.collectAsState(initial = emptyList())
    val covers by graph.history.playlistCovers.collectAsState(initial = emptyMap())
    val liked by graph.history.likedTracks.collectAsState(initial = emptyList())
    val vibeCounts by graph.history.vibeCounts.collectAsState(initial = emptyList())
    val byPath by graph.history.vibesByPath.collectAsStateWithLifecycle()
    val smart by graph.history.smartPlaylists.collectAsStateWithLifecycle()
    val smartTracks by graph.history.smartTracksAll.collectAsState(initial = emptyMap())
    var creating by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // An M3U/M3U8 playlist from another app becomes a playlist here, matched to your files.
    val importer = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            graph.keeping.importM3u(uri, library)
                .onSuccess { (name, tracks) ->
                    if (tracks.isEmpty()) actions.snack("None of that playlist's songs are in your library")
                    else {
                        graph.history.createPlaylist(name, tracks.map { it.path })
                        actions.snack("Imported “$name”: ${tracks.size} ${if (tracks.size == 1) "song" else "songs"}")
                    }
                }
                .onFailure { actions.snack("Couldn't read that playlist") }
        }
    }

    val vibeTracks = remember(byPath, library) {
        val m = HashMap<String, MutableList<Track>>()
        byPath.forEach { (path, vibes) -> library.byPath[path]?.let { t -> vibes.forEach { v -> m.getOrPut(v) { ArrayList() }.add(t) } } }
        m
    }

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = miniPadding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item(key = "title") {
            app.bobbee.music.ui.components.TitleText("Playlists", Modifier.padding(start = 4.dp, bottom = 16.dp).enterOnce(0))
        }

        // What you made comes first; the "New" menu by the heading holds the three ways to start one.
        item(key = "pl-title") {
            SectionTitle("Your playlists", Modifier.enterOnce(1)) {
                NewPlaylistMenu(
                    onNew = { creating = true },
                    onSmart = { actions.smartEdit() },
                    onImport = {
                        app.bobbee.music.ui.screens.pickFile(actions) {
                            importer.launch(arrayOf("audio/x-mpegurl", "audio/mpegurl", "application/vnd.apple.mpegurl", "application/x-mpegurl", "*/*"))
                        }
                    },
                )
            }
        }
        if (playlists.isEmpty()) item(key = "pl-empty") {
            Text(
                "No playlists yet. Tap New to make one, or add songs from any song's menu.",
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
            )
        }
        itemsIndexed(playlists, key = { _, p -> "p" + p.id }) { i, p ->
            GroupRow(
                index = i, count = playlists.size, title = p.name, subtitle = tracksCount(p.count),
                leading = { Mosaic(covers[p.id].orEmpty(), PolygonShape(MaterialShapes.Cookie9Sided), 48.dp) },
                onClick = { actions.playlist(p.id) },
                modifier = Modifier.animateItem().enterOnce(2 + i),
            )
        }

        if (smart.isNotEmpty()) {
            item(key = "smart-title") { SectionTitle("Smart playlists", Modifier.padding(top = 20.dp).enterOnce(3)) }
            itemsIndexed(smart, key = { _, p -> "s" + p.id }) { i, p ->
                val n = smartTracks[p.id]?.size
                GroupRow(
                    index = i, count = smart.size, title = p.name,
                    subtitle = (if (n == null) "" else "$n ${if (n == 1) "song" else "songs"} · ") + p.summary(),
                    leading = { Mosaic(smartTracks[p.id].orEmpty(), SmartShape, 48.dp) },
                    onClick = { actions.smart(p.id) },
                    modifier = Modifier.animateItem().enterOnce(3 + i),
                )
            }
        }

        item(key = "liked") {
            val src = remember { MutableInteractionSource() }
            Surface(
                onClick = { actions.go(Routes.Liked) },
                interactionSource = src,
                color = cs.primaryContainer,
                contentColor = cs.onPrimaryContainer,
                shape = app.bobbee.music.ui.theme.corners(28.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 20.dp).pressScale(src, 0.97f).enterOnce(4),
            ) {
                Row(Modifier.velvet(1.3f).padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Favourites", style = MaterialTheme.typography.titleLarge)
                        Text("${liked.size} ${if (liked.size == 1) "track" else "tracks"}", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        item(key = "vibes-title") {
            SectionTitle("Vibes", Modifier.padding(top = 20.dp).enterOnce(5)) {
                if (vibeCounts.isNotEmpty()) Text("${vibeCounts.size} ${if (vibeCounts.size == 1) "vibe" else "vibes"}", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
            }
        }
        item(key = "vibes") {
            if (vibeCounts.isEmpty()) {
                Surface(color = cs.surfaceContainer, shape = app.bobbee.music.ui.theme.corners(24.dp), modifier = Modifier.fillMaxWidth().enterOnce(6)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Tag tracks with how they feel", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Open a track's menu, or long-press it, and add a vibe like #happy or #late-night. Each vibe becomes a playlist here.",
                            style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
                        )
                    }
                }
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.enterOnce(6)) {
                    items(vibeCounts, key = { it.vibe }) { v ->
                        val src = remember { MutableInteractionSource() }
                        Column(
                            Modifier
                                .width(112.dp)
                                .pressScale(src)
                                .clip(app.bobbee.music.ui.theme.corners(16.dp))
                                .clickable(interactionSource = src, indication = androidx.compose.material3.ripple(), onClickLabel = "Open #${v.vibe}") { actions.vibe(v.vibe) }
                                .animateItem(),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Mosaic(vibeTracks[v.vibe].orEmpty(), shapeFor(v.vibe), 112.dp)
                            Column(Modifier.padding(horizontal = 4.dp)) {
                                Text("#${v.vibe}", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${v.count} ${if (v.count == 1) "track" else "tracks"}", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }

    }
    if (creating) NewPlaylistDialog(emptyList()) { creating = false }
}

@Composable
fun LikedScreen() {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val liked by graph.history.likedTracks.collectAsState(initial = emptyList())
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar("", onBack = actions::back)
        LazyColumn(contentPadding = miniPadding(bottom = 24.dp)) {
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(180.dp).clip(PolygonShape(MaterialShapes.Heart)).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Favorite, null, tint = cs.primary, modifier = Modifier.size(64.dp))
                    }
                    Spacer(Modifier.height(16.dp))
                    Text("Favourites", style = MaterialTheme.typography.headlineMedium)
                    Text(tracksCount(liked.size), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                    Spacer(Modifier.height(14.dp))
                    if (liked.isNotEmpty()) PlayActions(liked)
                    Spacer(Modifier.height(12.dp))
                }
            }
            if (liked.isEmpty()) item { EmptyState("No favourites yet", "Tap the heart on the player, or double-tap the artwork.") }
            itemsIndexed(liked, key = { _, t -> t.path }) { i, t ->
                TrackRow(
                    track = t,
                    modifier = Modifier.padding(app.bobbee.music.ui.components.TilePadding).animateItem(),
                    shape = app.bobbee.music.ui.components.tileShape(i, liked.size),
                    container = app.bobbee.music.ui.components.tileColor(),
                    onMore = { actions.showTrack(t) },
                    trailing = {
                        IconButton(onClick = { graph.history.setLiked(t.path, false) }) {
                            Icon(Icons.Rounded.Favorite, contentDescription = "Remove ${t.title} from favourites", tint = cs.tertiary)
                        }
                    },
                ) { graph.player.playTracks(liked, i) }
            }
        }
    }
}

@Composable
fun VibeScreen(name: String) {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val tracks by remember(name) { graph.history.tracksForVibe(name) }.collectAsState(initial = emptyList())
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar("", onBack = actions::back) {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = "Vibe options") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Rename vibe") }, onClick = { menu = false; renaming = true })
                DropdownMenuItem(text = { Text("Remove vibe from all tracks") }, onClick = { menu = false; deleting = true })
            }
        }
        LazyColumn(contentPadding = miniPadding(bottom = 24.dp)) {
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier.size(200.dp).clip(shapeFor(name)).background(cs.tertiaryContainer),
                        contentAlignment = Alignment.Center,
                    ) { Mosaic(tracks, shapeFor(name), 200.dp) }
                    Spacer(Modifier.height(16.dp))
                    Text("#$name", style = MaterialTheme.typography.headlineMedium)
                    Text(tracksCount(tracks.size), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                    Spacer(Modifier.height(14.dp))
                    if (tracks.isNotEmpty()) PlayActions(tracks)
                    Spacer(Modifier.height(12.dp))
                }
            }
            if (tracks.isEmpty()) item { EmptyState("No tracks with #$name", "Add this vibe to tracks from their menu.") }
            else item { Text("Swipe a song away to take #$name off it.", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)) }
            itemsIndexed(tracks, key = { _, t -> t.path }) { i, t ->
                TrackRow(
                    track = t,
                    modifier = Modifier.padding(app.bobbee.music.ui.components.TilePadding).animateItem(),
                    shape = app.bobbee.music.ui.components.tileShape(i, tracks.size),
                    container = app.bobbee.music.ui.components.tileColor(),
                    onMore = { actions.showTrack(t) },
                    // Swipe a song away to take the vibe off it, as songs come out of playlists.
                    onSwipeRemove = {
                        graph.history.removeVibe(t.path, name)
                        actions.snack("Removed #$name from “${t.title}”", "Undo", long = true) { graph.history.addVibe(listOf(t.path), name) }
                    },
                ) { graph.player.playTracks(tracks, i) }
            }
        }
    }
    if (renaming) {
        var text by remember { mutableStateOf(name) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Rename vibe") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    app.bobbee.music.ui.components.RoundedField(text, { text = it }, prefix = "#")
                    Text(
                        "Renaming to a vibe you already have merges the two.",
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = Vibes.normalize(text) != null, onClick = {
                    renaming = false
                    graph.history.renameVibe(name, text)
                    actions.back()
                    Vibes.normalize(text)?.let { actions.vibe(it) }
                }) { Text("Rename") }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } },
        )
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Remove #$name?") },
            text = { Text(if (tracks.size == 1) "The vibe is taken off 1 track. The track itself stays." else "The vibe is taken off ${tracks.size} tracks. The tracks themselves stay.") },
            confirmButton = { TextButton(onClick = { deleting = false; graph.history.deleteVibe(name); actions.back() }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
        )
    }
}

/**
 * Add a vibe to one or more tracks: type one, or pick from your vibes and a few suggestions. [onDone]: closed, whether
 * or not a vibe was added. [onAdded]: one was.
 */
@Composable
fun VibeDialog(paths: List<String>, onAdded: () -> Unit = {}, onDone: () -> Unit) {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val counts by graph.history.vibeCounts.collectAsState(initial = emptyList())
    val byPath by graph.history.vibesByPath.collectAsStateWithLifecycle()
    var text by remember { mutableStateOf("") }
    val already = if (paths.size == 1) byPath[paths.first()].orEmpty().toSet() else emptySet()
    // As you type, the chips narrow to vibes that fit: ones starting with it first, then ones containing it.
    val typed = Vibes.normalize(text).orEmpty()
    val options = (counts.map { it.vibe } + Vibes.suggestions).distinct()
        .filter { it !in already && it != typed && it.contains(typed) }
        .sortedBy { if (it.startsWith(typed)) 0 else 1 }
        .take(14)

    fun apply(raw: String) {
        val v = graph.history.addVibe(paths, raw) ?: return
        actions.snack(if (paths.size == 1) "Added #$v" else "Added #$v to ${paths.size} tracks")
        onAdded()
        onDone()
    }

    AlertDialog(
        onDismissRequest = onDone,
        icon = { Icon(Icons.Rounded.Tag, null) },
        title = { Text("Add a vibe") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                app.bobbee.music.ui.components.RoundedField(
                    value = text,
                    onValueChange = { text = it.trimStart('#') },
                    prefix = "#",
                    placeholder = "happy",
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    options.forEach { v -> VibeChip(v) { apply(v) } }
                }
            }
        },
        confirmButton = { TextButton(enabled = Vibes.normalize(text) != null, onClick = { apply(text) }) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel") } },
    )
}

/** "New": one button by the "Your playlists" heading, opening the three ways to start a playlist. */
@Composable
private fun NewPlaylistMenu(onNew: () -> Unit, onSmart: () -> Unit, onImport: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    Box {
        app.bobbee.music.ui.components.AccentButton(
            onClick = { open = true },
            contentPadding = PaddingValues(start = 12.dp, end = 8.dp),
            modifier = Modifier.semantics { contentDescription = "New playlist options" },
        ) {
            Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("New")
            Icon(Icons.Rounded.ArrowDropDown, null, Modifier.size(20.dp))
        }
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            @Composable
            fun option(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, detail: String, onClick: () -> Unit) {
                androidx.compose.material3.DropdownMenuItem(
                    leadingIcon = { Icon(icon, null) },
                    text = {
                        Column(Modifier.padding(vertical = 4.dp)) {
                            Text(title, style = MaterialTheme.typography.bodyLarge)
                            Text(detail, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                        }
                    },
                    onClick = { open = false; onClick() },
                )
            }
            option(Icons.Rounded.Add, "Playlist", "Name it, then add songs from any song's menu", onNew)
            option(Icons.Rounded.AutoAwesome, "Smart playlist", "Fills itself from rules, like “played a lot, but not lately”", onSmart)
            option(Icons.Rounded.FileOpen, "Import", "An M3U or M3U8 file from another app", onImport)
        }
    }
}
