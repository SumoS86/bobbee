@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.bobbee.music.ui.screens

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bobbee.music.data.Ranked
import app.bobbee.music.data.StatsSummary
import app.bobbee.music.data.StatsWindow
import app.bobbee.music.data.Track
import app.bobbee.music.ui.LocalActions
import app.bobbee.music.ui.components.AccentButton
import app.bobbee.music.ui.components.Artwork
import app.bobbee.music.ui.components.BobbeeMark
import app.bobbee.music.ui.components.PolygonShape
import app.bobbee.music.ui.components.shapeFor
import app.bobbee.music.ui.theme.LocalAppGraph
import app.bobbee.music.ui.theme.LocalIsDark
import app.bobbee.music.ui.theme.LocalPop
import app.bobbee.music.ui.theme.PopColors
import app.bobbee.music.ui.theme.Schemes
import app.bobbee.music.ui.theme.SeedCache
import app.bobbee.music.ui.theme.accentFill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * A year in music, as a story: one big fact per page, in the colours of the year's top song. Swipe, or tap the right
 * or left side, to move through it. The last page is a card to share (a picture, through Android's share sheet).
 */
@Composable
fun RecapScreen(year: Int) {
    val graph = LocalAppGraph.current
    val w = remember(year) { StatsWindow.CalendarYear(year) }
    val summary by remember(w) { graph.stats.summary(w) }.collectAsStateWithLifecycle(null)
    val top by remember(w) { graph.stats.topSongs(w, 5) }.collectAsStateWithLifecycle(emptyList())
    val months by remember(year) { graph.stats.songOfEachMonth(year) }.collectAsStateWithLifecycle(emptyList())
    val first by remember(w) { graph.stats.firstListen(w) }.collectAsStateWithLifecycle(null)
    val hours by remember(w) { graph.stats.minutesByHour(w) }.collectAsStateWithLifecycle(LongArray(24))
    val fresh by remember(w) { graph.stats.newDiscoveries(w, 8) }.collectAsStateWithLifecycle(emptyList())
    val s = summary ?: return

    RecapColours(s.topSong?.item) {
        val pages = buildList<@Composable () -> Unit> {
            add { CoverPage(year) }
            add { MinutesPage(s) }
            first?.let { l -> add { FirstPage(l.track, l.timestamp) } }
            s.topSong?.let { t -> add { SongPage(t) } }
            s.topArtist?.let { a -> add { ArtistPage(a.item.name, a.item.art, a.plays, a.minutes) } }
            if (top.size >= 3) add { TopFivePage(top) }
            if (months.size >= 2) add { MonthsPage(months.map { it.first to it.second.item }) }
            if (hours.any { it > 0 }) add { HabitsPage(hours, s) }
            if (s.newSongs > 0) add { DiscoveriesPage(s.newSongs, fresh) }
            add { SharePage(year, s, top) }
        }
        RecapPager(pages)
    }
}

/** The Recap in the colours of [seedTrack]'s artwork, whatever is playing now. */
@Composable
private fun RecapColours(seedTrack: Track?, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = LocalIsDark.current
    val seed by produceState<Int?>(null, seedTrack) { value = seedTrack?.let { SeedCache.seedFor(context, it) } }
    val sd = seed
    if (sd == null) {
        content()
        return
    }
    val scheme = remember(sd, dark) { Schemes.build(sd, dark, pureBlack = false) }
    val pop = remember(sd, dark) { Schemes.pop(sd, dark) }
    MaterialTheme(colorScheme = scheme, typography = MaterialTheme.typography) {
        CompositionLocalProvider(LocalPop provides PopColors(pop.first, pop.second), content = content)
    }
}

@Composable
private fun RecapPager(pages: List<@Composable () -> Unit>) {
    val actions = LocalActions.current
    val cs = MaterialTheme.colorScheme
    val pager = rememberPagerState { pages.size }
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxSize().background(cs.primaryContainer)) {
        app.bobbee.music.ui.theme.VelvetBackdrop(glowStrength = 1.8f)
        HorizontalPager(pager, Modifier.fillMaxSize()) { i ->
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(i) {
                        detectTapGestures { at ->
                            scope.launch {
                                val next = if (at.x > size.width / 2f) i + 1 else i - 1
                                if (next in pages.indices) pager.animateScrollToPage(next)
                            }
                        }
                    }
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(start = 28.dp, end = 28.dp, top = 64.dp, bottom = 32.dp),
                contentAlignment = Alignment.Center,
            ) { pages[i]() }
        }
        // Story progress along the top, and a way out.
        Column(Modifier.statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(pages.size) { i ->
                    Box(
                        Modifier
                            .weight(1f)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(cs.onPrimaryContainer.copy(alpha = if (i <= pager.currentPage) 0.9f else 0.25f)),
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                IconButton(onClick = actions::back) { Icon(Icons.Rounded.Close, contentDescription = "Close", tint = cs.onPrimaryContainer) }
            }
        }
    }
}

