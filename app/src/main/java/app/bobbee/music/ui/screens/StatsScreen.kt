@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.bobbee.music.ui.screens

import app.bobbee.music.ui.components.readableWidth

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bobbee.music.data.StatsRange
import app.bobbee.music.data.StatsSummary
import app.bobbee.music.data.StatsWindow
import app.bobbee.music.ui.LocalActions
import app.bobbee.music.ui.components.Artwork
import app.bobbee.music.ui.components.BigTitle
import app.bobbee.music.ui.components.ConnectedChoice
import app.bobbee.music.ui.components.EmptyState
import app.bobbee.music.ui.components.PolygonShape
import app.bobbee.music.ui.components.SectionTitle
import app.bobbee.music.ui.components.TopBar
import app.bobbee.music.ui.components.TrackRow
import app.bobbee.music.ui.components.shapeFor
import app.bobbee.music.ui.theme.LocalAppGraph
import app.bobbee.music.ui.theme.LocalPop
import app.bobbee.music.ui.theme.accentGradient
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import app.bobbee.music.ui.components.miniPadding

/**
 * Minutes of music as people say them: "52 min", "4 h 12 min", or just hours once they're in the hundreds.
 * They're the lengths of the songs that counted as listens (see [app.bobbee.music.data.Stats]), so screens say
 * "minutes of music", not "time listened".
 */
fun formatMinutes(minutes: Long): String = when {
    minutes < 60 -> "$minutes min"
    minutes < 100 * 60 -> "${minutes / 60} h ${minutes % 60} min"
    else -> "%,d hours".format(minutes / 60)
}

/** "Your listening": totals, charts and favourites for the last week, month, year or all time. */
@Composable
fun StatsScreen() {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    var range by rememberSaveable { mutableStateOf(StatsRange.Month) }
    val window = remember(range) { StatsWindow.Last(range) }
    val summary by remember(window) { graph.stats.summary(window) }.collectAsStateWithLifecycle(null)
    val days by remember(window) { graph.stats.minutesByDay(window) }.collectAsStateWithLifecycle(emptyList())
    val hours by remember(window) { graph.stats.minutesByHour(window) }.collectAsStateWithLifecycle(LongArray(24))
    val songs by remember(window) { graph.stats.topSongs(window, 20) }.collectAsStateWithLifecycle(emptyList())
    val artists by remember(window) { graph.stats.topArtists(window, 12) }.collectAsStateWithLifecycle(emptyList())
    val albums by remember(window) { graph.stats.topAlbums(window, 12) }.collectAsStateWithLifecycle(emptyList())
    val genres by remember(window) { graph.stats.topGenres(window, 6) }.collectAsStateWithLifecycle(emptyList())
    val fresh by remember(window) { graph.stats.newDiscoveries(window, 12) }.collectAsStateWithLifecycle(emptyList())
    val years by remember { graph.stats.yearsWithListens() }.collectAsStateWithLifecycle(emptyList())
    var allSongs by remember(range) { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding().readableWidth(),
        contentPadding = miniPadding(bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item { TopBar("", onBack = actions::back) }
        item { BigTitle("Your listening") }
        item {
            ConnectedChoice(
                StatsRange.entries.toList(), range, { it.label }, { range = it },
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
        }
        val s = summary
        if (s != null && s.plays == 0) {
            item {
                EmptyState(
                    "Nothing here yet",
                    if (range == StatsRange.All) "Play some music and your listening shows up here." else "Nothing was played in this time. Try a longer one.",
                )
            }
            return@LazyColumn
        }
        item { Hero(s) }
        item { Facts(s) }
        if (days.isNotEmpty()) item {
            ChartCard(if (range == StatsRange.Week) "Day by day" else if (range == StatsRange.Month) "Day by day" else "Month by month") {
                ListeningBars(days, range, Modifier.fillMaxWidth().height(148.dp))
            }
        }
        if (hours.any { it > 0 }) item {
            ChartCard("When you listen") { HourClock(hours, Modifier.fillMaxWidth()) }
        }
        if (songs.isNotEmpty()) {
            item { SectionTitle("Top songs", Modifier.padding(horizontal = 16.dp)) }
            val shown = if (allSongs) songs else songs.take(5)
            itemsIndexed(shown, key = { _, r -> "song-" + r.item.path }) { i, r ->
                TrackRow(
                    track = r.item,
                    modifier = Modifier.padding(horizontal = 8.dp).animateItem(),
                    plays = r.plays,
                    onMore = { actions.showTrack(r.item) },
                ) { graph.player.playTracks(shown.map { it.item }, i) }
            }
            if (songs.size > 5) item {
                TextButton(onClick = { allSongs = !allSongs }, modifier = Modifier.padding(horizontal = 12.dp)) {
                    Text(if (allSongs) "Show fewer" else "Show top ${songs.size}")
                }
            }
        }
        if (artists.isNotEmpty()) item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionTitle("Top artists", Modifier.padding(horizontal = 16.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    itemsIndexed(artists, key = { _, a -> a.item.name }) { i, a ->
                        Column(
                            Modifier.width(104.dp).clip(MaterialTheme.shapes.large).clickable { actions.artist(a.item.name) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box {
                                Artwork(a.item.art, Modifier.size(104.dp), shapeFor(a.item.name))
                                RankBadge(i + 1, Modifier.align(Alignment.BottomStart))
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(a.item.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                            Text("${a.plays} plays", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
                        }
                    }
                }
            }
        }
        if (albums.isNotEmpty()) item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionTitle("Top albums", Modifier.padding(horizontal = 16.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(albums, key = { _, a -> a.item.albumId }) { i, a ->
                        Column(Modifier.width(132.dp).clip(MaterialTheme.shapes.large).clickable { actions.album(a.item.albumId) }) {
                            Box {
                                Artwork(a.item.art, Modifier.size(132.dp), app.bobbee.music.ui.theme.corners(20.dp))
                                RankBadge(i + 1, Modifier.align(Alignment.BottomStart).padding(6.dp))
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(a.item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 4.dp))
                            Text("${a.item.artist} · ${a.plays} plays", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 6.dp))
                        }
                    }
                }
            }
        }
        if (genres.isNotEmpty()) item {
            ChartCard("Top genres") {
                val most = genres.maxOf { it.minutes }.coerceAtLeast(1)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    genres.forEach { g -> GenreBar(g.item, g.minutes, g.minutes.toFloat() / most) }
                }
            }
        }
        if (fresh.isNotEmpty()) item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionTitle("New to you", Modifier.padding(horizontal = 16.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(fresh, key = { it.path }) { t ->
                        Column(Modifier.width(112.dp).clip(MaterialTheme.shapes.large).clickable { graph.player.playTracks(fresh, fresh.indexOf(t)) }) {
                            Artwork(t, Modifier.size(112.dp), PolygonShape(MaterialShapes.Cookie9Sided))
                            Spacer(Modifier.height(6.dp))
                            Text(t.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 4.dp))
                            Text(t.artist, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 6.dp))
                        }
                    }
                }
            }
        }
        if (years.isNotEmpty()) {
            item { SectionTitle("Recaps", Modifier.padding(horizontal = 16.dp)) }
            items(years, key = { "recap-$it" }) { y -> RecapBanner(y) { actions.go("recap/$y") } }
        }
    }
}

