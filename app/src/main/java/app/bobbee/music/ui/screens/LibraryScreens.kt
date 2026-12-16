@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package app.bobbee.music.ui.screens

import app.bobbee.music.ui.components.LocalNowPlaying
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.core.animateDpAsState
import app.bobbee.music.ui.theme.LocalPop
import app.bobbee.music.ui.theme.accentFill
import app.bobbee.music.ui.theme.rememberPress
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.widthIn
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bobbee.music.data.Album
import app.bobbee.music.data.Track
import app.bobbee.music.data.formatLongDuration
import app.bobbee.music.data.tracksCount
import app.bobbee.music.ui.LocalActions
import app.bobbee.music.ui.components.Artwork
import app.bobbee.music.ui.components.BigTitle
import app.bobbee.music.ui.components.EmptyState
import app.bobbee.music.ui.components.GroupRow
import app.bobbee.music.ui.components.IconTile
import app.bobbee.music.ui.components.Mosaic
import app.bobbee.music.ui.components.PolygonShape
import app.bobbee.music.ui.components.Tag
import app.bobbee.music.ui.components.TopBar
import app.bobbee.music.ui.components.TrackRow
import app.bobbee.music.ui.components.shapeFor
import app.bobbee.music.ui.components.pressScale
import app.bobbee.music.ui.theme.LocalAppGraph
import app.bobbee.music.ui.components.miniPadding

private enum class LibTab(val label: String) { Albums("Albums"), Tracks("Tracks"), Artists("Artists"), Genres("Genres"), Folders("Folders") }

