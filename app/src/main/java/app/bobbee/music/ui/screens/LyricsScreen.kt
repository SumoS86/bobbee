@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package app.bobbee.music.ui.screens

import kotlinx.coroutines.flow.collectLatest
import androidx.compose.runtime.snapshotFlow
import app.bobbee.music.ui.components.AccentButton

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.drawText
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bobbee.music.data.TagWriter
import app.bobbee.music.data.Track
import app.bobbee.music.data.formatDuration
import app.bobbee.music.lyrics.CLOCK_HELD_LOOK_MS
import app.bobbee.music.lyrics.LyricLine
import app.bobbee.music.lyrics.Lyrics
import app.bobbee.music.lyrics.LyricsClock
import app.bobbee.music.lyrics.LyricsRecord
import app.bobbee.music.lyrics.LyricsRepository
import app.bobbee.music.lyrics.Lrc
import app.bobbee.music.lyrics.rawText
import app.bobbee.music.playback.PlaybackNow
import app.bobbee.music.ui.LocalActions
import app.bobbee.music.ui.components.Artwork
import app.bobbee.music.ui.components.damageClip
import app.bobbee.music.ui.components.RoundedField
import app.bobbee.music.ui.components.WavySeekbar
import app.bobbee.music.ui.theme.LocalAppGraph
import app.bobbee.music.ui.theme.velvet
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
fun LyricsScreen() {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val hub = graph.player
    val repo = graph.lyrics
    val scope = rememberCoroutineScope()
    val state by hub.state.collectAsStateWithLifecycle()
    // Followed as state: only the lyrics' own highlighting and the seekbar read it, not this whole screen.
    val position = hub.position.collectAsStateWithLifecycle()
    val lyricsState by hub.lyrics.collectAsStateWithLifecycle()
    val meta by graph.history.meta.collectAsStateWithLifecycle()
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    val track = state.current
    val userOffset = track?.let { meta[it.path]?.lyricsOffsetMs } ?: 0L
    val clock = rememberLyricsClock(position, hub::playbackNow, state.isPlaying, userOffset + ((lyricsState.lyrics as? Lyrics.Synced)?.fileOffsetMs ?: 0L))
    val lyr = lyricsState.lyrics

    var menu by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var confirmEmbed by remember { mutableStateOf(false) }
    val canWrite = TagWriter.hasFileAccess(androidx.compose.ui.platform.LocalContext.current)
    val hasText = lyr != null && lyr !is Lyrics.Instrumental
    val saved = lyr?.source?.let { it == repo.provider.name || it.startsWith("Chosen from") || it == LyricsRepository.SOURCE_OWN } == true

    // Nothing found for this song: look once more, with the wider lookup, as soon as the page shows it (once per song).
    val nothingFound = track != null && lyr == null && !lyricsState.loading && settings.lyricsOnline
    LaunchedEffect(nothingFound, track?.path) { if (nothingFound) hub.lookUpLyricsAgain() }

    // The app's scope: leaving the page mustn't stop a save halfway, or lose what came of it.
    fun embedNow(t: Track, text: String) = graph.scope.launch {
        repo.embed(t, text, keepFileDate = true)
            .onSuccess { actions.snack("Saved into the song's tags") }
            .onFailure { actions.snack(app.bobbee.music.data.TagMessages.lyrics(it)) }
    }

    // Focus: only the words, with the bars above and below tucked away. Back, or a tap away from the words, leaves it.
    var focus by remember { mutableStateOf(false) }
    if (focus) androidx.activity.compose.BackHandler { focus = false }
    var sizeMenu by remember { mutableStateOf(false) }
    var timing by remember { mutableStateOf(false) }
    val lineStyle = MaterialTheme.typography.headlineSmall.let { base ->
        val size = settings.lyricsSize.sp
        base.copy(fontSize = size.sp, lineHeight = (size * 1.28f).sp)
    }

    Box(Modifier.fillMaxSize()) {
    LyricsBackdrop(settings.lyricsBackground, track)
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        androidx.compose.animation.AnimatedVisibility(
            visible = !focus,
            enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut(),
        ) {
        Column {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = actions::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = cs.onPrimaryContainer) }
            Column(Modifier.weight(1f)) {
                Text(track?.title ?: "Lyrics", style = MaterialTheme.typography.titleMedium, color = cs.onPrimaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val by = (lyr as? Lyrics.Synced)?.by?.let { " · by $it" }.orEmpty()
                Text((lyr?.source ?: "Lyrics") + by, style = MaterialTheme.typography.labelMedium, color = cs.onPrimaryContainer.copy(alpha = 0.75f), maxLines = 1)
            }
            if (lyr != null && lyr !is Lyrics.Instrumental) {
                Box {
                    IconButton(onClick = { sizeMenu = true }) {
                        Icon(Icons.Rounded.FormatSize, contentDescription = "Text size", tint = cs.onPrimaryContainer)
                    }
                    DropdownMenu(expanded = sizeMenu, onDismissRequest = { sizeMenu = false }) {
                        app.bobbee.music.data.LyricsSize.entries.forEach { size ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        "Aa  " + when (size) {
                                            app.bobbee.music.data.LyricsSize.Small -> "Small"
                                            app.bobbee.music.data.LyricsSize.Medium -> "Medium"
                                            app.bobbee.music.data.LyricsSize.Large -> "Large"
                                            app.bobbee.music.data.LyricsSize.Huge -> "Extra large"
                                        },
                                        fontWeight = if (size == settings.lyricsSize) FontWeight(760) else FontWeight(400),
                                        color = if (size == settings.lyricsSize) cs.primary else cs.onSurface,
                                    )
                                },
                                onClick = {
                                    sizeMenu = false
                                    graph.settings.update { it.copy(lyricsSize = size) }
                                },
                            )
                        }
                    }
                }
                IconButton(onClick = { focus = true }) {
                    Icon(Icons.Rounded.Fullscreen, contentDescription = "Only the words", tint = cs.onPrimaryContainer)
                }
            }
            if (track != null) {
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = "Lyrics options", tint = cs.onPrimaryContainer) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (lyr is Lyrics.Synced) {
                            // The same switch as Settings › Lyrics › Dynamic lyrics; the menu stays open to show it changed.
                            DropdownMenuItem(
                                text = { Text("Dynamic lyrics") },
                                onClick = { graph.settings.update { it.copy(lyricsDynamic = !it.lyricsDynamic) } },
                                trailingIcon = { androidx.compose.material3.Checkbox(checked = settings.lyricsDynamic, onCheckedChange = null) },
                                modifier = Modifier.semantics {
                                    role = androidx.compose.ui.semantics.Role.Checkbox
                                    toggleableState = androidx.compose.ui.state.ToggleableState(settings.lyricsDynamic)
                                },
                            )
                            DropdownMenuItem(text = { Text("Adjust timing") }, onClick = { menu = false; timing = true })
                        }
                        // The way out of a wrong automatic pick; whatever is chosen there stays.
                        DropdownMenuItem(text = { Text(if (lyr != null) "Wrong lyrics? Search" else "Search lyrics") }, onClick = { menu = false; searching = true })
                        DropdownMenuItem(text = { Text(if (hasText) "Edit lyrics" else "Paste lyrics") }, onClick = { menu = false; editing = true })
                        if (canWrite && hasText) {
                            DropdownMenuItem(text = { Text("Save as a file next to the song") }, onClick = {
                                menu = false
                                graph.scope.launch {
                                    repo.saveFile(track, lyr.rawText())
                                        .onSuccess { actions.snack("Saved as ${it.name}") }
                                        .onFailure { actions.snack("Couldn't save the file") }
                                }
                            })
                            if (lyr?.source != "Embedded in file") {
                                DropdownMenuItem(text = { Text("Save into the song's tags") }, onClick = {
                                    menu = false
                                    scope.launch { if (repo.hasEmbedded(track)) confirmEmbed = true else embedNow(track, lyr.rawText()) }
                                })
                            }
                        }
                        if (saved) {
                            DropdownMenuItem(text = { Text("Forget these lyrics") }, onClick = {
                                menu = false
                                scope.launch {
                                    repo.forget(track.path)
                                    hub.reloadLyrics()
                                }
                            })
                        }
                    }
                }
            }
        }

        // Nudging the timing: shown from the ⋮ menu, under the bar, until Done.
        androidx.compose.animation.AnimatedVisibility(visible = timing && track != null && lyr is Lyrics.Synced) {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Timing", style = MaterialTheme.typography.titleSmall, color = cs.onPrimaryContainer, modifier = Modifier.weight(1f))
                if (track != null) OffsetStepper(userOffset) { graph.history.setLyricsOffset(track.path, it) }
                TextButton(onClick = { timing = false }) { Text("Done", color = cs.onPrimaryContainer) }
            }
        }
        }
        }

        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .then(
                    if (focus) Modifier.pointerInput(Unit) { detectTapGestures { focus = false } } else Modifier,
                ),
        ) {
            when (lyr) {
                is Lyrics.Synced -> SyncedLyrics(
                    lyr,
                    lineStyle,
                    dynamic = settings.lyricsDynamic,
                    clock = clock,
                    onSeek = { t -> hub.seekTo((t - userOffset - lyr.fileOffsetMs).coerceAtLeast(0)) },
                )
                is Lyrics.Plain -> Text(
                    lyr.text,
                    style = lineStyle,
                    color = cs.onPrimaryContainer,
                    modifier = Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
                )
                is Lyrics.Instrumental -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.MusicNote, null, Modifier.size(56.dp), tint = cs.onPrimaryContainer)
                    Spacer(Modifier.size(8.dp))
                    Text("Instrumental", style = MaterialTheme.typography.headlineSmall, color = cs.onPrimaryContainer)
                }
                null -> if (lyricsState.loading) {
                    LoadingIndicator(Modifier.align(Alignment.Center).size(72.dp), color = cs.onPrimaryContainer)
                } else {
                    Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("No lyrics found", style = MaterialTheme.typography.titleLarge, color = cs.onPrimaryContainer)
                        Text(
                            if (canWrite) "Paste your own, or put a .lrc file with the same name next to the song." else "You can paste your own.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onPrimaryContainer.copy(alpha = 0.8f),
                            textAlign = TextAlign.Center,
                        )
                        if (track != null) AccentButton(onClick = { editing = true }) { Text("Paste") }
                        if (!settings.lyricsOnline) {
                            TextButton(onClick = { actions.settings(app.bobbee.music.data.SettingsPage.Lyrics, "lyrics-online") }) {
                                Text("Look up lyrics automatically", color = cs.onPrimaryContainer)
                            }
                        }
                    }
                }
            }
        }

        androidx.compose.animation.AnimatedVisibility(
            visible = track != null && !focus,
            enter = androidx.compose.animation.expandVertically(expandFrom = Alignment.Top) + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.shrinkVertically(shrinkTowards = Alignment.Top) + androidx.compose.animation.fadeOut(),
        ) {
        if (track != null) {
            Surface(color = cs.surfaceContainerLowest, shape = app.bobbee.music.ui.theme.corners(28.dp), modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Artwork(track, Modifier.size(44.dp), app.bobbee.music.ui.theme.corners(14.dp))
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(track.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(track.artist, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        // The same play button as the player's, in the song's accent.
                        val pop = app.bobbee.music.ui.theme.LocalPop.current
                        app.bobbee.music.ui.components.PlayButton(
                            playing = state.playWhenReady, color = pop.container, content = pop.content,
                            size = 48.dp, iconSize = 24.dp, onClick = hub::togglePlay,
                        )
                    }
                    LyricsSeekbar(position, state.durationMs, state.playWhenReady, hub::seekTo)
                }
            }
        }
        }
    }
    }

    if (searching && track != null) {
        LyricsSearchSheet(track, onDismiss = { searching = false }) { record ->
            scope.launch {
                repo.choose(track.path, record)
                hub.reloadLyrics()
            }
        }
    }
    if (editing && track != null) {
        LyricsEditDialog(initial = if (hasText) lyr.rawText() else "", onDismiss = { editing = false }) { text ->
            scope.launch {
                repo.saveOwn(track.path, text)
                hub.reloadLyrics()
            }
        }
    }
    if (confirmEmbed && track != null && lyr != null) {
        AlertDialog(
            onDismissRequest = { confirmEmbed = false },
            title = { Text("Replace the lyrics in this file?") },
            text = { Text("The song already has lyrics in its tags. Saving replaces them with these.") },
            confirmButton = { TextButton(onClick = { confirmEmbed = false; embedNow(track, lyr.rawText()) }) { Text("Replace") } },
            dismissButton = { TextButton(onClick = { confirmEmbed = false }) { Text("Cancel") } },
        )
    }
}

