@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package app.bobbee.music.ui.screens

import app.bobbee.music.ui.components.readableWidth

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bobbee.music.data.formatLongDuration
import app.bobbee.music.data.tracksCount
import app.bobbee.music.ui.LocalActions
import app.bobbee.music.ui.Routes
import app.bobbee.music.ui.components.Artwork
import app.bobbee.music.ui.components.EmptyState
import app.bobbee.music.ui.components.Mosaic
import app.bobbee.music.ui.components.PolygonShape
import app.bobbee.music.ui.components.SectionTitle
import app.bobbee.music.ui.components.TrackRow
import app.bobbee.music.ui.components.shapeFor
import app.bobbee.music.ui.components.enterOnce
import app.bobbee.music.ui.components.pressScale
import app.bobbee.music.ui.theme.LocalAppGraph
import app.bobbee.music.ui.theme.velvet
import java.time.LocalDate
import app.bobbee.music.ui.components.miniPadding

@Composable
fun HomeScreen() {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val hub = graph.player
    val library by graph.library.library.collectAsStateWithLifecycle()
    val indexer by graph.library.indexer.collectAsStateWithLifecycle()
    val recentHeard by graph.history.recentTracks.collectAsState(initial = emptyList())
    val lost by graph.history.lostMemories.collectAsState(initial = null)
    val mixes by graph.history.mixes.collectAsState(initial = emptyList())
    val top by remember { graph.history.top(app.bobbee.music.data.StatsRange.Month, 5) }.collectAsState(initial = emptyList())
    val cs = MaterialTheme.colorScheme

    val recent = recentHeard

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding().readableWidth(),
        contentPadding = miniPadding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item {
            Surface(
                color = cs.surfaceContainerHigh,
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.fillMaxWidth().height(56.dp).enterOnce(0),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier
                            .weight(1f)
                            .height(56.dp)
                            .clickable(onClickLabel = "Search") { actions.go(Routes.Search) }
                            .padding(start = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Icon(Icons.Rounded.Search, contentDescription = null, tint = cs.onSurfaceVariant)
                        Text("Search tracks, albums, folders", color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                    }
                    IconButton(onClick = { actions.go(Routes.Settings) }) { Icon(Icons.Rounded.Settings, contentDescription = "Settings") }
                    Spacer(Modifier.width(4.dp))
                }
            }
        }

        if (library.isEmpty) {
            item {
                if (indexer.scanning || indexer.lastScan == 0L) {
                    Column(Modifier.fillMaxWidth().padding(48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        LoadingIndicator(Modifier.size(64.dp))
                        Spacer(Modifier.height(12.dp))
                        Text("Reading your library…", style = MaterialTheme.typography.titleMedium)
                    }
                } else {
                    EmptyState(
                        title = "No music found",
                        body = "Bobbee plays audio files stored on this device. Copy some music over, then rescan.",
                        action = { TextButton(onClick = { actions.go(Routes.Settings) }) { Text("Open settings") } },
                    )
                }
            }
            return@LazyColumn
        }

        item(key = "speed-dial") { SpeedDialSection(Modifier.enterOnce(1)) }
        item(key = "your-week") { YourWeekCard(Modifier.enterOnce(2)) }

        if (recentHeard.isNotEmpty()) item(key = "recent") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.enterOnce(2)) {
                SectionTitle("Recent listens") {
                    TextButton(onClick = { actions.topLevel(Routes.History) }) { Text("History") }
                }
                val carousel = rememberCarouselState { recent.size }
                HorizontalMultiBrowseCarousel(
                    state = carousel,
                    preferredItemWidth = 214.dp,
                    itemSpacing = 8.dp,
                    modifier = Modifier.fillMaxWidth().height(184.dp),
                ) { i ->
                    val t = recent[i]
                    Box(
                        Modifier
                            .fillMaxSize()
                            .maskClip(MaterialTheme.shapes.extraLarge)
                            .clickable(onClickLabel = "Play") { hub.playTracks(recent, i) }
                            .semantics { contentDescription = "${t.title} by ${t.artist}" },
                    ) {
                        Artwork(t, Modifier.fillMaxSize(), RectangleShape)
                        val info = carouselItemDrawInfo
                        Row(
                            Modifier
                                .align(Alignment.BottomStart)
                                .padding(10.dp)
                                .graphicsLayer { alpha = ((info.size - info.maxSize * 0.7f) / (info.maxSize * 0.3f)).coerceIn(0f, 1f) }
                                .clip(app.bobbee.music.ui.theme.corners(20.dp))
                                .background(cs.surfaceContainerHigh)
                                .velvet()
                                .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)
                                .width(170.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(t.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(t.artist, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Box(Modifier.size(34.dp).clip(app.bobbee.music.ui.theme.corners(12.dp)).background(cs.primary), contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.PlayArrow, null, tint = cs.onPrimary, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
        }

        lost?.let { memories ->
            item {
                val year = LocalDate.now().year - memories.yearsAgo
                Surface(
                    color = cs.tertiaryContainer,
                    contentColor = cs.onTertiaryContainer,
                    shape = app.bobbee.music.ui.theme.corners(28.dp),
                    modifier = Modifier.fillMaxWidth().enterOnce(3),
                    onClick = { hub.playTracks(memories.tracks) },
                ) {
                    Row(Modifier.velvet(1.3f).padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Box(Modifier.size(width = 100.dp, height = 68.dp)) {
                            val shapes = listOf(MaterialShapes.Cookie9Sided, MaterialShapes.Flower, MaterialShapes.Clover4Leaf)
                            memories.tracks.distinctBy { it.albumId }.take(3).forEachIndexed { i, t ->
                                Artwork(
                                    t,
                                    Modifier.offset(x = (i * 22).dp, y = listOf(6, 0, 14)[i].dp).size(56.dp),
                                    PolygonShape(shapes[i]),
                                )
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            Text("Lost memories", style = MaterialTheme.typography.labelMedium)
                            Text("This week, $year", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight(760))
                            Text("${tracksCount(memories.tracks.size)} · ${formatLongDuration(memories.tracks.sumOf { it.durationMs })}", style = MaterialTheme.typography.bodyMedium)
                        }
                        app.bobbee.music.ui.components.AccentIconButton(
                            onClick = { hub.playTracks(memories.tracks) },
                            shape = app.bobbee.music.ui.theme.corners(18.dp),
                            modifier = Modifier.size(52.dp),
                        ) { Icon(Icons.Rounded.PlayArrow, contentDescription = "Play lost memories") }
                    }
                }
            }
        }

        if (mixes.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.enterOnce(4)) {
                    SectionTitle("Mixes") {
                        Text("From your listens", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(end = 16.dp), modifier = Modifier.padding(end = 0.dp)) {
                        items(mixes, key = { it.key }) { mix ->
                            val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                            Column(
                                Modifier
                                    .animateItem()
                                    .width(112.dp)
                                    .pressScale(src)
                                    .clip(app.bobbee.music.ui.theme.corners(12.dp))
                                    .clickable(interactionSource = src, indication = androidx.compose.material3.ripple(), onClickLabel = "Play ${mix.name}") { hub.playTracks(mix.tracks, shuffle = true) },
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Mosaic(mix.tracks, shapeFor(mix.key), 112.dp)
                                Column {
                                    Text(mix.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(mix.subtitle, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }

        if (top.isNotEmpty()) {
            item {
                SectionTitle("Most played this month", Modifier.enterOnce(5)) {
                    TextButton(onClick = { actions.go(Routes.Stats) }) { Text("Your listening") }
                }
            }
            items(top, key = { "top-" + it.track.path }) { r ->
                TrackRow(
                    track = r.track,
                    modifier = Modifier.animateItem(),
                    plays = r.count,
                    onMore = { actions.showTrack(r.track) },
                ) { hub.playTracks(top.map { it.track }, top.indexOf(r)) }
            }
        }
    }
}