@Composable
fun LibraryScreen() {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val library by graph.library.library.collectAsStateWithLifecycle()
    val stats by graph.history.stats.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(LibTab.Albums) }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Spacer(Modifier.height(16.dp))
            BigTitle("Library")
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LibTab.entries.forEach { t ->
                    FilterChip(
                        selected = tab == t,
                        onClick = { tab = t },
                        label = { Text(t.label) },
                        shape = app.bobbee.music.ui.components.animatedCorner(tab == t),
                    )
                }
            }
            when (tab) {
                LibTab.Albums -> AlbumGrid(library.albums)
                LibTab.Tracks -> {
                    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
                    app.bobbee.music.ui.components.PrefetchArtwork(library.tracks, 48.dp, ahead = 24) { listState.visibleRange() }
                    val sections = remember(library.tracks) { app.bobbee.music.ui.components.letterSections(library.tracks) { it.title } }
                    val indexByPath = remember(library.tracks) { library.tracks.withIndex().associate { it.value.path to it.index } }
                    Box(Modifier.fillMaxSize()) {
                    LazyColumn(state = listState, contentPadding = miniPadding(start = 8.dp, end = 8.dp, bottom = 96.dp)) {
                    items(library.tracks, key = { it.path }) { t ->
                        TrackRow(
                            track = t,
                            modifier = Modifier.animateItem(),
                            plays = stats[t.path]?.count ?: 0,
                            onMore = { actions.showTrack(t) },
                        ) { graph.player.playTracks(library.tracks, indexByPath[t.path] ?: library.tracks.indexOf(t)) }
                    }
                    }
                    ListScroller(listState, sections, library.tracks.size)
                    app.bobbee.music.ui.components.JumpToPlaying(
                        indexOf = { indexByPath[it] ?: -1 },
                        visibleItems = { listState.visibleRange() },
                        onJump = { listState.animateScrollToItem(it, -160) },
                        modifier = Modifier.align(Alignment.BottomCenter).padding(miniPadding(bottom = 24.dp)),
                    )
                    }
                }
                LibTab.Artists -> Box(Modifier.fillMaxSize()) {
                    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
                    val sections = remember(library.artists) { app.bobbee.music.ui.components.letterSections(library.artists) { it.name.replace(Articles, "") } }
                    LazyColumn(state = listState, contentPadding = miniPadding(start = 16.dp, end = 16.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    itemsIndexed(library.artists, key = { _, a -> a.name }) { i, a ->
                        GroupRow(
                            index = i, count = library.artists.size, title = a.name,
                            subtitle = "${tracksCount(a.tracks.size)} · ${if (a.albums.size == 1) "1 album" else "${a.albums.size} albums"}",
                            leading = { ArtistAvatar(a.name, 44) },
                            onClick = { actions.artist(a.name) },
                        )
                    }
                    }
                    ListScroller(listState, sections, library.artists.size)
                }
                LibTab.Genres -> Box(Modifier.fillMaxSize()) {
                    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
                    val sections = remember(library.genres) { app.bobbee.music.ui.components.letterSections(library.genres) { it.name } }
                    LazyColumn(state = listState, contentPadding = miniPadding(start = 16.dp, end = 16.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (library.genres.isEmpty()) item { EmptyState("No genres", "None of your songs have a genre tag.") }
                    itemsIndexed(library.genres, key = { _, g -> g.name }) { i, g ->
                        GroupRow(
                            index = i, count = library.genres.size, title = g.name,
                            subtitle = "${g.tracks.size} ${if (g.tracks.size == 1) "track" else "tracks"}",
                            leading = { Mosaic(g.tracks.take(4), PolygonShape(MaterialShapes.Cookie9Sided), 44.dp) },
                            onClick = { actions.genre(g.name) },
                        )
                    }
                    }
                    ListScroller(listState, sections, library.genres.size)
                }
                LibTab.Folders -> FolderContent(null)
            }
        }
        if (!library.isEmpty) {
            val pop = LocalPop.current
            val fabShape = app.bobbee.music.ui.theme.corners(16.dp)
            val fabSrc = remember { MutableInteractionSource() }
            val fabPress = rememberPress(fabSrc)
            Surface(
                // On Albums it shuffles albums, each played in order; everywhere else, every song.
                onClick = { if (tab == LibTab.Albums) graph.player.shuffleAlbums(library.albums) else graph.player.playTracks(library.tracks, shuffle = true) },
                shape = fabShape, color = Color.Transparent, contentColor = pop.content, interactionSource = fabSrc,
                modifier = Modifier.align(Alignment.BottomEnd).padding(miniPadding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 16.dp)).height(56.dp).widthIn(min = 56.dp)
                    .accentFill(pop.container, fabShape, pressed = { fabPress.value }),
            ) {
                // On Albums it shuffles albums (each album's songs stay in order), and says so beside the icon.
                Row(
                    Modifier.animateContentSize().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(Icons.Rounded.Shuffle, contentDescription = if (tab == LibTab.Albums) "Shuffle albums" else "Shuffle all")
                    if (tab == LibTab.Albums) {
                        Spacer(Modifier.width(8.dp))
                        Text("Albums", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
fun ArtistAvatar(name: String, sizeDp: Int) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.size(sizeDp.dp).clip(shapeFor(name)).background(cs.tertiaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() },
            color = cs.onTertiaryContainer,
            fontSize = (sizeDp * 0.36f).sp,
            fontWeight = FontWeight(760),
        )
    }
}

/** Leading articles, which the library leaves out when sorting artists ("The Beatles" under B). */
private val Articles = Regex("^(the|a|an)\\s+", RegexOption.IGNORE_CASE)

/** The visible items of a list, as a range of indexes (empty while nothing is laid out). */
internal fun androidx.compose.foundation.lazy.LazyListState.visibleRange(): IntRange =
    layoutInfo.visibleItemsInfo.let { v -> if (v.isEmpty()) IntRange.EMPTY else v.first().index..v.last().index }

/** The letter rail for a library list, on its right edge (see [app.bobbee.music.ui.components.FastScroller]). */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.ListScroller(
    state: androidx.compose.foundation.lazy.LazyListState,
    sections: List<app.bobbee.music.ui.components.ScrollSection>,
    count: Int,
) {
    app.bobbee.music.ui.components.FastScroller(
        sections = sections,
        itemCount = count,
        firstVisible = { state.firstVisibleItemIndex },
        isScrolling = { state.isScrollInProgress },
        onJump = { state.scrollToItem(it) },
        modifier = Modifier.align(Alignment.TopEnd).padding(miniPadding(bottom = 88.dp)),
    )
}

@Composable
private fun AlbumGrid(albums: List<Album>) {
    val actions = LocalActions.current
    if (albums.isEmpty()) {
        EmptyState("No albums yet", "Albums appear here once your music is scanned.")
        return
    }
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val covers = remember(albums) { albums.map { it.cover } }
    app.bobbee.music.ui.components.PrefetchArtwork(covers, 170.dp) {
        gridState.layoutInfo.visibleItemsInfo.let { v -> if (v.isEmpty()) IntRange.EMPTY else v.first().index..v.last().index }
    }
    val sections = remember(albums) { app.bobbee.music.ui.components.letterSections(albums) { it.title } }
    Box(Modifier.fillMaxSize()) {
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Adaptive(150.dp),
        contentPadding = miniPadding(start = 16.dp, end = 16.dp, bottom = 96.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(albums, key = { it.id }) { a ->
            val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            Column(
                Modifier
                    .animateItem()
                    .pressScale(src)
                    .clip(app.bobbee.music.ui.theme.corners(16.dp))
                    .clickable(interactionSource = src, indication = androidx.compose.material3.ripple(), onClickLabel = "Open album") { actions.album(a.id) },
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Artwork(a.cover, Modifier.fillMaxWidth().aspectRatio(1f), app.bobbee.music.ui.theme.corners(24.dp))
                Column(Modifier.padding(horizontal = 4.dp)) {
                    Text(a.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(a.artist, a.year.takeIf { it > 0 }?.toString()).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
    app.bobbee.music.ui.components.FastScroller(
        sections = sections,
        itemCount = albums.size,
        firstVisible = { gridState.firstVisibleItemIndex },
        isScrolling = { gridState.isScrollInProgress },
        onJump = { gridState.scrollToItem(it) },
        modifier = Modifier.align(Alignment.TopEnd).padding(miniPadding(bottom = 88.dp)),
    )
    }
}

/** Whether the queue is [tracks] (in any order, as after a shuffle), ignoring songs inserted into it since. */
internal fun queueIsFrom(queue: List<app.bobbee.music.playback.QueueEntry>, tracks: List<Track>): Boolean {
    if (tracks.isEmpty()) return false
    var own = 0
    val paths = tracks.mapTo(HashSet(tracks.size)) { it.path }
    for (e in queue) {
        if (e.inserted) continue
        if (e.track.path !in paths) return false
        own++
    }
    return own == tracks.size
}

/** Play (with a menu for queue actions) in one pill, plus shuffle. */
@Composable
fun PlayActions(tracks: List<Track>, modifier: Modifier = Modifier) {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val hub = graph.player
    var open by remember { mutableStateOf(false) }
    var addTo by remember { mutableStateOf(false) }
    var vibe by remember { mutableStateOf(false) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box {
            // Play and the menu of other ways to play share one pill. While this list is the one playing, it's Pause.
            val queue by remember(hub) { hub.state.map { it.queue }.distinctUntilChanged() }.collectAsState(initial = emptyList())
            val mine = remember(queue, tracks) { queueIsFrom(queue, tracks) }
            val playing = mine && LocalNowPlaying.current.value.playWhenReady
            app.bobbee.music.ui.components.PlayPill(
                playing = playing,
                menuOpen = open,
                onClick = { if (mine) hub.togglePlay() else hub.playTracks(tracks) },
                onMenu = { open = !open },
            )
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                DropdownMenuItem(text = { Text("Play next") }, onClick = {
                    open = false
                    val ids = hub.playNext(tracks)
                    actions.snack(if (tracks.size == 1) "1 track plays next" else "${tracks.size} tracks play next", "Undo") { hub.removeUids(ids) }
                })
                DropdownMenuItem(text = { Text("Play after inserted") }, onClick = {
                    open = false
                    val ids = hub.playAfterInserted(tracks)
                    actions.snack("Added after inserted tracks", "Undo") { hub.removeUids(ids) }
                })
                DropdownMenuItem(text = { Text("Play last") }, onClick = {
                    open = false
                    val ids = hub.playLast(tracks)
                    actions.snack("Added to the end of the queue", "Undo") { hub.removeUids(ids) }
                })
                DropdownMenuItem(text = { Text("Add to playlist…") }, onClick = { open = false; addTo = true })
                DropdownMenuItem(text = { Text("Add a vibe…") }, onClick = { open = false; vibe = true })
            }
        }
        FilledTonalIconButton(onClick = { hub.playTracks(tracks, shuffle = true) }, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Rounded.Shuffle, contentDescription = "Shuffle")
        }
    }
    if (addTo) AddToPlaylistDialog(tracks.map { it.path }) { addTo = false }
    if (vibe) VibeDialog(tracks.map { it.path }) { vibe = false }
}

@Composable
internal fun CollectionHeader(title: String, subtitle: String, art: @Composable () -> Unit, tracks: List<Track>, badge: String? = null, onSubtitle: (() -> Unit)? = null) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.Center) {
            art()
            if (badge != null) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 8.dp, y = (-4).dp)
                        .size(64.dp)
                        .clip(PolygonShape(MaterialShapes.SoftBurst))
                        .background(cs.tertiary),
                    contentAlignment = Alignment.Center,
                ) { Text(badge, color = cs.onTertiary, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center) }
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Text(
            subtitle,
            style = MaterialTheme.typography.titleSmall,
            color = if (onSubtitle != null) cs.primary else cs.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = if (onSubtitle != null) Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onSubtitle).padding(6.dp) else Modifier.padding(6.dp),
        )
        Text(
            "${tracksCount(tracks.size)} · ${formatLongDuration(tracks.sumOf { it.durationMs })}",
            style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
        )
        Spacer(Modifier.height(14.dp))
        PlayActions(tracks)
        Spacer(Modifier.height(12.dp))
    }
}

