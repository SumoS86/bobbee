@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)

package app.bobbee.music.ui.screens

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bobbee.music.data.DialTrack
import app.bobbee.music.data.Track
import app.bobbee.music.data.SpeedDial
import app.bobbee.music.ui.LocalActions
import app.bobbee.music.ui.components.Artwork
import app.bobbee.music.ui.components.EqBars
import app.bobbee.music.ui.components.Motion
import app.bobbee.music.ui.components.SectionTitle
import app.bobbee.music.ui.components.pressScale
import app.bobbee.music.ui.theme.LocalAppGraph

/**
 * Speed dial: a 3×3 grid of the songs you play most, on swipeable pages. Tap a tile to play it, then carry on
 * through your library from most played down; long-press for more, including pinning it to the front.
 */
@Composable
fun SpeedDialSection(modifier: Modifier = Modifier) {
    val graph = LocalAppGraph.current
    val library by graph.library.library.collectAsStateWithLifecycle()
    // Listens are read once per visit so tiles don't shuffle around while you're looking at them.
    var listens by remember { mutableStateOf<List<app.bobbee.music.data.Listen>?>(null) }
    LaunchedEffect(Unit) {
        graph.library.library.first { !it.isEmpty }
        listens = graph.history.recentListens.first()
    }
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val pins = settings.speedDialPins

    val items = remember(library, listens, pins) { listens?.let { SpeedDial.build(library, it, pins) }.orEmpty() }
    if (items.isEmpty()) return
    val pages = items.chunked(SpeedDial.PAGE)
    val pager = rememberPagerState { pages.size }

    // The grid runs a little wider than the page margins so the artwork can be bigger. The whole section is
    // widened (before [modifier]), so the fade-in layer covers the overhang instead of cropping it.
    val bleed = 10.dp
    Column(
        Modifier
            .layout { m, c ->
                val extra = (bleed * 2).roundToPx()
                val p = m.measure(c.copy(minWidth = c.maxWidth + extra, maxWidth = c.maxWidth + extra))
                layout(c.maxWidth, p.height) { p.place(-extra / 2, 0) }
            }
            .then(modifier),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SectionTitle("Speed dial", Modifier.padding(horizontal = bleed)) { if (pages.size > 1) PageDots(pager) }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val gap = 6.dp
            val tile = (maxWidth - gap * 2) / 3
            val rows = (pages.maxOf { it.size } + 2) / 3
            val pageHeight = tile * rows + gap * (rows - 1)
            HorizontalPager(
                state = pager,
                pageSpacing = 12.dp,
                modifier = Modifier.fillMaxWidth().height(pageHeight),
            ) { page ->
                Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                    pages[page].chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                            row.forEach { DialTile(it, tile, pinned = it.key in pins) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PageDots(pager: PagerState) {
    val cs = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 4.dp)) {
        repeat(pager.pageCount) { i ->
            val selected = pager.currentPage == i
            val w by animateDpAsState(if (selected) 20.dp else 8.dp, Motion.spatial(), label = "dot")
            Box(Modifier.size(width = w, height = 8.dp).clip(CircleShape).background(if (selected) cs.primary else cs.outlineVariant))
        }
    }
}

private val DialShape = RoundedCornerShape(22.dp)

/** A soft fade at the bottom of a tile, so the title reads on any artwork. */
private val DialFade = Brush.verticalGradient(0.42f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.74f))

@Composable
private fun DialTile(item: DialTrack, size: Dp, pinned: Boolean) {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val hub = graph.player
    val library by graph.library.library.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current
    val cs = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    val src = remember { MutableInteractionSource() }
    val shape = DialShape
    val track = item.track

    val stats by graph.history.stats.collectAsStateWithLifecycle()
    // The song you picked, then the rest of your library from most played down (ties go to the one played most
    // recently), with songs you haven't played yet at the end, newest first.
    fun play() {
        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
        val rest = library.tracks.filter { it.path != track.path }.sortedWith(
            compareByDescending<Track> { stats[it.path]?.count ?: 0 }
                .thenByDescending { stats[it.path]?.last ?: 0L }
                .thenByDescending { it.dateAdded },
        )
        hub.playTracks(listOf(track) + rest)
    }
    fun togglePin() = graph.settings.update { s ->
        s.copy(speedDialPins = if (item.key in s.speedDialPins) s.speedDialPins - item.key else listOf(item.key) + s.speedDialPins)
    }
    val playingHere by app.bobbee.music.ui.components.rememberIsCurrent(track.path)

    Box(
        Modifier
            .size(size)
            .pressScale(src)
            .clip(shape)
            .combinedClickable(
                interactionSource = src,
                indication = ripple(),
                onClickLabel = "Play ${track.title}",
                onLongClickLabel = "More options",
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    menu = true
                },
                onClick = { play() },
            )
            .semantics { contentDescription = "${track.title}, ${track.artist}" + if (pinned) ", pinned" else "" },
    ) {
        Artwork(track, Modifier.size(size), RectangleShape)
        // Soft fade at the bottom so the title reads on any artwork.
        Box(Modifier.matchParentSize().background(DialFade))
        if (pinned) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp).clip(CircleShape).background(cs.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.PushPin, null, tint = cs.primary, modifier = Modifier.size(14.dp)) }
        }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 9.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (playingHere) {
                    EqBars(Color.White, playing = app.bobbee.music.ui.components.LocalNowPlaying.current.value.playWhenReady)
                    Spacer(Modifier.width(6.dp))
                }
                Text(track.title, style = MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                track.artist,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.8f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            val album = remember(library, track.albumId) { library.albumById[track.albumId]?.takeUnless { SpeedDial.isLoose(it) } }
            DropdownMenuItem(text = { Text("Play") }, onClick = { menu = false; play() })
            DropdownMenuItem(text = { Text("Play next") }, onClick = {
                menu = false
                val ids = hub.playNext(listOf(track))
                actions.snack("Plays next", "Undo") { hub.removeUids(ids) }
            })
            DropdownMenuItem(text = { Text("Add to queue") }, onClick = {
                menu = false
                val ids = hub.playLast(listOf(track))
                actions.snack("Added to the queue", "Undo") { hub.removeUids(ids) }
            })
            if (album != null) DropdownMenuItem(text = { Text("Go to album") }, onClick = { menu = false; actions.album(album.id) })
            DropdownMenuItem(text = { Text("Go to artist") }, onClick = { menu = false; actions.artist(track.artist) })
            DropdownMenuItem(text = { Text(if (pinned) "Unpin from speed dial" else "Pin to speed dial") }, onClick = { menu = false; togglePin() })
        }
    }
}