/**
 * Where the lyrics are (see [LyricsClock]). The player's reports (four a second, and at once on a seek or a new song)
 * are the cue to check it against where playback is right now ([now]: a report has already aged a little on its way
 * here). A new clock is made only when it's found off by more than a little, or on a seek, a pause, or the timing
 * nudged, so things waiting on it aren't restarted four times a second for nothing.
 */
@Composable
private fun rememberLyricsClock(position: State<Long>, now: () -> PlaybackNow, playing: Boolean, offset: Long): State<LyricsClock> {
    val playback by androidx.compose.runtime.rememberUpdatedState(now)
    val clock = remember {
        val p = now()
        mutableStateOf(LyricsClock.opened(p.positionMs + offset, android.os.SystemClock.uptimeMillis(), p.playing, p.speed, offset, p.moving))
    }
    // The player's count of seeks when last looked at: when it's changed, there's been a seek since.
    val seeks = remember { intArrayOf(now().seeks) }
    fun follow() {
        val p = playback()
        val seek = p.seeks != seeks[0]
        seeks[0] = p.seeks
        clock.value.follow(p.positionMs + offset, android.os.SystemClock.uptimeMillis(), p.playing, p.speed, offset, p.moving, seek)?.let { clock.value = it }
    }
    // [playing] is only a cue to look again at once: the player itself says whether it's playing, and at what speed.
    LaunchedEffect(position, playing, offset) {
        snapshotFlow { position.value }.collectLatest {
            follow()
            // Held (the player stalled, or the song is starting): look often, to go on as soon as it does. So too for a
            // moment after it starts, while the player may still find the start a little earlier (the song a little further on).
            while (clock.value.held || clock.value.followingStart(android.os.SystemClock.uptimeMillis())) {
                kotlinx.coroutines.delay(CLOCK_HELD_LOOK_MS)
                follow()
            }
        }
    }
    return clock
}

