@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.bobbee.music.ui.screens

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bobbee.music.data.formatLongDuration
import app.bobbee.music.data.tracksCount
import app.bobbee.music.playback.QueueEntry
import app.bobbee.music.ui.LocalActions
import app.bobbee.music.ui.components.ConnectedChoice
import app.bobbee.music.ui.components.EmptyState
import app.bobbee.music.ui.components.GroupRow
import app.bobbee.music.ui.components.Mosaic
import app.bobbee.music.ui.components.PolygonShape
import app.bobbee.music.ui.components.Tag
import app.bobbee.music.ui.components.TopBar
import app.bobbee.music.ui.components.TrackRow
import app.bobbee.music.ui.theme.LocalAppGraph
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import java.text.DateFormat

private enum class QueueTab(val label: String) { UpNext("Up next"), Saved("Saved queues") }

@Composable
fun QueueScreen() {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val hub = graph.player
    val state by hub.state.collectAsStateWithLifecycle()
    val library by graph.library.library.collectAsStateWithLifecycle()
    val saved by graph.history.savedQueues.collectAsState(initial = emptyList())
    var tab by remember { mutableStateOf(QueueTab.UpNext) }
    var menu by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar("Queue", onBack = actions::back) {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = "Queue options") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Save queue…") }, onClick = { menu = false; saving = true })
                DropdownMenuItem(text = { Text("Remove duplicates") }, onClick = {
                    menu = false
                    val n = hub.removeDuplicates()
                    actions.snack(if (n == 0) "No duplicates in the queue" else "Removed $n ${if (n == 1) "duplicate" else "duplicates"}")
                })
                DropdownMenuItem(text = { Text("Clear upcoming") }, onClick = { menu = false; hub.clearUpcoming() })
            }
        }
        ConnectedChoice(
            options = QueueTab.entries.toList(),
            selected = tab,
            label = { it.label },
            onSelect = { tab = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        )

        when (tab) {
            QueueTab.UpNext -> UpNext(state.queue, state.index, state.isPlaying)
            QueueTab.Saved -> {
                if (saved.isEmpty()) {
                    EmptyState("No saved queues", "Save the current queue from the menu to come back to it later.")
                } else {
                    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        itemsIndexed(saved, key = { _, q -> q.id }) { i, q ->
                            val paths = q.paths.split('\n')
                            val tracks = paths.mapNotNull { library.byPath[it] }
                            GroupRow(
                                index = i,
                                count = saved.size,
                                title = q.name,
                                subtitle = "${tracksCount(tracks.size)} · ${DateFormat.getDateInstance(DateFormat.MEDIUM).format(q.created)}",
                                leading = { Mosaic(tracks, PolygonShape(MaterialShapes.Cookie9Sided), 52.dp) },
                                trailing = {
                                    IconButton(onClick = { graph.history.deleteSavedQueue(q.id) }) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete ${q.name}")
                                    }
                                },
                                onClick = {
                                    hub.playPaths(paths, q.index)
                                    tab = QueueTab.UpNext
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (saving) {
        var name by remember { mutableStateOf("Queue · " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(System.currentTimeMillis())) }
        AlertDialog(
            onDismissRequest = { saving = false },
            title = { Text("Save queue") },
            text = { app.bobbee.music.ui.components.RoundedField(name, { name = it }, label = "Name") },
            confirmButton = {
                TextButton(onClick = {
                    hub.saveQueue(name.ifBlank { "Saved queue" })
                    saving = false
                    actions.snack("Queue saved")
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { saving = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun UpNext(queue: List<QueueEntry>, current: Int, playing: Boolean) {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val hub = graph.player
    val stats by graph.history.stats.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme

    if (queue.isEmpty()) {
        EmptyState("The queue is empty", "Play an album, a folder or a mix and it shows up here.")
        return
    }

    // The order shown. While a song is dragged, only this changes, step by step under the finger; the player's queue
    // moves once, when it's let go. Moving the player at every step changed the queue mid-drag, and its update put the
    // list back a step, so a quick drag stopped after one or two places.
    var local by remember { mutableStateOf(queue) }
    var dragged by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(queue) { if (dragged == null) local = queue }
    // Rows are known by their queue entry, not their place: places change under a drag, and when a song ends.
    val currentUid = queue.getOrNull(current)?.uid
    val currentAt = local.indexOfFirst { it.uid == currentUid }
    fun placeOf(uid: Int) = hub.state.value.queue.indexOfFirst { it.uid == uid }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (current - 1).coerceAtLeast(0))
    val reorder = rememberReorderableLazyListState(listState) { from, to ->
        val f = local.indexOfFirst { it.uid == from.key }
        val t = local.indexOfFirst { it.uid == to.key }
        if (f < 0 || t < 0) return@rememberReorderableLazyListState
        local = local.toMutableList().apply { add(t, removeAt(f)) }
    }
    val remaining = local.drop(currentAt + 1).sumOf { it.track.durationMs }

    // The dragged row's centre when it was picked up, and how far the finger has moved since. A quick drag can be let
    // go before the list has made its last steps (they wait a frame each), so a fast flick to the top stopped a place
    // or two short; where the row was let go decides instead.
    var pickedCenter by remember { mutableFloatStateOf(Float.NaN) }
    var moved by remember { mutableFloatStateOf(0f) }
    // The row whose handle the finger is on, and whether it's still down: a second finger on another handle is ignored.
    var tracked by remember { mutableStateOf<Int?>(null) }
    var holding by remember { mutableStateOf(false) }

    /** The order shown, with the song [uid] where the finger let it go. */
    fun settled(uid: Int): List<QueueEntry> {
        if (pickedCenter.isNaN() || tracked != uid) return local
        val center = pickedCenter + moved
        val me = local.firstOrNull { it.uid == uid } ?: return local
        val others = local.filter { it.uid != uid }
        val rows = listState.layoutInfo.visibleItemsInfo.filter { it.key is Int && it.key != uid }
        val firstAt = rows.firstOrNull()?.let { r -> others.indexOfFirst { it.uid == r.key } } ?: return local
        if (firstAt < 0) return local
        val above = rows.count { it.offset + it.size / 2f < center }
        return others.toMutableList().apply { add((firstAt + above).coerceIn(0, size), me) }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item(key = "header") {
            Text(
                "${tracksCount(local.size)} · ${formatLongDuration(remaining)} left · swipe a track to remove it",
                style = MaterialTheme.typography.labelLarge,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp, bottom = 6.dp),
            )
        }
        itemsIndexed(local, key = { _, e -> e.uid }) { i, e ->
            ReorderableItem(reorder, key = e.uid) { dragging ->
                val isCurrent = e.uid == currentUid
                TrackRow(
                    selectable = false,
                    track = e.track,
                    modifier = Modifier.alpha(if (i < currentAt) 0.55f else 1f),
                    plays = stats[e.track.path]?.count ?: 0,
                    isCurrent = isCurrent,
                    playing = playing,
                    shape = RoundedCornerShape(if (dragging) 24.dp else 16.dp),
                    container = if (dragging) cs.surfaceContainerHigh else androidx.compose.ui.graphics.Color.Transparent,
                    onMore = { actions.showTrack(e.track) },
                    showMoreButton = false,
                    swipe = !isCurrent,
                    removesBothWays = true,
                    onSwipeRemove = {
                        val at = placeOf(e.uid)
                        val removed = hub.removeAt(at)
                        if (removed != null) actions.snack("Removed “${removed.track.title}”", "Undo", long = true) { hub.restoreAt(at, removed) }
                    },
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (e.inserted) Tag("Inserted", emphasis = true)
                            IconButton(
                                onClick = {},
                                modifier = Modifier
                                    // Watches the finger on the handle (without taking it from the drag) for [settled].
                                    .pointerInput(e.uid) {
                                        awaitEachGesture {
                                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                            if (holding) return@awaitEachGesture
                                            holding = true
                                            tracked = e.uid
                                            pickedCenter = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == e.uid }
                                                ?.let { it.offset + it.size / 2f } ?: Float.NaN
                                            moved = 0f
                                            try {
                                                while (true) {
                                                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                                                    moved += change.positionChange().y
                                                    if (!change.pressed) break
                                                }
                                            } finally {
                                                holding = false
                                            }
                                        }
                                    }
                                    .draggableHandle(
                                    onDragStarted = { dragged = e.uid },
                                    onDragStopped = {
                                        val now = hub.state.value.queue
                                        local = settled(e.uid)
                                        val to = dropPlace(now, local, e.uid)
                                        val from = now.indexOfFirst { it.uid == e.uid }
                                        dragged = null
                                        // When it moves, the queue's update brings the list in line; otherwise put it back
                                        // in line now (the queue may have changed during the drag).
                                        if (from >= 0 && to in now.indices && from != to) hub.move(from, to) else local = now
                                    },
                                ),
                            ) {
                                Icon(Icons.Rounded.DragHandle, contentDescription = "Reorder ${e.track.title}")
                            }
                        }
                    },
                ) { placeOf(e.uid).takeIf { it >= 0 }?.let(hub::skipTo) }
            }
        }
    }
}

/**
 * Where the song with [uid], let go in [shown] (the list as dragged), goes in [queue] (the player's queue as it is now,
 * which may have changed during the drag): just after the song shown before it, or first if nothing was. If that song
 * has gone, it keeps the place it was dropped at, as near as the queue allows. -1 if the song itself has gone.
 */
internal fun <T> dropPlace(queue: List<T>, shown: List<T>, uid: Int, uidOf: (T) -> Int): Int {
    val from = queue.indexOfFirst { uidOf(it) == uid }
    val at = shown.indexOfFirst { uidOf(it) == uid }
    if (from < 0 || at < 0) return -1
    val before = shown.getOrNull(at - 1)?.let(uidOf) ?: return 0
    val b = queue.indexOfFirst { uidOf(it) == before }
    return when {
        b < 0 -> at.coerceAtMost(queue.lastIndex)
        b < from -> b + 1
        else -> b
    }
}

private fun dropPlace(queue: List<QueueEntry>, shown: List<QueueEntry>, uid: Int) = dropPlace(queue, shown, uid) { it.uid }
