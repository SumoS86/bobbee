package app.bobbee.music.ui.components

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bobbee.music.ui.LocalActions
import app.bobbee.music.ui.screens.AddToPlaylistDialog
import app.bobbee.music.ui.screens.VibeDialog
import app.bobbee.music.ui.theme.LocalAppGraph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Tracks picked for doing something to all at once. Long-press a track to start; while picking, a tap adds or
 * removes a track. The bar at the top acts on the picked tracks.
 */
@Stable
class TrackSelection {
    val paths = mutableStateListOf<String>()
    val active by derivedStateOf { paths.isNotEmpty() }

    fun toggle(path: String) {
        if (!paths.remove(path)) paths.add(path)
    }

    fun clear() = paths.clear()
}

val LocalSelection = staticCompositionLocalOf { TrackSelection() }

/** The files handed to the tag editor when editing several at once. */
object BatchTargets {
    var paths: List<String> = emptyList()
}

/** The bar shown while tracks are picked: play next, add to the queue, add to a playlist, add a vibe, edit tags. */
@Composable
fun SelectionBar(modifier: Modifier = Modifier) {
    val selection = LocalSelection.current
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val library by graph.library.library.collectAsStateWithLifecycle()
    var addTo by remember { mutableStateOf<List<String>?>(null) }
    var vibe by remember { mutableStateOf<List<String>?>(null) }
    val cs = MaterialTheme.colorScheme
    val panel = LocalPlayerPanel.current
    val panelOpen by remember { derivedStateOf { panel.isOpen } }
    val scope = rememberCoroutineScope()

    // A back swipe puts the picked tracks down, and stays on the screen. The bar follows the finger, shrinking and
    // lifting away as it's pulled, and settles back if the swipe is let go.
    // The handler only exists while picking. Back goes to the newest handler first, and the screens' navigation
    // registers after this bar (it's composed later, inside the Scaffold), so a handler that was always here, only
    // switched on, lost to it: back left the screen instead. Added when picking starts, it's the newest. The full
    // player keeps back to itself while it's open.
    val back = remember { Animatable(0f) }
    if (selection.active && !panelOpen) {
        PredictiveBackHandler { events ->
            try {
                events.collect { back.snapTo(it.progress) }
                selection.clear()
            } catch (_: CancellationException) {
                scope.launch { back.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium)) }
            }
        }
    }
    LaunchedEffect(selection.active) { if (selection.active) back.snapTo(0f) }

    AnimatedVisibility(
        selection.active,
        modifier = modifier,
        enter = slideInVertically { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut(),
    ) {
        Surface(
            color = cs.secondaryContainer,
            contentColor = cs.onSecondaryContainer,
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .fillMaxWidth()
                .graphicsLayer {
                    val p = back.value
                    translationY = -p * 16.dp.toPx()
                    val s = 1f - 0.08f * p
                    scaleX = s
                    scaleY = s
                    alpha = 1f - 0.15f * p
                },
        ) {
            Row(Modifier.padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { selection.clear() }) { Icon(Icons.Rounded.Close, contentDescription = "Stop picking") }
                val n = selection.paths.size
                Text("$n picked", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                fun tracks() = selection.paths.mapNotNull { library.byPath[it] }
                IconButton(onClick = {
                    val ids = graph.player.playNext(tracks())
                    actions.snack("$n ${if (n == 1) "track plays" else "tracks play"} next", "Undo") { graph.player.removeUids(ids) }
                    selection.clear()
                }) { Icon(Icons.Rounded.QueuePlayNext, contentDescription = "Play next") }
                IconButton(onClick = {
                    val ids = graph.player.playLast(tracks())
                    actions.snack("Added to the queue", "Undo") { graph.player.removeUids(ids) }
                    selection.clear()
                }) { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = "Add to queue") }
                IconButton(onClick = { addTo = selection.paths.toList() }) { Icon(Icons.Rounded.LibraryAdd, contentDescription = "Add to a playlist") }
                IconButton(onClick = { vibe = selection.paths.toList() }) { Icon(Icons.Rounded.Tag, contentDescription = "Add a vibe") }
                fun editTags() {
                    BatchTargets.paths = selection.paths.toList()
                    selection.clear()
                    actions.tagsBatch()
                }
                // Deleting sits in the menu, away from the buttons it could be tapped for; it makes room by taking Edit tags along.
                if (graph.deletion.canDeleteMany) Box {
                    var more by remember { mutableStateOf(false) }
                    IconButton(onClick = { more = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = "More") }
                    DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                        DropdownMenuItem(text = { Text("Edit tags") }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = { more = false; editTags() })
                        DropdownMenuItem(
                            text = { Text("Delete from phone") },
                            leadingIcon = { Icon(Icons.Rounded.DeleteForever, null) },
                            colors = MenuDefaults.itemColors(textColor = cs.error, leadingIconColor = cs.error),
                            onClick = {
                                more = false
                                // Only the very files that were picked: a path can also stand for another copy of the same song.
                                graph.deletion.ask(tracks().filter { it.path in selection.paths })
                                selection.clear()
                            },
                        )
                    }
                } else IconButton(onClick = ::editTags) { Icon(Icons.Rounded.Edit, contentDescription = "Edit tags") }
            }
        }
    }
    // Cancelled, the tracks stay picked; only adding them somewhere puts them down.
    addTo?.let { AddToPlaylistDialog(it, onAdded = selection::clear) { addTo = null } }
    vibe?.let { VibeDialog(it, onAdded = selection::clear) { vibe = null } }
}