private fun LazyListScope.trackItems(tracks: List<Track>, numbered: Boolean, onPlay: (Int) -> Unit) {
    itemsIndexed(tracks, key = { i, t -> "$i:${t.path}" }) { i, t ->
        val graph = LocalAppGraph.current
        val actions = LocalActions.current
        val stats by graph.history.stats.collectAsStateWithLifecycle()
        val plays = stats[t.path]?.count ?: 0
        TrackRow(
            track = t,
            modifier = Modifier.padding(horizontal = 8.dp),
            plays = plays,
            leadingNumber = if (numbered) (t.trackNumber.takeIf { it > 0 } ?: (i + 1)).toString() else null,
            onMore = { actions.showTrack(t) },
        ) { onPlay(i) }
    }
}

@Composable
fun AlbumScreen(id: Long) {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val library by graph.library.library.collectAsStateWithLifecycle()
    val album = library.albumById[id]
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar("", onBack = actions::back)
        if (album == null) {
            EmptyState("Album not found", "It may have been removed from the device.")
            return
        }
        LazyColumn(contentPadding = miniPadding(bottom = 24.dp)) {
            item {
                CollectionHeader(
                    title = album.title,
                    subtitle = album.artist + (if (album.year > 0) " · ${album.year}" else ""),
                    art = { Artwork(album.cover, Modifier.size(232.dp), PolygonShape(MaterialShapes.Cookie12Sided)) },
                    tracks = album.tracks,
                    badge = if (album.tracks.all { it.isLossless }) "LOSS\nLESS" else null,
                    onSubtitle = { actions.artist(album.artist) },
                )
            }
            trackItems(album.tracks, numbered = true) { graph.player.playTracks(album.tracks, it) }
        }
    }
}