// ---- pages ----

@Composable
private fun Kicker(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f), textAlign = TextAlign.Center)
}

@Composable
private fun Big(text: String, maxLines: Int = 2) {
    Text(
        text, style = MaterialTheme.typography.displayMedium, color = MaterialTheme.colorScheme.onPrimaryContainer,
        textAlign = TextAlign.Center, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f), textAlign = TextAlign.Center)
}

@Composable
private fun PageColumn(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) { content() }
}

@Composable
private fun CoverPage(year: Int) {
    PageColumn {
        BobbeeMark(Modifier.size(176.dp))
        Spacer(Modifier.height(8.dp))
        Text("$year", style = MaterialTheme.typography.displayLarge.copy(fontSize = MaterialTheme.typography.displayLarge.fontSize * 1.6f), color = MaterialTheme.colorScheme.onPrimaryContainer)
        Kicker("Your year in music")
        Spacer(Modifier.height(24.dp))
        Note("Tap or swipe to begin")
    }
}

@Composable
private fun MinutesPage(s: StatsSummary) {
    PageColumn {
        Kicker("This year you played")
        Big(formatMinutes(s.minutes))
        Kicker("of music")
        Spacer(Modifier.height(12.dp))
        Note("%,d plays of %,d different songs, by %,d artists.".format(s.plays, s.songs, s.artists))
        val days = s.minutes / (60 * 24)
        if (days >= 1) Note("Back to back, that's ${if (days == 1L) "a whole day" else "$days whole days"} of music.")
    }
}

@Composable
private fun FirstPage(track: Track, at: Long) {
    val date = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()
    PageColumn {
        Kicker("Your year started with")
        Artwork(track, Modifier.size(220.dp), PolygonShape(MaterialShapes.Cookie9Sided))
        Big(track.title)
        Note("${track.artist}, on ${date.format(DateTimeFormatter.ofPattern("d MMMM"))}")
    }
}

@Composable
private fun SongPage(t: Ranked<Track>) {
    PageColumn {
        Kicker("Your song of the year")
        Artwork(t.item, Modifier.size(248.dp), PolygonShape(MaterialShapes.Cookie12Sided))
        Big(t.item.title)
        Note("${t.item.artist} · ${t.plays} plays")
    }
}

@Composable
private fun ArtistPage(name: String, art: Track, plays: Int, minutes: Long) {
    PageColumn {
        Kicker("You kept coming back to")
        Artwork(art, Modifier.size(232.dp), shapeFor(name))
        Big(name)
        Note("$plays plays · ${formatMinutes(minutes)} of music")
    }
}