/**
 * A value worked out from where the lyrics are, kept up to date without checking every frame: after each change it
 * waits until [nextAt] says it changes again (a line starting, the fill's edge moving a step), then takes the new value
 * on the next frame. [nextAt] gets the time and the value then, and gives a later time, or null when it won't change.
 */
@Composable
private fun <T> rememberTimed(clock: State<LyricsClock>, key1: Any?, key2: Any?, value: (Long) -> T, nextAt: (Long, T) -> Long?): State<T> {
    val valueNow by androidx.compose.runtime.rememberUpdatedState(value)
    val next by androidx.compose.runtime.rememberUpdatedState(nextAt)
    val out = remember(key1, key2) {
        mutableStateOf(androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { value(clock.value.now()) })
    }
    LaunchedEffect(key1, key2) {
        snapshotFlow { clock.value }.collectLatest { c ->
            while (true) {
                val p = c.now()
                val v = valueNow(p)
                out.value = v
                if (!c.moving) break
                val at = next(p, v) ?: break
                if (at > p) kotlinx.coroutines.delay(c.waitFor(at))
                withFrameMillis { }
            }
        }
    }
    return out
}

/** The seekbar under the lyrics. It reads the position only while drawing, so the screen around it doesn't recompose for it. */
@Composable
private fun LyricsSeekbar(position: State<Long>, durationMs: Long, playing: Boolean, onSeek: (Long) -> Unit) {
    WavySeekbar(position, durationMs, playing, onSeek)
}

