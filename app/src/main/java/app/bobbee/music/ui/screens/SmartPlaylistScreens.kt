@file:OptIn(ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package app.bobbee.music.ui.screens

import app.bobbee.music.ui.components.AccentButton

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bobbee.music.data.SmartEval
import app.bobbee.music.data.SmartField
import app.bobbee.music.data.SmartPlaylist
import app.bobbee.music.data.SmartRule
import app.bobbee.music.data.SmartSort
import app.bobbee.music.data.SmartStarters
import app.bobbee.music.data.Track
import app.bobbee.music.ui.LocalActions
import app.bobbee.music.ui.components.ConnectedChoice
import app.bobbee.music.ui.components.EmptyState
import app.bobbee.music.ui.components.Mosaic
import app.bobbee.music.ui.components.PolygonShape
import app.bobbee.music.ui.components.RoundedField
import app.bobbee.music.ui.components.TopBar
import app.bobbee.music.ui.components.TrackRow
import app.bobbee.music.ui.components.VibeChip
import app.bobbee.music.ui.components.animatedCorner
import app.bobbee.music.ui.theme.LocalAppGraph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.bobbee.music.ui.components.miniPadding

/** The shape smart playlists wear, so they read apart from ordinary ones. */
internal val SmartShape = PolygonShape(MaterialShapes.Sunny)

/** A smart playlist: the songs its rules pick right now. */
@Composable
fun SmartPlaylistScreen(id: Long) {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val playlists by graph.history.smartPlaylists.collectAsStateWithLifecycle()
    val all by graph.history.smartTracksAll.collectAsState(initial = null)
    val p = playlists.firstOrNull { it.id == id }
    val tracks = all?.get(id).orEmpty()
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val exporter = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("audio/x-mpegurl"),
    ) { uri ->
        if (uri != null) scope.launch {
            graph.keeping.exportM3u(uri, tracks)
                .onSuccess { actions.snack("Saved as an M3U8 playlist") }
                .onFailure { actions.snack("Couldn't save the playlist") }
        }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar("", onBack = actions::back) {
            IconButton(onClick = { actions.smartEdit(id) }) { Icon(Icons.Rounded.Tune, contentDescription = "Change the rules") }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = "Playlist options") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Save as an ordinary playlist") },
                        enabled = tracks.isNotEmpty(),
                        onClick = {
                            menu = false
                            val name = p?.name ?: "Smart playlist"
                            graph.history.createPlaylist(name, tracks.map { it.path })
                            actions.snack("Saved these ${tracks.size} songs as “$name”")
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Save as an M3U8 file") },
                        enabled = tracks.isNotEmpty(),
                        onClick = { menu = false; pickFile(actions) { exporter.launch((p?.name ?: "Playlist") + ".m3u8") } },
                    )
                    DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; confirmDelete = true })
                }
            }
        }
        LazyColumn(contentPadding = miniPadding(bottom = 24.dp)) {
            item {
                CollectionHeader(
                    title = p?.name ?: "Smart playlist",
                    subtitle = p?.summary() ?: "",
                    art = { Mosaic(tracks, SmartShape, 220.dp) },
                    tracks = tracks,
                    onSubtitle = { actions.smartEdit(id) },
                )
            }
            if (all != null && tracks.isEmpty()) {
                item { EmptyState("Nothing matches yet", "Change the rules, or come back after more listening.") }
            }
            itemsIndexed(tracks, key = { _, t -> t.path }) { i, t ->
                TrackRow(
                    track = t,
                    modifier = Modifier.padding(app.bobbee.music.ui.components.TilePadding).animateItem(),
                    shape = app.bobbee.music.ui.components.tileShape(i, tracks.size),
                    container = app.bobbee.music.ui.components.tileColor(),
                    onMore = { actions.showTrack(t) },
                ) { graph.player.playTracks(tracks, i) }
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete “${p?.name ?: "this playlist"}”?") },
            text = { Text("Only the rules are removed. The songs stay on your device.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    graph.history.deleteSmart(id)
                    actions.back()
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

/** Making or changing a smart playlist: a name, rules, how they combine, the order and how many songs. */
@Composable
fun SmartEditorScreen(id: Long) {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val cs = MaterialTheme.colorScheme
    val existing = remember(id) { graph.history.smartPlaylists.value.firstOrNull { it.id == id } }
    var draft by remember(id) { mutableStateOf(existing ?: SmartPlaylist(name = "", rules = listOf(SmartRule.start(SmartField.Plays)))) }
    var limit by remember(id) { mutableStateOf(existing?.limit?.takeIf { it > 0 }?.toString().orEmpty()) }
    val library by graph.library.library.collectAsStateWithLifecycle()
    val stats by graph.history.stats.collectAsStateWithLifecycle()
    val meta by graph.history.meta.collectAsStateWithLifecycle()
    val vibes by graph.history.vibesByPath.collectAsStateWithLifecycle()
    val vibeCounts by graph.history.vibeCounts.collectAsState(initial = emptyList())
    val current = draft.copy(limit = limit.toIntOrNull()?.coerceAtLeast(0) ?: 0)
    // How many songs match, worked out a moment after each change.
    val matched by produceState<List<Track>?>(null, current, library, stats, meta, vibes) {
        delay(120)
        value = withContext(Dispatchers.Default) { SmartEval.tracks(current, library.tracks, stats, meta, vibes) }
    }
    val scope = rememberCoroutineScope()

    fun save() {
        val p = current.copy(name = current.name.trim().ifEmpty { current.rules.firstOrNull()?.describe() ?: "Smart playlist" })
        scope.launch {
            val saved = graph.history.saveSmart(p)
            actions.back()
            if (id == 0L) actions.smart(saved)
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        TopBar(if (id == 0L) "New smart playlist" else "Change the rules", onBack = actions::back) {
            TextButton(onClick = ::save, modifier = Modifier.padding(end = 8.dp)) { Text("Save") }
        }
        LazyColumn(
            contentPadding = miniPadding(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "name") {
                RoundedField(draft.name, { draft = draft.copy(name = it) }, label = "Name", placeholder = draft.rules.firstOrNull()?.describe())
            }
            if (id == 0L) item(key = "starters") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Start from", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SmartStarters.all.forEach { s ->
                            val on = draft.name == s.name && draft.rules == s.rules
                            FilterChip(
                                selected = on,
                                onClick = {
                                    draft = s
                                    limit = s.limit.takeIf { it > 0 }?.toString().orEmpty()
                                },
                                label = { Text(s.name) },
                                shape = animatedCorner(on),
                            )
                        }
                    }
                }
            }
            item(key = "match") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Songs that match", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                    ConnectedChoice(
                        options = listOf(true, false),
                        selected = draft.matchAll,
                        label = { if (it) "Every rule" else "Any rule" },
                        onSelect = { draft = draft.copy(matchAll = it) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            itemsIndexed(draft.rules, key = { i, _ -> "rule$i" }) { i, rule ->
                RuleCard(
                    rule = rule,
                    vibes = vibeCounts.map { it.vibe },
                    onChange = { r -> draft = draft.copy(rules = draft.rules.toMutableList().also { it[i] = r }) },
                    onRemove = { draft = draft.copy(rules = draft.rules.toMutableList().also { it.removeAt(i) }) },
                )
            }
            item(key = "add") {
                AccentButton(onClick = {
                    draft = draft.copy(rules = draft.rules + SmartRule.start(SmartField.Vibe, vibeCounts.firstOrNull()?.vibe.orEmpty()))
                }) {
                    Icon(Icons.Rounded.Add, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Add a rule")
                }
            }
            item(key = "sort") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Order", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SmartSort.entries.forEach { s ->
                            FilterChip(
                                selected = draft.sort == s,
                                onClick = { draft = draft.copy(sort = s) },
                                label = { Text(s.label) },
                                shape = animatedCorner(draft.sort == s),
                            )
                        }
                    }
                }
            }
            item(key = "limit") {
                RoundedField(
                    limit,
                    { limit = it.filter(Char::isDigit).take(5) },
                    label = "Most songs",
                    placeholder = "No limit",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
            item(key = "preview") {
                Surface(color = cs.surfaceContainer, shape = app.bobbee.music.ui.theme.corners(24.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val m = matched
                        Text(
                            when {
                                m == null -> "Counting…"
                                m.isEmpty() -> "No songs match right now"
                                else -> "${m.size} ${if (m.size == 1) "song matches" else "songs match"} right now"
                            },
                            style = MaterialTheme.typography.titleMedium,
                        )
                        m?.take(5)?.forEach {
                            Text(
                                "${it.title} · ${it.artist}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            "It keeps itself up to date as you listen, favourite, rate and tag.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

/** One rule: what it looks at, how it compares, and the value. */
@Composable
private fun RuleCard(rule: SmartRule, vibes: List<String>, onChange: (SmartRule) -> Unit, onRemove: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(color = cs.surfaceContainer, shape = app.bobbee.music.ui.theme.corners(24.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                // The two pickers wrap onto two lines when they don't fit side by side.
                FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Picker(rule.field.label, SmartField.entries, { it.label }) { f ->
                        if (f != rule.field) onChange(SmartRule.start(f, vibes.firstOrNull().orEmpty()))
                    }
                    Picker(rule.op.label, rule.field.ops, { it.label }) { onChange(rule.copy(op = it)) }
                }
                IconButton(onClick = onRemove) { Icon(Icons.Rounded.Close, contentDescription = "Remove this rule") }
            }
            if (rule.op.needsValue) {
                val numeric = rule.field !in setOf(SmartField.Vibe, SmartField.Genre, SmartField.Artist, SmartField.Album)
                Row(Modifier.padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    RoundedField(
                        rule.value,
                        { v -> onChange(rule.copy(value = if (numeric) v.filter { it.isDigit() || it == '.' }.take(6) else v.trimStart('#'))) },
                        modifier = Modifier.weight(1f),
                        prefix = if (rule.field == SmartField.Vibe) "#" else null,
                        keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
                    )
                    if (rule.field.unit.isNotEmpty()) Text(rule.field.unit, style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant)
                }
                if (rule.field == SmartField.Vibe) {
                    val typed = rule.value.trim().lowercase()
                    val options = vibes.filter { it != typed && (typed.isEmpty() || it.contains(typed)) }.take(8)
                    if (options.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            options.forEach { v -> VibeChip(v) { onChange(rule.copy(value = v)) } }
                        }
                    }
                }
            }
        }
    }
}

/** A tonal button showing the current choice; tapping it lists the others. */
@Composable
private fun <T> Picker(label: String, options: List<T>, name: (T) -> String, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        AccentButton(onClick = { open = true }, contentPadding = PaddingValues(start = 14.dp, end = 6.dp)) {
            Text(label, maxLines = 1)
            Icon(Icons.Rounded.ArrowDropDown, null, modifier = Modifier.size(20.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { o -> DropdownMenuItem(text = { Text(name(o)) }, onClick = { open = false; onPick(o) }) }
        }
    }
}