@Composable
fun ArtistScreen(name: String) {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val library by graph.library.library.collectAsStateWithLifecycle()
    val artist = library.findArtist(name)
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar("", onBack = actions::back)
        if (artist == null) {
            EmptyState("Artist not found", "No tracks by $name are on this device.")
            return
        }
        LazyColumn(contentPadding = miniPadding(bottom = 24.dp)) {
            item {
                CollectionHeader(
                    title = artist.name,
                    subtitle = "${artist.albums.size} albums",
                    art = { ArtistAvatar(artist.name, 168) },
                    tracks = artist.tracks,
                )
            }
            if (artist.albums.isNotEmpty()) {
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 12.dp)) {
                        items(artist.albums, key = { it.id }) { a ->
                            Column(Modifier.width(132.dp).clip(app.bobbee.music.ui.theme.corners(16.dp)).clickable { actions.album(a.id) }) {
                                Artwork(a.cover, Modifier.size(132.dp), app.bobbee.music.ui.theme.corners(24.dp))
                                Text(a.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp, start = 4.dp))
                            }
                        }
                    }
                }
            }
            trackItems(artist.tracks, numbered = false) { graph.player.playTracks(artist.tracks, it) }
        }
    }
}

/** Every track with a genre (genres in a combined tag like "Rock; Pop" are split, as artists are). */
@Composable
fun GenreScreen(name: String) {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val library by graph.library.library.collectAsStateWithLifecycle()
    val genre = library.genreByName[name]
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar("", onBack = actions::back)
        if (genre == null) {
            EmptyState("Genre not found", "No tracks tagged $name are on this device.")
            return
        }
        LazyColumn(contentPadding = miniPadding(bottom = 24.dp)) {
            item {
                CollectionHeader(
                    title = genre.name,
                    subtitle = "Genre",
                    art = { Mosaic(genre.tracks.take(4), PolygonShape(MaterialShapes.Cookie9Sided), 220.dp) },
                    tracks = genre.tracks,
                )
            }
            trackItems(genre.tracks, numbered = false) { graph.player.playTracks(genre.tracks, it) }
        }
    }
}