@Composable
private fun OffsetStepper(offsetMs: Long, onChange: (Long) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = cs.surfaceContainerLowest, contentColor = cs.onSurface)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        FilledTonalIconButton(onClick = { onChange(offsetMs - 250) }, colors = colors, shape = RoundedCornerShape(20.dp, 6.dp, 6.dp, 20.dp)) {
            Icon(Icons.Rounded.Remove, contentDescription = "Lyrics later by a quarter second")
        }
        Box(
            Modifier
                .background(cs.surfaceContainerLowest, RoundedCornerShape(6.dp))
                .clickable(onClickLabel = "Reset offset") { onChange(0) }
                .padding(horizontal = 10.dp, vertical = 10.dp)
                .semantics { stateDescription = "Lyrics offset $offsetMs milliseconds" },
        ) {
            Text((if (offsetMs > 0) "+" else if (offsetMs < 0) "−" else "") + "%.2fs".format(abs(offsetMs) / 1000f), style = MaterialTheme.typography.labelLarge)
        }
        FilledTonalIconButton(onClick = { onChange(offsetMs + 250) }, colors = colors, shape = RoundedCornerShape(6.dp, 20.dp, 20.dp, 6.dp)) {
            Icon(Icons.Rounded.Add, contentDescription = "Lyrics earlier by a quarter second")
        }
    }
}


@Composable
private fun SyncedLyrics(lyrics: Lyrics.Synced, style: androidx.compose.ui.text.TextStyle, dynamic: Boolean, clock: State<LyricsClock>, onSeek: (Long) -> Unit) {
    val cs = MaterialTheme.colorScheme
    // The line being sung, changing as the next one starts.
    val active by rememberTimed(clock, lyrics, null, value = { lyrics.indexAt(it) }, nextAt = { _, i -> lyrics.lines.getOrNull(i + 1)?.timeMs })
    // A long intro before the first line gets its own dots.
    val intro = app.bobbee.music.lyrics.LyricBreaks.intro(lyrics.lines)
    // How fast each line is sung, for the fill of lines without word times.
    val paces = remember(lyrics.lines) { app.bobbee.music.lyrics.SungPace.along(lyrics.lines) }
    // The list's rows: each line, then the dots of a long break after it, if there is one (worked out once, so no row
    // is ever added while the song plays). A line i is row value i; the break after it, -1 - i.
    val breaks = remember(lyrics.lines, paces) { app.bobbee.music.lyrics.LyricBreaks.of(lyrics.lines, paces) }
    val rows = remember(breaks) { app.bobbee.music.lyrics.LyricBreaks.rows(breaks) }
    // Which row each line is in.
    val rowOf = remember(rows) { IntArray(lyrics.lines.size).also { at -> rows.forEachIndexed { r, v -> if (v >= 0) at[v] = r } } }
    val list = rememberLazyListState()
    var lastUserScroll by remember { mutableLongStateOf(0L) }
    val userScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) lastUserScroll = System.currentTimeMillis()
                return Offset.Zero
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val third = with(LocalDensity.current) { (maxHeight / 3).roundToPx() }
        LaunchedEffect(active) {
            if (System.currentTimeMillis() - lastUserScroll > 3000) {
                val item = if (active < 0) 0 else rowOf[active] + if (intro) 1 else 0
                list.animateScrollToItem(item, -third)
            }
        }
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize().nestedScroll(userScroll),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 24.dp, bottom = maxHeight / 2),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (intro) {
                item(key = "intro") { InterludeDots(0L, lyrics.lines.first().timeMs, active < 0, clock) }
            }
            items(rows.size, key = { r -> rows[r].let { v -> if (v >= 0) "$v:${lyrics.lines[v].timeMs}" else "break:${-1 - v}" } }) { r ->
                val v = rows[r]
                if (v < 0) {
                    // A long break after a sung line: dots from a while after the singing ends until the next line.
                    val i = -1 - v
                    InterludeDots(breaks[i], lyrics.lines[i + 1].timeMs, i == active, clock)
                    return@items
                }
                val i = v
                val line = lyrics.lines[i]
                val next = lyrics.lines.getOrNull(i + 1)?.timeMs
                val isActive = i == active
                if (next != null && app.bobbee.music.lyrics.LyricBreaks.marked(lyrics.lines, i)) {
                    InterludeDots(line.timeMs, next, isActive, clock)
                } else {
                    LyricLineText(line, style, next, paces[i], isActive, past = i < active, dynamic = dynamic, clock = clock, onSeek = onSeek)
                }
            }
        }
    }
}

