@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.bobbee.music.ui.screens

import app.bobbee.music.data.SearchRank
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import androidx.compose.runtime.produceState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bobbee.music.data.Track
import app.bobbee.music.data.tracksCount
import app.bobbee.music.ui.LocalActions
import app.bobbee.music.ui.components.Artwork
import app.bobbee.music.ui.components.EmptyState
import app.bobbee.music.ui.components.GroupRow
import app.bobbee.music.ui.components.IconTile
import app.bobbee.music.ui.components.SectionLabel
import app.bobbee.music.ui.components.TrackRow
import app.bobbee.music.ui.theme.LocalAppGraph
import app.bobbee.music.ui.components.miniPadding

private enum class Filter(val label: String) { All("All"), Tracks("Tracks"), Vibes("Vibes"), Albums("Albums"), Artists("Artists"), Folders("Folders") }

@Composable
fun SearchScreen() {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val library by graph.library.library.collectAsStateWithLifecycle()
    val stats by graph.history.stats.collectAsStateWithLifecycle()
    val vibesByPath by graph.history.vibesByPath.collectAsStateWithLifecycle()
    val vibeCounts by graph.history.vibeCounts.collectAsState(initial = emptyList())
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(Filter.All) }
    val focus = remember { FocusRequester() }
    val cs = MaterialTheme.colorScheme
    LaunchedEffect(Unit) { focus.requestFocus() }

    val q = query.trim().lowercase()
    val words = q.split(' ').filter { it.isNotEmpty() }

    // Ranked results (exact, then starts-with, word starts, contains, one letter off; titles count most), worked out
    // off the main thread a moment after typing stops.
    val results by produceState(SearchResults.EMPTY, q, library, vibesByPath) {
        if (q.isEmpty()) {
            value = SearchResults.EMPTY
            return@produceState
        }
        delay(120)
        value = withContext(Dispatchers.Default) {
            SearchResults(
                tracks = library.search.tracks(q, extra = { t -> vibesByPath[t.path].orEmpty() }, plays = { stats[it.path]?.count ?: 0 }),
                albums = SearchRank.rank(q, library.albums, { listOf(SearchRank.Field(it.title, 1f), SearchRank.Field(it.artist, 0.6f)) }, { it.tracks.size }),
                artists = SearchRank.rank(q, library.artists, { listOf(SearchRank.Field(it.name, 1f)) }, { it.tracks.size }),
                folders = SearchRank.rank(q, library.folders.keys.toList(), { listOf(SearchRank.Field(it.substringAfterLast('/'), 1f)) }),
            )
        }
    }
    val tracks = results.tracks
    val albums = results.albums
    val artists = results.artists
    val folders = results.folders
    val vibes = remember(q, vibeCounts) { vibeCounts.filter { v -> words.isNotEmpty() && words.all { ("#" + v.vibe).contains(it.removePrefix("#")) } } }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Surface(color = cs.surfaceContainerHigh, shape = RoundedCornerShape(28.dp), modifier = Modifier.fillMaxWidth().padding(16.dp).height(56.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = actions::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface),
                    cursorBrush = SolidColor(cs.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = "Search" },
                    decorationBox = { inner ->
                        if (query.isEmpty()) Text("Tracks, #vibes, albums, folders", color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                        inner()
                    },
                )
                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, contentDescription = "Clear search") }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Filter.entries.forEach { f ->
                FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.label) }, shape = app.bobbee.music.ui.components.animatedCorner(filter == f))
            }
        }

        if (words.isEmpty()) {
            EmptyState("Search your library", "Matches titles, artists, albums, genres, file names and folders. Start with # to find a vibe.")
            return@Column
        }
        val show = { f: Filter -> filter == Filter.All || filter == f }
        val nothing = (!show(Filter.Tracks) || tracks.isEmpty()) && (!show(Filter.Vibes) || vibes.isEmpty()) && (!show(Filter.Albums) || albums.isEmpty()) &&
            (!show(Filter.Artists) || artists.isEmpty()) && (!show(Filter.Folders) || folders.isEmpty())
        if (nothing) {
            EmptyState("Nothing found", "No matches for “${query.trim()}”.")
            return@Column
        }

        LazyColumn(contentPadding = miniPadding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 24.dp)) {
            if (show(Filter.Tracks) && tracks.isNotEmpty()) {
                item { SectionLabel("Tracks · ${tracks.size}") }
                items(tracks.take(if (filter == Filter.All) 8 else 400), key = { "t" + it.path }) { t ->
                    TrackRow(
                        track = t,
                        plays = stats[t.path]?.count ?: 0,
                        subtitle = null,
                        onMore = { actions.showTrack(t) },
                    ) { graph.player.playTracks(tracks, tracks.indexOf(t)) }
                }
            }
            if (show(Filter.Vibes) && vibes.isNotEmpty()) {
                item(key = "vibes") {
                    Column(Modifier.padding(bottom = 4.dp)) {
                        SectionLabel("Vibes · ${vibes.size}")
                        androidx.compose.foundation.layout.FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(horizontal = 4.dp),
                        ) { vibes.forEach { v -> app.bobbee.music.ui.components.VibeChip(v.vibe) { actions.vibe(v.vibe) } } }
                    }
                }
            }
            if (show(Filter.Albums) && albums.isNotEmpty()) {
                item { SectionLabel("Albums · ${albums.size}", Modifier.padding(top = 8.dp)) }
                itemsIndexed(albums.take(if (filter == Filter.All) 6 else 300), key = { _, a -> "a${a.id}" }) { i, a ->
                    GroupRow(
                        index = i, count = minOf(albums.size, if (filter == Filter.All) 6 else 300), title = a.title, subtitle = a.artist,
                        leading = { Artwork(a.cover, Modifier.size(44.dp), app.bobbee.music.ui.theme.corners(12.dp)) },
                        onClick = { actions.album(a.id) },
                    )
                }
            }
            if (show(Filter.Artists) && artists.isNotEmpty()) {
                item { SectionLabel("Artists · ${artists.size}", Modifier.padding(top = 8.dp)) }
                itemsIndexed(artists.take(if (filter == Filter.All) 6 else 300), key = { _, a -> "r" + a.name }) { i, a ->
                    GroupRow(
                        index = i, count = minOf(artists.size, if (filter == Filter.All) 6 else 300), title = a.name,
                        subtitle = tracksCount(a.tracks.size), leading = { ArtistAvatar(a.name, 44) },
                        onClick = { actions.artist(a.name) },
                    )
                }
            }
            if (show(Filter.Folders) && folders.isNotEmpty()) {
                item { SectionLabel("Folders · ${folders.size}", Modifier.padding(top = 8.dp)) }
                itemsIndexed(folders.take(if (filter == Filter.All) 6 else 300), key = { _, f -> "f$f" }) { i, f ->
                    GroupRow(
                        index = i, count = minOf(folders.size, if (filter == Filter.All) 6 else 300), title = f.substringAfterLast('/'),
                        subtitle = f, leading = { IconTile(Icons.Rounded.Folder) },
                        onClick = { actions.folder(f) },
                    )
                }
            }
        }
    }
}

private data class SearchResults(
    val tracks: List<Track>,
    val albums: List<app.bobbee.music.data.Album>,
    val artists: List<app.bobbee.music.data.Artist>,
    val folders: List<String>,
) {
    companion object {
        val EMPTY = SearchResults(emptyList(), emptyList(), emptyList(), emptyList())
    }
}