@Composable
fun PlaylistScreen(id: Long) {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val playlists by graph.history.playlists.collectAsState(initial = emptyList())
    val items by remember(id) { graph.history.playlistTracks(id) }.collectAsState(initial = emptyList())
    val playlist = playlists.firstOrNull { it.id == id }
    var confirmDelete by remember { mutableStateOf(false) }
    val tracks = items.map { it.second }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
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
        TopBar("", onBack = actions::back) {
            IconButton(onClick = { pickFile(actions) { exporter.launch((playlist?.name ?: "Playlist") + ".m3u8") } }) {
                Icon(Icons.Rounded.SaveAlt, contentDescription = "Save as an M3U8 file")
            }
            // Deleting is kept out of the bar, in the menu (as on smart playlists), so it isn't one tap away.
            Box {
                var menu by remember { mutableStateOf(false) }
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = "More for this playlist") }
                androidx.compose.material3.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    androidx.compose.material3.DropdownMenuItem(text = { Text("Delete playlist") }, onClick = { menu = false; confirmDelete = true })
                }
            }
        }
        LazyColumn(contentPadding = miniPadding(bottom = 24.dp)) {
            item {
                CollectionHeader(
                    title = playlist?.name ?: "Playlist",
                    subtitle = "Playlist",
                    art = { Mosaic(tracks, PolygonShape(MaterialShapes.Cookie9Sided), 220.dp) },
                    tracks = tracks,
                )
            }
            if (items.isEmpty()) item { EmptyState("Empty playlist", "Add tracks from any track's menu.") }
            else item { Text("Swipe a song away to take it out.", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)) }
            itemsIndexed(items, key = { _, it -> it.first.id }) { i, (item, t) ->
                TrackRow(
                    track = t,
                    modifier = Modifier.padding(app.bobbee.music.ui.components.TilePadding).animateItem(),
                    shape = app.bobbee.music.ui.components.tileShape(i, items.size),
                    container = app.bobbee.music.ui.components.tileColor(),
                    onMore = { actions.showTrack(t) },
                    // Swipe a song away to take it out of the playlist.
                    onSwipeRemove = {
                        graph.history.removeFromPlaylist(item.id)
                        actions.snack("Removed “${t.title}”", "Undo", long = true) { graph.history.restorePlaylistItem(item) }
                    },
                ) { graph.player.playTracks(tracks, i) }
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete playlist?") },
            text = { Text("The tracks stay on your device; only the playlist is removed.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    graph.history.deletePlaylist(id)
                    actions.back()
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

/** [onDone]: closed, whether or not a playlist was made. [onAdded]: one was, with [paths] in it. */
@Composable
fun NewPlaylistDialog(paths: List<String>, onAdded: () -> Unit = {}, onDone: () -> Unit) {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("New playlist") },
        text = { app.bobbee.music.ui.components.RoundedField(name, { name = it }, label = "Name") },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                graph.history.createPlaylist(name.trim(), paths)
                if (paths.isNotEmpty()) actions.snack("Added to ${name.trim()}")
                onAdded()
                onDone()
            }) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel") } },
    )
}