@Composable
private fun LyricLineText(
    line: LyricLine,
    style: androidx.compose.ui.text.TextStyle,
    nextLineMs: Long?,
    pace: app.bobbee.music.lyrics.SungPace,
    isActive: Boolean,
    past: Boolean,
    dynamic: Boolean,
    clock: State<LyricsClock>,
    onSeek: (Long) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val alpha by animateFloatAsState(if (isActive) 1f else if (past) 0.45f else 0.6f, label = "a")
    val scale by animateFloatAsState(if (isActive) 1f else 0.94f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "s")
    // With Dynamic lyrics on, the line being sung fills from start to end as it's sung (see [karaoke]); the others are
    // plain. Off, it lights up whole.
    val sweep = remember(line, nextLineMs, pace, dynamic) { if (dynamic) app.bobbee.music.lyrics.LineSweep.of(line, nextLineMs, pace) else null }
    // The line's latest layout, kept as it's made (during measuring), so the fill paints with it from the very frame the
    // line becomes the one sung: it's read while drawing, which comes after measuring in the same frame.
    val laidOut = remember { LaidOut() }
    // Faded by the alpha of each thing drawn rather than through a layer of its own (an offscreen pass every frame for
    // each faded line), as a plain TextView is: the same look, since a line's letters don't overlap. Scripts whose
    // letters do overlap (joined letters, marks over letters) keep the layer, where it would show.
    val layered = remember(line.text, line.sub) { lettersOverlap(line.text) || line.sub?.let(::lettersOverlap) == true }
    Column(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                this.alpha = alpha
                compositingStrategy = if (layered) androidx.compose.ui.graphics.CompositingStrategy.Auto
                else androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0.5f)
            }
            .clickable(onClickLabel = "Play from this line") { onSeek(line.timeMs) },
    ) {
        Text(
            line.text.ifEmpty { "♪" },
            style = style,
            fontWeight = if (isActive) FontWeight(760) else FontWeight(560),
            color = cs.onPrimaryContainer,
            // Kept for every line, so the line becomes the one sung (or Dynamic lyrics is turned on mid-line) already filled.
            onTextLayout = { laidOut.set(it) },
            modifier = if (isActive && sweep != null) Modifier.karaoke(sweep, laidOut, cs.onPrimaryContainer, clock) else Modifier,
        )
        // A romanisation or translation, smaller and quieter underneath.
        line.sub?.let { sub ->
            Text(
                sub,
                style = style.copy(fontSize = style.fontSize * 0.62f, lineHeight = style.lineHeight * 0.66f),
                fontWeight = FontWeight(500),
                color = cs.onPrimaryContainer.copy(alpha = 0.72f),
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/** How dim the part of the current line still to be sung is. */
private const val UNSUNG_ALPHA = 0.45f

/**
 * A line's latest text layout and the [SungShape] worked out from it. Set while measuring and read while drawing, not
 * snapshot state, so a new layout reaches the fill in the same frame; [version] tells composition that it changed.
 */
private class LaidOut {
    var layout: androidx.compose.ui.text.TextLayoutResult? = null
        private set
    private var shapeFor: androidx.compose.ui.text.TextLayoutResult? = null
    private var kept: SungShape? = null
    val version = androidx.compose.runtime.mutableIntStateOf(0)

    fun set(l: androidx.compose.ui.text.TextLayoutResult) {
        if (l === layout) return
        layout = l
        version.intValue++
    }

    /** The shape for the latest layout, worked out once for each. */
    fun shape(): SungShape? {
        val l = layout ?: return null
        if (shapeFor !== l) {
            kept = SungShape(l)
            shapeFor = l
        }
        return kept
    }
}

/**
 * Whether letters in [text] are drawn over each other: marks set over or under a letter, and scripts whose letters
 * join or stack (Arabic and its relatives, the Indic scripts, Thai and its neighbours, Tibetan, Mongolian). Faded
 * without a layer, the overlaps would show darker.
 */
internal fun lettersOverlap(text: String): Boolean {
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        val type = Character.getType(cp)
        if (type == Character.NON_SPACING_MARK.toInt() || type == Character.COMBINING_SPACING_MARK.toInt() || type == Character.ENCLOSING_MARK.toInt()) return true
        if (Character.UnicodeScript.of(cp) in OVERLAPPING_SCRIPTS) return true
        i += Character.charCount(cp)
    }
    return false
}

private val OVERLAPPING_SCRIPTS: java.util.EnumSet<Character.UnicodeScript> =
    java.util.EnumSet.of(
        Character.UnicodeScript.ARABIC, Character.UnicodeScript.SYRIAC, Character.UnicodeScript.THAANA, Character.UnicodeScript.NKO,
        Character.UnicodeScript.MONGOLIAN, Character.UnicodeScript.DEVANAGARI, Character.UnicodeScript.BENGALI,
        Character.UnicodeScript.GURMUKHI, Character.UnicodeScript.GUJARATI, Character.UnicodeScript.ORIYA, Character.UnicodeScript.TAMIL,
        Character.UnicodeScript.TELUGU, Character.UnicodeScript.KANNADA, Character.UnicodeScript.MALAYALAM, Character.UnicodeScript.SINHALA,
        Character.UnicodeScript.THAI, Character.UnicodeScript.LAO, Character.UnicodeScript.KHMER, Character.UnicodeScript.MYANMAR,
        Character.UnicodeScript.TIBETAN,
    )

/**
 * The karaoke fill on the line being sung: the part sung so far at full strength, the rest at [UNSUNG_ALPHA], with a
 * soft edge between, running along each visual line of a wrapped line in turn. The text is laid out once, and painted
 * with a gradient whose edge follows the singing, with no layer of its own. Only this line redraws, and only when the
 * edge has moved a sixth of its soft width (a step the softness hides), at most about 30 times a second: a slow line
 * redraws less, and a finished line (or one held on a long note) not at all. Between steps nothing wakes.
 */
@Composable
private fun Modifier.karaoke(
    sweep: app.bobbee.music.lyrics.LineSweep,
    laidOut: LaidOut,
    color: Color,
    clock: State<LyricsClock>,
): Modifier {
    val edge = with(LocalDensity.current) { KARAOKE_EDGE.toPx() }
    // A new layout restarts the timing below (the next frame); the drawing itself already uses it.
    val version = laidOut.version.intValue
    val shape = remember(version) { laidOut.shape() }
    // Changes only when the edge moves a step (or to the next visual line), and wakes only then; read while drawing.
    val step = rememberTimed(
        clock, sweep, shape,
        value = { shape?.step(sweep.charsAt(it), edge) ?: 0 },
        nextAt = { t, now ->
            shape?.let { sh -> app.bobbee.music.lyrics.firstChange(t, sweep.endMs) { sh.step(sweep.charsAt(it), edge) != now } }
                ?.coerceAtLeast(t + KARAOKE_MIN_STEP_MS)
        },
    )
    return this.drawWithContent {
        step.value
        val layout = laidOut.layout
        val sh = laidOut.shape()
        if (layout == null || sh == null) {
            drawContent()
            return@drawWithContent
        }
        val c = androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { sweep.charsAt(clock.value.now()) }
        sh.paint(this, layout, color, c, edge)
    }
}


/** The soft edge between what's sung and what isn't. */
private val KARAOKE_EDGE = 14.dp

/** How many steps the fill's edge takes to cross its own soft width (see [karaoke]). */
private const val KARAOKE_STEPS = 6f

/** The fill steps at most about 30 times a second: on a fast line each step is still under a fifth of its soft edge. */
private const val KARAOKE_MIN_STEP_MS = 33L

/**
 * Where a laid-out line's letters, visual lines and runs of one direction are, worked out once per layout, for
 * [karaoke]. The fill follows the order the words are sung in, run by run: in a run written right to left (Hebrew,
 * Arabic) it moves leftwards, in one written left to right it moves rightwards, whichever way the paragraph runs.
 */
private class SungShape(layout: androidx.compose.ui.text.TextLayoutResult) {
    val lines = layout.lineCount
    private val start = IntArray(lines) { layout.getLineStart(it) }
    private val end = IntArray(lines) { layout.getLineEnd(it, visibleEnd = true) }
    private val top = FloatArray(lines) { layout.getLineTop(it) }
    private val length = layout.layoutInput.text.length
    private val left = FloatArray(length)
    private val right = FloatArray(length)
    private val charRtl = BooleanArray(length)

    /** The run each letter is in, or -1 for spaces past a visual line's visible end. */
    private val runOf = IntArray(length) { -1 }

    // Each visual line's runs of one direction, in sung order: letters runStart until runEnd, painted on screen between
    // clipLeft and clipRight. A visual line's runs share their borders, and the outermost reach past the text (infinite
    // here), so no overhanging letter is cut. The runs of visual line l are lineRuns[l] until lineRuns[l + 1].
    private val runStart: IntArray
    private val runEnd: IntArray
    private val runRtl: BooleanArray
    private val clipLeft: FloatArray
    private val clipRight: FloatArray
    private val lineRuns = IntArray(lines + 1)

    init {
        for (k in 0 until length) {
            val box = layout.getBoundingBox(k)
            left[k] = box.left
            right[k] = box.right
            charRtl[k] = layout.getBidiRunDirection(k) == androidx.compose.ui.text.style.ResolvedTextDirection.Rtl
        }
        val starts = ArrayList<Int>()
        val ends = ArrayList<Int>()
        val dirs = ArrayList<Boolean>()
        for (l in 0 until lines) {
            lineRuns[l] = starts.size
            var k = start[l]
            while (k < end[l]) {
                val rtl = charRtl[k]
                var j = k + 1
                while (j < end[l] && charRtl[j] == rtl) j++
                for (i in k until j) runOf[i] = starts.size
                starts += k
                ends += j
                dirs += rtl
                k = j
            }
        }
        lineRuns[lines] = starts.size
        runStart = starts.toIntArray()
        runEnd = ends.toIntArray()
        runRtl = dirs.toBooleanArray()
        val runs = runStart.size
        val minX = FloatArray(runs) { r -> (runStart[r] until runEnd[r]).minOf { left[it] } }
        val maxX = FloatArray(runs) { r -> (runStart[r] until runEnd[r]).maxOf { right[it] } }
        clipLeft = FloatArray(runs)
        clipRight = FloatArray(runs)
        for (l in 0 until lines) {
            val onScreen = (lineRuns[l] until lineRuns[l + 1]).sortedBy { minX[it] }
            onScreen.forEachIndexed { i, r ->
                clipLeft[r] = if (i == 0) Float.NEGATIVE_INFINITY else (maxX[onScreen[i - 1]] + minX[r]) / 2f
                clipRight[r] = if (i == onScreen.lastIndex) Float.POSITIVE_INFINITY else (maxX[r] + minX[onScreen[i + 1]]) / 2f
            }
        }
    }

    /** The visual line the fill's edge is on at [c] characters sung, or [lines] once all are sung. */
    private fun lineAt(c: Float): Int {
        for (l in 0 until lines) if (c < end[l]) return l
        return lines
    }

    /** The letter the edge is in on visual line [l], [c] characters in. */
    private fun letterAt(l: Int, c: Float): Int = c.toInt().coerceIn(start[l], end[l] - 1)

    /**
     * The middle of the soft edge on visual line [l], [c] characters in, moving the way its run is written. It's
     * pushed half an edge back at the run's start and half an edge on at its end, so a run starts all unsung and ends
     * all sung.
     */
    private fun edgeX(l: Int, c: Float, edge: Float): Float {
        val k = letterAt(l, c)
        val f = (c - k).coerceIn(0f, 1f)
        val r = runOf[k]
        val x = if (charRtl[k]) right[k] - f * (right[k] - left[k]) else left[k] + f * (right[k] - left[k])
        val p = ((c - runStart[r]) / (runEnd[r] - runStart[r])).coerceIn(0f, 1f)
        return if (runRtl[r]) x - (p - 0.5f) * edge else x + (p - 0.5f) * edge
    }

    /** Whether visual line [l] has nothing sung yet at [c] characters (or no letters at all). */
    private fun notStarted(l: Int, c: Float) = c <= start[l] || end[l] <= start[l]

    /** A number that changes only when the fill should move: the visual line, the run, and the edge's step along it. */
    fun step(c: Float, edge: Float): Int {
        val l = lineAt(c)
        if (l >= lines) return -1
        if (notStarted(l, c)) return -2 - l
        val q = (edge / KARAOKE_STEPS).coerceAtLeast(1f)
        return (runOf[letterAt(l, c)] shl 16) + ((edgeX(l, c, edge) / q).toInt() and 0xFFFF)
    }

    /**
     * Paints [layout] in [color] with [c] characters sung: the visual lines already sung in full, the one being sung
     * run by run (runs sung already in full, the run being sung with a soft edge, the runs after it dimmed), and the
     * rest dimmed. Each pass is clipped to its band of visual lines, and on the line being sung to its run.
     */
    fun paint(scope: androidx.compose.ui.graphics.drawscope.DrawScope, layout: androidx.compose.ui.text.TextLayoutResult, color: Color, c: Float, edge: Float) = with(scope) {
        val dim = color.copy(alpha = color.alpha * UNSUNG_ALPHA)
        val l = lineAt(c)
        // Bands meet, and reach well past the text's box, so nothing (an overhanging letter) is left out.
        val far = size.width + size.height
        fun part(x0: Float, y0: Float, x1: Float, y1: Float, brush: androidx.compose.ui.graphics.Brush) {
            if (y1 > y0 && x1 > x0) clipRect(x0, y0, x1, y1) { drawText(layout, brush) }
        }
        fun band(y0: Float, y1: Float, brush: androidx.compose.ui.graphics.Brush) = part(-far, y0, size.width + far, y1, brush)
        fun topOf(i: Int) = if (i <= 0) -far else if (i >= lines) size.height + far else top[i]
        val solid = androidx.compose.ui.graphics.SolidColor(color)
        val faint = androidx.compose.ui.graphics.SolidColor(dim)
        if (l >= lines) return@with band(-far, size.height + far, solid)
        band(-far, topOf(l), solid)
        if (notStarted(l, c)) {
            band(topOf(l), size.height + far, faint)
        } else {
            val now = runOf[letterAt(l, c)]
            for (r in lineRuns[l] until lineRuns[l + 1]) {
                val brush = when {
                    r < now -> solid
                    r > now -> faint
                    else -> {
                        val x = edgeX(l, c, edge)
                        val colors = if (runRtl[r]) listOf(dim, color) else listOf(color, dim)
                        androidx.compose.ui.graphics.Brush.horizontalGradient(colors, startX = x - edge / 2f, endX = x + edge / 2f)
                    }
                }
                val x0 = if (clipLeft[r].isInfinite()) -far else clipLeft[r]
                val x1 = if (clipRight[r].isInfinite()) size.width + far else clipRight[r]
                part(x0, topOf(l), x1, topOf(l + 1), brush)
            }
            band(topOf(l + 1), size.height + far, faint)
        }
    }
}

/** How many steps each interlude dot takes to fill. */
private const val DOT_STEPS = 32

/** Three dots that fill one after another through an instrumental gap, from [startMs] to [endMs]. */
@Composable
private fun InterludeDots(startMs: Long, endMs: Long, isActive: Boolean, clock: State<LyricsClock>) {
    val cs = MaterialTheme.colorScheme
    // How far through the gap, in steps small enough not to show: the dots only redraw (and wake) when that changes,
    // a few times a second through a long gap rather than every frame.
    val steps = DOT_STEPS * 3
    val span = (endMs - startMs).coerceAtLeast(1L)
    val level by rememberTimed(
        clock, isActive, endMs,
        value = { t -> if (!isActive) 0 else ((t - startMs) * steps / span).toInt().coerceIn(0, steps) },
        nextAt = { _, l -> if (!isActive || l >= steps) null else startMs + ((l + 1) * span + steps - 1) / steps },
    )
    Row(
        // As the dots fill, only this row is redrawn (see [damageClip]), with room for a dot growing a little past its box.
        Modifier.damageClip(outset = 1.dp).padding(vertical = 10.dp).semantics { contentDescription = "Instrumental break" },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        repeat(3) { i ->
            Box(
                Modifier
                    .size(14.dp)
                    .graphicsLayer {
                        val fill = (level.toFloat() / DOT_STEPS - i).coerceIn(0f, 1f)
                        // One circle: faded as it's drawn, the same as through a layer, without an offscreen pass.
                        compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
                        alpha = 0.3f + 0.7f * fill
                        val s = 0.8f + 0.25f * fill
                        scaleX = s
                        scaleY = s
                    }
                    .background(cs.onPrimaryContainer, CircleShape),
            )
        }
    }
}

/**
 * Searching LRCLIB by hand: type a song and artist, see the matches (with their length next to this song's, and
 * whether they're timed), preview one and use it. Online lyrics have to be turned on first.
 */
@Composable
private fun LyricsSearchSheet(track: Track, onDismiss: () -> Unit, onChosen: (LyricsRecord) -> Unit) {
    val graph = LocalAppGraph.current
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!settings.lyricsOnline) {
                Text("Search lyrics online", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Bobbee can look lyrics up on LRCLIB (lrclib.net), a free, open lyrics database. It only sends a song's title, " +
                        "artist, album and length, and only while this is on.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                )
                AccentButton(onClick = {
                    graph.settings.update { it.copy(lyricsOnline = true) }
                    // Look this song up straight away.
                    scope.launch {
                        kotlinx.coroutines.delay(300)
                        graph.player.reloadLyrics()
                    }
                }) { Text("Turn on online lyrics") }
                return@Column
            }
            var query by remember { mutableStateOf("${track.artist} ${track.title}") }
            var results by remember { mutableStateOf<List<LyricsRecord>?>(null) }
            var error by remember { mutableStateOf<String?>(null) }
            var busy by remember { mutableStateOf(false) }
            var preview by remember { mutableStateOf<LyricsRecord?>(null) }
            val songSec = track.durationMs / 1000.0
            fun run() {
                scope.launch {
                    busy = true
                    error = null
                    graph.lyrics.search(query.trim())
                        .onSuccess { found -> results = found.sortedWith(compareBy<LyricsRecord> { abs(it.durationSec - songSec) }.thenByDescending { it.hasSynced }) }
                        .onFailure { error = it.message ?: "Search failed" }
                    busy = false
                }
            }
            LaunchedEffect(Unit) { run() }

            val chosen = preview
            if (chosen != null) {
                Text(chosen.title, style = MaterialTheme.typography.titleLarge)
                Text("${chosen.artist} · ${chosen.album}", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                val text = when {
                    chosen.instrumental -> "Instrumental"
                    chosen.hasSynced -> (Lrc.parse(chosen.synced!!, "") as? Lyrics.Synced)?.lines?.joinToString("\n") { it.text } ?: chosen.synced
                    else -> chosen.plain.orEmpty()
                }
                Text(
                    text,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { preview = null }) { Text("Back") }
                    Spacer(Modifier.weight(1f))
                    AccentButton(onClick = { onChosen(chosen); onDismiss() }) { Text("Use these") }
                }
                return@Column
            }

            Text("Search lyrics", style = MaterialTheme.typography.titleLarge)
            RoundedField(
                query,
                { query = it },
                placeholder = "Song and artist",
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { run() }),
            )
            when {
                busy -> LoadingIndicator(Modifier.align(Alignment.CenterHorizontally).size(56.dp))
                error != null -> Text(error!!, color = cs.error)
                results?.isEmpty() == true -> Text("Nothing found. Try fewer words.", color = cs.onSurfaceVariant)
                results != null -> LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    items(results!!, key = { it.id }) { r ->
                        val off = abs(r.durationSec - songSec)
                        Surface(
                            onClick = { preview = r },
                            color = cs.surfaceContainerHigh,
                            shape = app.bobbee.music.ui.theme.corners(16.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(r.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${r.artist} · ${formatDuration((r.durationSec * 1000).toLong())}" + if (off <= 2) " · same length" else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    when {
                                        r.instrumental -> "Instrumental"
                                        r.hasSynced -> "Timed"
                                        else -> "Plain"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (r.hasSynced) cs.primary else cs.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Paste or edit lyrics by hand: plain text, or LRC with [mm:ss.xx] times. Saving blank text removes your own lyrics. */
@Composable
private fun LyricsEditDialog(initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.isBlank()) "Paste lyrics" else "Edit lyrics") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Plain text, or LRC with [mm:ss.xx] times for synced lyrics.", style = MaterialTheme.typography.bodyMedium)
                RoundedField(
                    text,
                    { text = it },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 400.dp),
                    singleLine = false,
                    minLines = 8,
                    textStyle = MaterialTheme.typography.bodyMedium,
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text); onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * What's behind the lyrics. Artwork: the same blurred, colour-cleaned artwork as the Immersive player's background,
 * spread over the whole page, under a wash of the theme colour that deepens towards the bottom so the words and the
 * controls stay readable on any cover. Plain: the theme colour alone. Both keep the velvet finish.
 */
@Composable
private fun LyricsBackdrop(kind: app.bobbee.music.data.LyricsBackground, track: Track?) {
    val cs = MaterialTheme.colorScheme
    // Kept in a layer of its own, drawn once (and again only when the cover or colours change), so the lyrics moving
    // in front of it never repaint the artwork, wash and velvet.
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
            .background(cs.primaryContainer)
            .velvet(1.4f),
    ) {
        if (kind == app.bobbee.music.data.LyricsBackground.Artwork && track != null) {
            val image = app.bobbee.music.ui.components.rememberArtBackdrop(track).value
            androidx.compose.animation.Crossfade(image, animationSpec = androidx.compose.animation.core.tween(600), label = "lyricsBackdrop") { img ->
                if (img != null) {
                    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                        drawImage(
                            img,
                            dstOffset = androidx.compose.ui.unit.IntOffset((-0.3f * size.width).toInt(), (-0.12f * size.height).toInt()),
                            dstSize = androidx.compose.ui.unit.IntSize((1.6f * size.width).toInt(), (1.25f * size.height).toInt()),
                            alpha = 0.92f,
                            filterQuality = androidx.compose.ui.graphics.FilterQuality.Low,
                        )
                    }
                }
            }
            Spacer(
                Modifier.matchParentSize().background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        0f to cs.primaryContainer.copy(alpha = 0.2f),
                        0.55f to cs.primaryContainer.copy(alpha = 0.42f),
                        1f to cs.primaryContainer.copy(alpha = 0.8f),
                    ),
                ),
            )
        }
    }
}

