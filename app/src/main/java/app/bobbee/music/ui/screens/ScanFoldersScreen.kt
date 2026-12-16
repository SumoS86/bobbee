package app.bobbee.music.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bobbee.music.ui.LocalActions
import app.bobbee.music.ui.components.TopBar
import app.bobbee.music.ui.components.segmentShape
import app.bobbee.music.ui.theme.LocalAppGraph
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import app.bobbee.music.ui.components.miniPadding

/** One folder in the tree: everything under [path] holds [count] songs; [hasChildren] if it has sub-folders with music. */
private data class FolderRowData(val path: String, val name: String, val depth: Int, val count: Int, val hasChildren: Boolean)

/**
 * Which folders the library scans. Every folder holding audio is listed as a tree; turn one off to leave it, and
 * everything inside it, out of the library (handy for WhatsApp audio, recordings or a downloads folder full of
 * copies). The library rescans after each change.
 */
@Composable
fun ScanFoldersScreen() {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val cs = MaterialTheme.colorScheme
    val scanned by graph.library.scannedFolders.collectAsStateWithLifecycle()
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val excluded = settings.excludedFolders
    val scope = rememberCoroutineScope()
    var rescanJob by remember { mutableStateOf<Job?>(null) }
    var expanded by rememberSaveable { mutableStateOf(listOf<String>()) }

    // Song counts for every folder, including the folders that only contain other folders.
    val root = remember(scanned) { commonRoot(scanned.keys) }
    val totals = remember(scanned, root) {
        val out = HashMap<String, Int>()
        scanned.forEach { (folder, n) ->
            var p = folder
            while (p.length >= root.length) {
                out[p] = (out[p] ?: 0) + n
                if (p == root) break
                p = p.substringBeforeLast('/', root)
            }
        }
        out
    }
    fun children(of: String): List<String> {
        val base = "$of/"
        return totals.keys.filter { it.startsWith(base) && '/' !in it.removePrefix(base) }.sortedBy { it.substringAfterLast('/').lowercase() }
    }
    val rows = remember(totals, expanded) {
        val out = ArrayList<FolderRowData>()
        fun walk(path: String, depth: Int) {
            val kids = children(path)
            out += FolderRowData(path, path.substringAfterLast('/'), depth, totals[path] ?: 0, kids.isNotEmpty())
            if (path in expanded) kids.forEach { walk(it, depth + 1) }
        }
        if (scanned.containsKey(root)) out += FolderRowData(root, "Top of storage", 0, scanned[root] ?: 0, false)
        children(root).forEach { walk(it, 0) }
        out
    }

    fun isExcluded(path: String) = excluded.any { path == it || path.startsWith("$it/") }
    fun parentExcluded(path: String) = excluded.any { path.startsWith("$it/") }
    fun setIncluded(path: String, include: Boolean) {
        graph.settings.update { s ->
            val others = s.excludedFolders.filterNot { it == path || it.startsWith("$path/") }
            s.copy(excludedFolders = if (include) others else others + path)
        }
        rescanJob?.cancel()
        rescanJob = scope.launch {
            delay(600)
            graph.library.rescan()
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar("Folders", onBack = actions::back)
        LazyColumn(
            contentPadding = miniPadding(start = 16.dp, end = 16.dp, bottom = 24.dp, orNavBar = true),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item {
                Text(
                    "Turn a folder off to leave it, and everything inside it, out of your library. " +
                        "Songs saved in more than one folder already show once.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 12.dp),
                )
            }
            if (rows.isEmpty()) {
                item { Text("No folders with music found yet.", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(8.dp)) }
            }
            itemsIndexed(rows, key = { _, r -> r.path }) { i, r ->
                val included = !isExcluded(r.path)
                val locked = parentExcluded(r.path)
                val open = r.path in expanded
                Surface(color = cs.surfaceContainer, shape = segmentShape(i, rows.size), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.padding(start = 4.dp + (r.depth * 18).dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (r.hasChildren) {
                            val turn by animateFloatAsState(if (open) 90f else 0f, label = "chevron")
                            IconButton(
                                onClick = { expanded = if (open) expanded - r.path else expanded + r.path },
                                modifier = Modifier.semantics { contentDescription = if (open) "Hide folders in ${r.name}" else "Show folders in ${r.name}" },
                            ) { Icon(Icons.Rounded.ChevronRight, null, Modifier.rotate(turn)) }
                        } else {
                            Spacer(Modifier.width(48.dp))
                        }
                        Icon(Icons.Rounded.Folder, null, Modifier.size(22.dp), tint = if (included) cs.primary else cs.outline)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(r.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (included) cs.onSurface else cs.onSurfaceVariant)
                            Text(
                                "${r.count} ${if (r.count == 1) "song" else "songs"}" + if (locked) " · left out with its parent" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = included,
                            onCheckedChange = { setIncluded(r.path, it) },
                            enabled = !locked,
                            modifier = Modifier.semantics { contentDescription = "Include ${r.name}" },
                        )
                    }
                }
            }
        }
    }
}

/** The deepest folder every path sits under (for example "/storage/emulated/0"). */
private fun commonRoot(paths: Collection<String>): String {
    if (paths.isEmpty()) return "/"
    var prefix = paths.first().split('/')
    for (p in paths) {
        val parts = p.split('/')
        var i = 0
        while (i < prefix.size && i < parts.size && prefix[i] == parts[i]) i++
        prefix = prefix.take(i)
    }
    val root = prefix.joinToString("/").ifEmpty { "/" }
    // Keep at least the storage volume (for example "/storage/emulated/0"), so its folders are what's listed.
    return if (paths.size == 1 || root == paths.first()) root.substringBeforeLast('/', root) else root
}