/** [onDone]: closed, whether or not anything was added. [onAdded]: [paths] went into a playlist. */
@Composable
fun AddToPlaylistDialog(paths: List<String>, onAdded: () -> Unit = {}, onDone: () -> Unit) {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val playlists by graph.history.playlists.collectAsState(initial = emptyList())
    var creating by remember { mutableStateOf(false) }
    if (creating) {
        NewPlaylistDialog(paths, onAdded) { creating = false; onDone() }
        return
    }
    AlertDialog(
        onDismissRequest = onDone,
        icon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null) },
        title = { Text("Add to playlist") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                item { GroupRow(0, 1, "New playlist…", icon = Icons.Rounded.Add, onClick = { creating = true }, modifier = Modifier.padding(bottom = 8.dp)) }
                itemsIndexed(playlists, key = { _, p -> p.id }) { i, p ->
                    GroupRow(i, playlists.size, p.name, subtitle = tracksCount(p.count), onClick = {
                        graph.history.addToPlaylist(p.id, paths)
                        actions.snack("Added to ${p.name}")
                        onAdded()
                        onDone()
                    })
                }
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text("Cancel") } },
    )
}

/** Folder browser. With a null path it starts at the top of the music folders. */
@Composable
fun FolderScreen(path: String?) {
    val actions = LocalActions.current
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar("Folders", onBack = actions::back)
        FolderContent(path)
    }
}

@Composable
fun FolderContent(path: String?) {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val library by graph.library.library.collectAsStateWithLifecycle()
    val root = library.folderRoot
    var dir by rememberSaveable(path, root) { mutableStateOf(path ?: root) }
    val subs = remember(dir, library) { library.subfolders(dir) }
    val here = library.folders[dir].orEmpty()
    val crumbs = remember(dir, root) {
        val rel = dir.removePrefix(root).trim('/').split('/').filter { it.isNotEmpty() }
        listOf(root to "Storage") + rel.mapIndexed { i, name -> (root.trimEnd('/') + "/" + rel.take(i + 1).joinToString("/")) to name }
    }
    LazyColumn(contentPadding = miniPadding(start = 16.dp, end = 16.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        item {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                crumbs.forEachIndexed { i, (p, name) ->
                    if (i > 0) Text("/", color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(horizontal = 2.dp))
                    Text(
                        name,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (i == crumbs.lastIndex) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { dir = p }.padding(horizontal = 6.dp, vertical = 10.dp),
                    )
                }
            }
        }
        if (here.isNotEmpty() || subs.isNotEmpty()) {
            item {
                val all = if (here.isNotEmpty()) here else library.tracks.filter { it.folder.startsWith(dir.trimEnd('/') + "/") }
                PlayActions(all, Modifier.padding(bottom = 12.dp))
            }
        }
        itemsIndexed(subs, key = { _, s -> "d:$s" }) { i, s ->
            GroupRow(
                index = i, count = subs.size, title = s.substringAfterLast('/'),
                subtitle = tracksCount(library.countUnder(s)),
                leading = { IconTile(Icons.Rounded.Folder) },
                onClick = { dir = s },
            )
        }
        if (subs.isNotEmpty() && here.isNotEmpty()) item { Spacer(Modifier.height(12.dp)) }
        itemsIndexed(here, key = { _, t -> "t:" + t.path }) { i, t ->
            TrackRow(
                track = t,
                subtitle = t.fileName + " · " + t.formatLabel,
                onMore = { actions.showTrack(t) },
            ) { graph.player.playTracks(here, i) }
        }
    }
}