/** The big number: minutes of music, with plays, songs and artists underneath. */
@Composable
private fun Hero(s: StatsSummary?) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
        Text(s?.let { formatMinutes(it.minutes) } ?: " ", style = MaterialTheme.typography.displayMedium, color = cs.primary)
        Text("of music", style = MaterialTheme.typography.titleMedium, color = cs.onSurfaceVariant)
        if (s != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                "%,d plays · %,d songs · %,d artists".format(s.plays, s.songs, s.artists),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

/** Three small tiles: new songs, the longest streak and the busiest day. */
@Composable
private fun Facts(s: StatsSummary?) {
    if (s == null) return
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FactTile("${s.newSongs}", if (s.newSongs == 1) "new song" else "new songs", Modifier.weight(1f).fillMaxHeight())
        FactTile("${s.longestStreakDays}", if (s.longestStreakDays == 1) "day in a row" else "days in a row", Modifier.weight(1f).fillMaxHeight())
        FactTile(
            s.busiestDay?.let { "${it.dayOfMonth} ${it.month.getDisplayName(TextStyle.SHORT, Locale.getDefault())}" } ?: "–",
            "busiest day", Modifier.weight(1f).fillMaxHeight(),
        )
    }
}

@Composable
private fun FactTile(value: String, label: String, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    Surface(color = cs.surfaceContainer, shape = app.bobbee.music.ui.theme.corners(22.dp), modifier = modifier) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(value, style = MaterialTheme.typography.headlineSmall, maxLines = 1)
            Text(label, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun ChartCard(title: String, content: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(color = cs.surfaceContainer, shape = app.bobbee.music.ui.theme.corners(28.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

/** A small rank number on an accent disc, for the top artists and albums. */
@Composable
private fun RankBadge(rank: Int, modifier: Modifier = Modifier) {
    val pop = LocalPop.current
    Box(modifier.size(28.dp).clip(CircleShape).accentGradient(pop.container, CircleShape), contentAlignment = Alignment.Center) {
        Text("$rank", style = MaterialTheme.typography.labelLarge, color = pop.content)
    }
}

@Composable
private fun GenreBar(name: String, minutes: Long, fraction: Float) {
    val cs = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row {
            Text(name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(formatMinutes(minutes), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
        }
        Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(cs.surfaceContainerHighest)) {
            Box(Modifier.fillMaxWidth(fraction.coerceIn(0.02f, 1f)).height(8.dp).clip(CircleShape).background(cs.primary))
        }
    }
}

/**
 * A listening chart as rounded bars. A week shows each day with its initial; a month each day; longer windows are
 * summed into months (and into years past three years). The tallest bar is lit in the accent, today's is outlined.
 */
@Composable
fun ListeningBars(days: List<Pair<LocalDate, Long>>, range: StatsRange, modifier: Modifier = Modifier, labels: Boolean = true) {
    val cs = MaterialTheme.colorScheme
    val pop = LocalPop.current
    val buckets = remember(days, range) { bucket(days, range) }
    if (buckets.isEmpty()) return
    val most = buckets.maxOf { it.minutes }.coerceAtLeast(1)
    val peak = buckets.indexOfFirst { it.minutes == most }
    val dim = cs.primary.copy(alpha = 0.35f)
    val track = cs.onSurface.copy(alpha = 0.06f)
    val textStyle = MaterialTheme.typography.labelSmall
    val label = cs.onSurfaceVariant
    Column(modifier.semantics { contentDescription = "Listening chart, highest ${formatMinutes(most)}" }) {
        Canvas(Modifier.fillMaxWidth().weight(1f)) {
            val n = buckets.size
            val gap = if (n > 20) 2.dp.toPx() else 6.dp.toPx()
            val w = ((size.width - gap * (n - 1)) / n).coerceAtLeast(1f)
            val r = CornerRadius(w / 2f, w / 2f)
            buckets.forEachIndexed { i, b ->
                val x = i * (w + gap)
                drawRoundRect(track, Offset(x, 0f), Size(w, size.height), r)
                val h = (b.minutes.toFloat() / most * size.height).coerceAtLeast(if (b.minutes > 0) w else 0f)
                if (h > 0f) drawRoundRect(if (i == peak) pop.container else dim, Offset(x, size.height - h), Size(w, h), r)
            }
        }
        if (labels) {
            Spacer(Modifier.height(6.dp))
            // Each label is centred under its bar and may be wider than it, so "25" isn't squeezed to "2".
            val every = if (buckets.size <= 12) 1 else 7
            androidx.compose.ui.layout.Layout(
                content = {
                    buckets.forEachIndexed { i, b ->
                        if (i % every == 0) Text(b.label, style = textStyle, color = label, maxLines = 1)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { measurables, constraints ->
                val loose = constraints.copy(minWidth = 0, minHeight = 0)
                val placeables = measurables.map { it.measure(loose) }
                val n = buckets.size
                val slot = constraints.maxWidth.toFloat() / n
                val height = placeables.maxOfOrNull { it.height } ?: 0
                layout(constraints.maxWidth, height) {
                    placeables.forEachIndexed { k, p ->
                        val i = k * every
                        val x = (slot * i + slot / 2f - p.width / 2f).toInt().coerceIn(0, constraints.maxWidth - p.width)
                        p.place(x, 0)
                    }
                }
            }
        }
    }
}

/** Some places' shortest day and month names are abbreviations ("Su.", "Th."), too wide under a bar: their first letter does. */
private fun oneLetter(narrow: String): String = if (narrow.endsWith('.')) narrow.take(1) else narrow

private class Bucket(val label: String, val minutes: Long)

private fun bucket(days: List<Pair<LocalDate, Long>>, range: StatsRange): List<Bucket> {
    if (days.isEmpty()) return emptyList()
    val loc = Locale.getDefault()
    return when (range) {
        StatsRange.Week -> days.map { (d, m) -> Bucket(oneLetter(d.dayOfWeek.getDisplayName(TextStyle.NARROW, loc)), m) }
        StatsRange.Month -> days.map { (d, m) -> Bucket(d.dayOfMonth.toString(), m) }
        else -> {
            val months = days.groupBy { YearMonth.from(it.first) }.map { (ym, l) -> ym to l.sumOf { it.second } }
            if (months.size <= 36) months.map { (ym, m) -> Bucket(oneLetter(ym.month.getDisplayName(TextStyle.NARROW, loc)), m) }
            else months.groupBy { it.first.year }.map { (y, l) -> Bucket("'" + (y % 100).toString().padStart(2, '0'), l.sumOf { it.second }) }
        }
    }
}

/**
 * When you listen, as a 24-hour dial: midnight at the top, a petal for each hour, as long as that hour's share of
 * your listening. The busiest hour is lit in the accent and named in the middle.
 */
@Composable
fun HourClock(minutes: LongArray, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val pop = LocalPop.current
    val most = minutes.maxOrNull()?.coerceAtLeast(1) ?: 1
    val peak = minutes.indices.maxByOrNull { minutes[it] } ?: 0
    val peakText = hourName(peak)
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(240.dp).semantics { contentDescription = "Most listening around $peakText" }) {
            val c = Offset(size.width / 2f, size.height / 2f)
            val inner = size.minDimension * 0.24f
            val outer = size.minDimension * 0.48f
            val stroke = size.minDimension * 0.045f
            drawCircle(cs.surfaceContainerHighest, radius = inner - stroke)
            for (h in 0 until 24) {
                val a = Math.toRadians(h * 15.0 - 90.0)
                val dir = Offset(kotlin.math.cos(a).toFloat(), kotlin.math.sin(a).toFloat())
                val len = (outer - inner) * (0.06f + 0.94f * minutes[h] / most.toFloat())
                val from = c + dir * inner
                drawLine(cs.onSurface.copy(alpha = 0.06f), from, c + dir * outer, stroke, StrokeCap.Round)
                val color = if (h == peak) pop.container else cs.primary.copy(alpha = 0.3f + 0.55f * minutes[h] / most.toFloat())
                drawLine(color, from, from + dir * len, stroke, StrokeCap.Round)
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(peakText, style = MaterialTheme.typography.titleLarge, color = cs.onSurface)
            Text("most", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
        }
        // The quarter hours, outside the dial.
        Box(Modifier.size(272.dp)) {
            Text("12 am", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, modifier = Modifier.align(Alignment.TopCenter))
            Text("6 am", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterEnd))
            Text("12 pm", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, modifier = Modifier.align(Alignment.BottomCenter))
            Text("6 pm", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterStart))
        }
    }
}

private fun hourName(h: Int): String = when (h) {
    0 -> "Midnight"
    12 -> "Noon"
    in 1..11 -> "$h am"
    else -> "${h - 12} pm"
}

/** A banner leading into a year's Recap: the year big, on the accent. */
@Composable
private fun RecapBanner(year: Int, onOpen: () -> Unit) {
    val pop = LocalPop.current
    val shape = app.bobbee.music.ui.theme.corners(28.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(shape)
            .accentGradient(pop.container, shape)
            .clickable(onClickLabel = "Open your $year recap", onClick = onOpen)
            .padding(horizontal = 20.dp, vertical = 18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("$year", style = MaterialTheme.typography.displaySmall, color = pop.content)
                Text(if (year == LocalDate.now().year) "Your year in music, so far" else "Your year in music", style = MaterialTheme.typography.titleMedium, color = pop.content.copy(alpha = 0.85f))
            }
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = pop.content)
        }
    }
}

/**
 * Home's "Your week": minutes of music over the last seven days, a bar for each day, and the week's top artist.
 * It hides itself until there's been listening this week. Tapping it opens Your listening.
 */
@Composable
fun YourWeekCard(modifier: Modifier = Modifier) {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val cs = MaterialTheme.colorScheme
    val window = remember { StatsWindow.Last(StatsRange.Week) }
    val summary by remember { graph.stats.summary(window) }.collectAsStateWithLifecycle(null)
    val days by remember { graph.stats.minutesByDay(window) }.collectAsStateWithLifecycle(emptyList())
    val s = summary ?: return
    if (s.plays == 0) return
    Surface(
        onClick = { actions.go("stats") },
        color = cs.surfaceContainer,
        shape = app.bobbee.music.ui.theme.corners(28.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Your week", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                Text(formatMinutes(s.minutes), style = MaterialTheme.typography.headlineMedium, color = cs.primary)
                Text("of music", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                s.topArtist?.let { a ->
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Artwork(a.item.art, Modifier.size(28.dp), shapeFor(a.item.name))
                        Text(
                            "Mostly ${a.item.name}",
                            style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            ListeningBars(days, StatsRange.Week, Modifier.width(128.dp).height(96.dp))
        }
    }
}