@Composable
private fun TopFivePage(top: List<Ranked<Track>>) {
    val cs = MaterialTheme.colorScheme
    PageColumn {
        Kicker("Your top songs")
        Spacer(Modifier.height(4.dp))
        top.take(5).forEachIndexed { i, r ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", style = MaterialTheme.typography.headlineMedium, color = cs.onPrimaryContainer, modifier = Modifier.width(36.dp))
                Artwork(r.item, Modifier.size(56.dp), app.bobbee.music.ui.theme.corners(16.dp))
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(r.item.title, style = MaterialTheme.typography.titleMedium, color = cs.onPrimaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${r.item.artist} · ${r.plays} plays", style = MaterialTheme.typography.bodyMedium, color = cs.onPrimaryContainer.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun MonthsPage(months: List<Pair<java.time.YearMonth, Track>>) {
    val cs = MaterialTheme.colorScheme
    PageColumn {
        Kicker("A song for every month")
        Spacer(Modifier.height(4.dp))
        months.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { (ym, t) ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Artwork(t, Modifier.fillMaxWidth().aspectRatio(1f), app.bobbee.music.ui.theme.corners(18.dp))
                        Text(
                            ym.month.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                            style = MaterialTheme.typography.labelLarge, color = cs.onPrimaryContainer,
                        )
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun HabitsPage(hours: LongArray, s: StatsSummary) {
    PageColumn {
        Kicker("How you listened")
        HourClock(hours, Modifier.fillMaxWidth())
        s.busiestDay?.let { Note("Your busiest day was ${it.format(DateTimeFormatter.ofPattern("EEEE d MMMM"))}.") }
        if (s.longestStreakDays > 1) Note("Your longest run was ${s.longestStreakDays} days in a row.")
    }
}

@Composable
private fun DiscoveriesPage(count: Int, fresh: List<Track>) {
    PageColumn {
        Kicker("New to you this year")
        Big("%,d".format(count), maxLines = 1)
        Kicker(if (count == 1) "song you'd never played" else "songs you'd never played")
        Spacer(Modifier.height(8.dp))
        // A fanned stack, each cover ringed in the page colour so the overlaps read as separate songs.
        val ring = MaterialTheme.colorScheme.primaryContainer
        Row(horizontalArrangement = Arrangement.spacedBy((-18).dp), verticalAlignment = Alignment.CenterVertically) {
            fresh.distinctBy { it.albumId }.ifEmpty { fresh }.take(5).forEachIndexed { i, t ->
                Box(
                    Modifier
                        .graphicsLayer { rotationZ = (i - 2) * 6f; translationY = kotlin.math.abs(i - 2) * 10f }
                        .size(78.dp)
                        .clip(CircleShape)
                        .background(ring)
                        .padding(4.dp),
                ) { Artwork(t, Modifier.fillMaxSize(), CircleShape) }
            }
        }
    }
}

/** The last page: the shareable card, and Share and Done. */
@Composable
private fun SharePage(year: Int, s: StatsSummary, top: List<Ranked<Track>>) {
    val context = LocalContext.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val layer = rememberGraphicsLayer()
    PageColumn {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(0.8f)
                .drawWithContent {
                    layer.record { this@drawWithContent.drawContent() }
                    drawLayer(layer)
                },
        ) { ShareCard(year, s, top) }
        Spacer(Modifier.height(4.dp))
        AccentButton(
            onClick = {
                scope.launch {
                    val bitmap = layer.toImageBitmap().asAndroidBitmap()
                    val uri = withContext(Dispatchers.IO) {
                        val dir = java.io.File(context.cacheDir, "shared").apply { mkdirs() }
                        val file = java.io.File(dir, "bobbee-recap-$year.png")
                        file.outputStream().use { bitmap.copy(android.graphics.Bitmap.Config.ARGB_8888, false).compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                        androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".share", file)
                    }
                    val send = Intent(Intent.ACTION_SEND)
                        .setType("image/png")
                        .putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    context.startActivity(Intent.createChooser(send, "Share your $year"))
                }
            },
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            Icon(Icons.Rounded.Share, null, Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text("Share")
        }
        TextButton(onClick = actions::back) { Text("Done", color = MaterialTheme.colorScheme.onPrimaryContainer) }
    }
}

/** The card people share: the year, minutes of music, the song and artist of the year, and the top five. */
@Composable
private fun ShareCard(year: Int, s: StatsSummary, top: List<Ranked<Track>>) {
    val cs = MaterialTheme.colorScheme
    val pop = LocalPop.current
    val shape = app.bobbee.music.ui.theme.corners(32.dp)
    Box(Modifier.fillMaxSize().clip(shape).background(cs.surfaceContainerHigh)) {
        // A lit band of the accent across the top, with the call's rings.
        Box(Modifier.fillMaxWidth().aspectRatio(2.6f).accentFill(pop.container, androidx.compose.ui.graphics.RectangleShape)) {
            Canvas(Modifier.matchParentSize().clipToBounds()) {
                for (r in listOf(0.55f, 0.85f, 1.15f)) {
                    drawArc(
                        pop.content.copy(alpha = 0.14f), -50f, 100f, false,
                        topLeft = Offset(size.width * 0.62f - size.height * r, size.height * 0.5f - size.height * r),
                        size = Size(size.height * r * 2, size.height * r * 2), style = Stroke(size.height * 0.06f),
                    )
                }
            }
            Column(Modifier.padding(20.dp)) {
                Text("$year in music", style = MaterialTheme.typography.titleMedium, color = pop.content.copy(alpha = 0.85f))
                Text(formatMinutes(s.minutes), style = MaterialTheme.typography.headlineLarge, color = pop.content)
                Text("of music · %,d plays".format(s.plays), style = MaterialTheme.typography.bodyMedium, color = pop.content.copy(alpha = 0.85f))
            }
        }
        Column(Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, bottom = 16.dp).padding(top = 132.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            top.take(5).forEachIndexed { i, r ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}", style = MaterialTheme.typography.titleMedium, color = cs.primary, modifier = Modifier.width(22.dp))
                    Artwork(r.item, Modifier.size(36.dp), app.bobbee.music.ui.theme.corners(10.dp))
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text(r.item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(r.item.artist, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                s.topArtist?.let { Text("Artist of the year: ${it.item.name}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    ?: Spacer(Modifier.weight(1f))
                BobbeeMark(Modifier.size(22.dp))
                Text(" Bobbee", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
