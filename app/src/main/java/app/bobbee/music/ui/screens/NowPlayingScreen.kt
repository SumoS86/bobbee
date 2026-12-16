@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.bobbee.music.ui.screens

import app.bobbee.music.ui.components.AccentButton
import androidx.compose.foundation.Canvas
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.graphics.shapes.Morph
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import app.bobbee.music.data.ArtShape
import app.bobbee.music.data.Track
import app.bobbee.music.playback.SleepTimer
import app.bobbee.music.ui.LocalActions
import app.bobbee.music.ui.Routes
import app.bobbee.music.ui.components.Artwork
import app.bobbee.music.ui.components.EmptyState
import app.bobbee.music.ui.components.MorphShape
import app.bobbee.music.ui.components.Motion
import app.bobbee.music.ui.components.ArtTravel
import app.bobbee.music.ui.components.BleedArt
import app.bobbee.music.ui.components.Motion.directional
import app.bobbee.music.ui.components.drawBleed
import app.bobbee.music.ui.components.unlessCopied
import app.bobbee.music.ui.components.PlayPauseIcon
import app.bobbee.music.ui.components.PolygonShape
import app.bobbee.music.ui.components.Tag
import app.bobbee.music.ui.components.TimeRow
import app.bobbee.music.ui.components.VibeChip
import app.bobbee.music.ui.components.WavySeekbar
import app.bobbee.music.ui.components.animatedCorner
import app.bobbee.music.ui.components.polygon
import app.bobbee.music.ui.components.pressScale
import app.bobbee.music.ui.components.spins
import app.bobbee.music.ui.theme.LocalAppGraph
import app.bobbee.music.ui.theme.accentFill
import app.bobbee.music.ui.theme.blurReach
import app.bobbee.music.ui.theme.keptShadow
import app.bobbee.music.ui.components.LocalPlayerPanel
import app.bobbee.music.ui.components.PlayButton
import app.bobbee.music.ui.components.LocalPlayerArtShape
import app.bobbee.music.ui.components.rememberPlayerArtShape
import app.bobbee.music.ui.components.SkipButton
import app.bobbee.music.ui.components.PlayerPage
import app.bobbee.music.ui.components.DragSpeed
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.draw.clip
import androidx.compose.material3.ripple
import app.bobbee.music.ui.theme.rememberPress
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.DpOffset
import app.bobbee.music.ui.theme.softShadow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.cos
import kotlin.math.sin

/**
 * The full player. It lives inside [app.bobbee.music.ui.components.PlayerPanel]: drag it down to shrink it back
 * to the mini player, or up (anywhere, or on the Up next pill) to bring the queue over it; both follow your finger.
 * [artModifier] goes on the artwork, so the panel can find it; [travel] is the artwork's way there from the mini
 * player. Laid out as Immersive or Full-bleed (Settings › Player › Layout).
 */
@Composable
internal fun NowPlayingScreen(artModifier: Modifier, travel: ArtTravel) {
    val panel = LocalPlayerPanel.current
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val hub = graph.player
    val state by hub.state.collectAsStateWithLifecycle()
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val track = state.current

    // Which way this track change goes, so new artwork and titles slide in from that side.
    val forward = app.bobbee.music.ui.components.rememberSlidesForward(state)

    Box(
        Modifier
            .fillMaxSize()
            // Down shrinks the player back to the mini player, up brings the queue over it, under your finger.
            .pointerInput(Unit) {
                var total = 0f
                var mode = 0 // 0 undecided, 1 closing the player, 2 opening the queue
                val speed = DragSpeed()
                detectVerticalDragGestures(
                    onDragStart = {
                        total = 0f
                        mode = 0
                        speed.reset()
                    },
                    onDragEnd = {
                        val v = speed.velocity()
                        if (mode == 1) panel.settleOpen(v) else if (mode == 2) panel.settleQueue(v)
                    },
                    onDragCancel = { if (mode == 1) panel.settleOpen(0f) else if (mode == 2) panel.settleQueue(0f) },
                ) { change, dy ->
                    change.consume()
                    speed.add(change, total, dy)
                    total += dy
                    if (mode == 0) mode = if (total > 0f) 1 else 2
                    if (mode == 1) panel.dragOpen(dy) else panel.dragQueue(dy)
                }
            }
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction("Close player") { actions.back(); true },
                    CustomAccessibilityAction("Open queue") { panel.openQueue(); true },
                )
            },
    ) {
        if (track == null) {
            PlayerBackdrop(app.bobbee.music.data.PlayerBackground.Velvet, null, Modifier.matchParentSize())
            Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Column(Modifier.align(Alignment.Center)) {
                    EmptyState(
                        title = "Nothing playing",
                        body = "Pick something from your library, or shuffle everything.",
                        action = { AccentButton(onClick = { hub.togglePlay() }) { Text("Shuffle all") } },
                    )
                }
                IconButton(onClick = actions::back, modifier = Modifier.padding(4.dp)) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Close player")
                }
            }
            return@Box
        }
        // Wider than tall (a phone on its side, a tablet, an unfolded foldable): the cover beside the controls.
        // Full-bleed's edge-to-edge artwork can't work sideways, so it uses this too.
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val sideways = playerSideways(maxWidth, maxHeight)
            when {
                sideways || settings.playerLayout == app.bobbee.music.data.PlayerLayout.Immersive ->
                    ImmersivePlayer(track, forward, artModifier, travel, sideways)
                else -> FullBleedPlayer(track, forward, artModifier, travel)
            }
        }
    }
}

/**
 * Whether the player, filling a window this size, lays out sideways (the cover beside the controls). Sideways is
 * always Immersive, whatever the layout setting says.
 */
internal fun playerSideways(width: Dp, height: Dp) = width > height && width >= 600.dp

/**
 * Immersive: the background chosen in Settings (the artwork, blurred, by default), the header, large artwork that
 * settles back while paused, the title, tags, seekbar and transport, a quiet row of icons, and the Up next pill.
 */
@Composable
private fun ImmersivePlayer(track: Track, forward: Boolean, artModifier: Modifier, travel: ArtTravel, sideways: Boolean = false) {
    val panel = LocalPlayerPanel.current
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val hub = graph.player
    val state by hub.state.collectAsStateWithLifecycle()
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val stats by graph.history.stats.collectAsStateWithLifecycle()
    val meta by graph.history.meta.collectAsStateWithLifecycle()
    val vibesByPath by graph.history.vibesByPath.collectAsStateWithLifecycle()
    val sleep by hub.sleep.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    var addVibe by remember { mutableStateOf(false) }
    val playing = state.playWhenReady
    val liked = meta[track.path]?.liked == true
    val plays = stats[track.path]?.count ?: 0
    val vibes = vibesByPath[track.path].orEmpty()

    // The pieces, arranged below as one column on a phone held upright, or two panes when sideways.
    val header: @Composable () -> Unit = {
        // Grab handle: the player pulls down to close.
        Surface(
            color = cs.onSurfaceVariant.copy(alpha = 0.4f),
            shape = RoundedCornerShape(2.dp),
            modifier = Modifier.padding(top = 6.dp).size(width = 32.dp, height = 4.dp),
        ) {}
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = actions::back) { Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Close player") }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Playing from queue", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                AnimatedContent(state.index to state.queue.size, transitionSpec = { directional(forward) }, label = "pos") { (i, n) ->
                    Text(
                        "${i + 1} of $n",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.clickable(onClickLabel = "Open queue") { panel.openQueue() },
                    )
                }
            }
            IconButton(onClick = { actions.showTrack(track, fromPlayer = true) }) { Icon(Icons.Rounded.MoreVert, contentDescription = "Track actions") }
        }

    }
    val cover: @Composable (Dp) -> Unit = { side ->
            val artShape = LocalPlayerArtShape.current ?: rememberPlayerArtShape(settings.artShape, playing)
            SwipeableArt(
                modifier = with(travel) { artModifier.travels() }.size(side),
                track = track,
                forward = forward,
                onNext = hub::next,
                onPrevious = hub::previous,
                onLike = { if (!liked) graph.history.setLiked(track.path, true) },
                scale = travel.settled,
                behind = Modifier.artShadow(),
            ) { t, still ->
                // Settled in the player (not swiped, nor on its way), its shape turns as a kept mask.
                app.bobbee.music.ui.components.ShapedPlayerArtwork(
                    t,
                    artShape,
                    Modifier.size(side).unlessCopied(travel),
                    kept = { still() && travel.open >= 1f },
                    circle = { travel.circle() },
                )
            }
    }
    val info: @Composable (Dp) -> Unit = { playSize ->
        Column(Modifier.fillMaxWidth().padding(horizontal = if (sideways) 0.dp else 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AnimatedContent(track, transitionSpec = { directional(forward) }, modifier = Modifier.weight(1f), label = "title") { t ->
                    Column {
                        TwoLineTitle(t.title, MaterialTheme.typography.headlineSmall)
                        Text(
                            t.artist,
                            style = MaterialTheme.typography.titleMedium,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable(onClickLabel = "Open artist") { actions.artist(t.artist) },
                        )
                    }
                }
                LikeButton(liked) { graph.history.setLiked(track.path, !liked) }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                app.bobbee.music.ui.components.QualityTag(track)
                if (plays > 0) Tag("$plays ${if (plays == 1) "play" else "plays"}")
                when (val s = sleep) {
                    is SleepTimer.Tracks -> Tag("Sleep after ${s.remaining} ${if (s.remaining == 1) "track" else "tracks"}", icon = Icons.Rounded.Bedtime)
                    is SleepTimer.Minutes -> Tag("Sleep at ${java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(s.endsAt)}", icon = Icons.Rounded.Bedtime)
                    SleepTimer.Off -> {}
                }
                vibes.forEach { v -> VibeChip(v) { actions.vibe(v) } }
                Surface(
                    onClick = { addVibe = true },
                    shape = app.bobbee.music.ui.theme.corners(12.dp),
                    color = cs.surfaceContainerHigh,
                    modifier = Modifier.heightIn(min = 32.dp).semantics { contentDescription = "Add a vibe" },
                ) {
                    Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Tag, null, Modifier.size(16.dp), tint = cs.onSurfaceVariant)
                        if (vibes.isEmpty()) Text(" Vibe", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            SeekArea(state.durationMs, playing, timeLeft = settings.playerTimeLeft, besideTurningArt = true)
            Spacer(Modifier.height(14.dp))
            TransportRow(playing, onPrev = hub::previous, onToggle = hub::togglePlay, onNext = hub::next, playSize = playSize)
        }
    }

    PlayerBackdrop(settings.playerBackground, track, Modifier.fillMaxSize())
    if (sideways) {
        Row(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(start = 24.dp, end = 16.dp, bottom = 12.dp)) {
            BoxWithConstraints(Modifier.fillMaxHeight().weight(0.45f), contentAlignment = Alignment.Center) {
                cover(min(maxWidth, maxHeight - 16.dp).coerceAtMost(420.dp))
            }
            Spacer(Modifier.width(24.dp))
            Column(Modifier.weight(0.55f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                header()
                Spacer(Modifier.weight(1f))
                info(64.dp)
                Spacer(Modifier.height(4.dp))
                QuietRow(settings.playerButtons)
                Spacer(Modifier.weight(1f))
            }
        }
    } else {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            header()
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
                cover(min(maxWidth, maxHeight - 8.dp).coerceAtMost(340.dp))
            }
            info(76.dp)
            Spacer(Modifier.height(8.dp))
            QuietRow(settings.playerButtons, Modifier.padding(horizontal = 28.dp))
            UpNextPill(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 12.dp))
        }
    }
    if (addVibe) VibeDialog(listOf(track.path)) { addVibe = false }
}

/**
 * Full-bleed: the artwork edge to edge across the top, fading out into the song's colour, with glass buttons over it;
 * the title, seekbar, transport and quiet icon row below; and the Up next pill (or the end of the queue) pinned to the
 * bottom. On a tall screen
 * the artwork is as tall as the mockup's (five quarters of the width) and the pill waits at the bottom; on a short
 * one the artwork gives way so everything fits.
 */
@Composable
private fun FullBleedPlayer(track: Track, forward: Boolean, artModifier: Modifier, travel: ArtTravel) {
    val panel = LocalPlayerPanel.current
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val hub = graph.player
    val state by hub.state.collectAsStateWithLifecycle()
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val meta by graph.history.meta.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    val pop = app.bobbee.music.ui.theme.LocalPop.current
    val dark = app.bobbee.music.ui.theme.LocalIsDark.current
    val playing = state.playWhenReady
    val liked = meta[track.path]?.liked == true
    val density = LocalDensity.current
    val insets = WindowInsets.systemBars

    LightStatusIconsOverArt()
    // The song's colour, strongest at the top, fading out over the page.
    Box(
        Modifier.fillMaxSize().background(cs.surface).background(
            androidx.compose.ui.graphics.Brush.verticalGradient(
                0f to pop.container.copy(alpha = if (dark) 0.65f else 0.45f),
                0.65f to pop.container.copy(alpha = 0.08f),
                1f to Color.Transparent,
            ),
        ),
    )
    val next = rememberUpNext()
    androidx.compose.ui.layout.Layout(
        modifier = Modifier.fillMaxSize(),
        content = {
            // 0: the artwork, fading out from 58% of its height.
            SwipeableArt(
                modifier = artModifier.fillMaxSize(),
                track = track,
                forward = forward,
                onNext = hub::next,
                onPrevious = hub::previous,
                onLike = { if (!liked) graph.history.setLiked(track.path, true) },
                tilt = false,
            ) { t, _ ->
                Box(
                    with(travel) { Modifier.fillMaxSize().unlessCopied(travel).travelsBleeding() }
                        .drawWithContent { drawBleed(travel.open, layered = travel.open >= 1f) },
                ) { BleedArt(t) { travel.open } }
            }
            // 1: the glass buttons over the artwork.
            Row(
                Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassButton(Icons.Rounded.KeyboardArrowDown, "Close player", actions::back)
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    AnimatedContent(state.index to state.queue.size, transitionSpec = { directional(forward) }, label = "pos") { (i, n) ->
                        Box(
                            Modifier
                                .height(32.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.28f))
                                .border(Dp.Hairline, Color.White.copy(alpha = 0.14f), CircleShape)
                                .clickable(onClickLabel = "Open queue") { panel.openQueue() }
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "${i + 1} of $n in queue",
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
                                color = Color.White,
                            )
                        }
                    }
                }
                GlassButton(Icons.Rounded.MoreVert, "Track actions") { actions.showTrack(track, fromPlayer = true) }
            }
            // 2: the title, seekbar, transport and icons.
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(start = 24.dp, end = 16.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AnimatedContent(track, transitionSpec = { directional(forward) }, modifier = Modifier.weight(1f), label = "title") { t ->
                        Column {
                            TwoLineTitle(
                                t.title,
                                MaterialTheme.typography.displaySmall.copy(fontSize = 25.6.sp, lineHeight = 30.4.sp, letterSpacing = (-0.26).sp),
                            )
                            Text(
                                t.artist,
                                style = MaterialTheme.typography.titleMedium,
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp).clickable(onClickLabel = "Open artist") { actions.artist(t.artist) },
                            )
                        }
                    }
                    LikeButton(liked) { graph.history.setLiked(track.path, !liked) }
                }
                Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 14.dp)) {
                    SeekArea(state.durationMs, playing, timeLeft = settings.playerTimeLeft)
                }
                Spacer(Modifier.height(6.dp))
                Box(Modifier.padding(horizontal = 24.dp)) {
                    TransportRow(playing, onPrev = hub::previous, onToggle = hub::togglePlay, onNext = hub::next)
                }
                Spacer(Modifier.height(6.dp))
                QuietRow(settings.playerButtons, Modifier.padding(horizontal = 20.dp))
            }
            // 3: the Up next pill.
            UpNextPill(Modifier.padding(horizontal = 12.dp), next)
        },
    ) { ms, c ->
        val w = c.maxWidth
        val h = c.maxHeight
        val top = insets.getTop(density)
        val bottom = insets.getBottom(density) + 12.dp.roundToPx()
        val overlap = 62.dp.roundToPx()
        val loose = Constraints(maxWidth = w, maxHeight = h)
        val bar = ms[1].measure(loose)
        val content = ms[2].measure(loose)
        // Up next, or the end of the queue in its place: the same size, so the player doesn't move between them.
        val pill = ms.getOrNull(3)?.measure(loose)
        val pillTop = h - bottom - 60.dp.roundToPx()
        val limit = pillTop - 10.dp.roundToPx()
        // Five quarters of the width, as in the mockup, unless the screen is too short for that and everything below.
        // The content is the same height for every song (the title always has two lines' room), so this doesn't change
        // from one song to the next.
        val contentTop = minOf(w * 5 / 4 - overlap, limit - content.height).coerceAtLeast(top + bar.height)
        val art = ms[0].measure(Constraints.fixed(w, (contentTop + overlap).coerceAtLeast(1)))
        layout(w, h) {
            art.place(0, 0)
            bar.place(0, 0)
            content.place(0, contentTop)
            pill?.place(0, pillTop)
        }
    }
}

/**
 * A song title with room for two lines whatever its length, the text sitting at the bottom of it next to the artist.
 * A title that wrapped used to make the block taller and move the player's artwork and controls between songs.
 */
@Composable
private fun TwoLineTitle(title: String, style: androidx.compose.ui.text.TextStyle) {
    val room = with(LocalDensity.current) { (style.lineHeight * 2).toDp() }
    Box(Modifier.fillMaxWidth().height(room), contentAlignment = Alignment.BottomStart) {
        // Unbounded, so rounding can't leave the text a pixel short of its second line (it would cut to one line).
        Text(
            title, style = style, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.wrapContentHeight(Alignment.Bottom, unbounded = true),
        )
    }
}

/**
 * While the Full-bleed player is up (and not covered by the queue or a page), the status bar's icons turn white over
 * the artwork; they go back to the theme's when it closes.
 */
@Composable
private fun LightStatusIconsOverArt() {
    val panel = LocalPlayerPanel.current
    val view = androidx.compose.ui.platform.LocalView.current
    val dark = app.bobbee.music.ui.theme.LocalIsDark.current
    val over by remember { derivedStateOf { panel.open.value > 0.5f && panel.queue.value < 0.5f && panel.page == null } }
    val window = (view.context as? android.app.Activity)?.window ?: return
    androidx.compose.runtime.DisposableEffect(over, dark) {
        val controller = androidx.core.view.WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = if (over) false else !dark
        onDispose { controller.isAppearanceLightStatusBars = !dark }
    }
}

/** A round glass button over the Full-bleed artwork: a dark see-through fill, a light hairline and a white icon. */
@Composable
private fun GlassButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.28f))
            .border(Dp.Hairline, Color.White.copy(alpha = 0.14f), CircleShape)
            .clickable(onClickLabel = label, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = Color.White) }
}

/**
 * The quiet row under the transport: plain icons in the page's quieter text colour, from Settings › Player › Buttons
 * (never Queue: the queue opens from the Up next pill). Shuffle and repeat light up in the song's colour with a dot
 * underneath while on. Lyrics and Sound open their pages growing out of their icons. The heart is by the title.
 */
@Composable
private fun QuietRow(buttons: List<app.bobbee.music.data.PlayerButton>, modifier: Modifier = Modifier) {
    val panel = LocalPlayerPanel.current
    val hub = LocalAppGraph.current.player
    val state by hub.state.collectAsStateWithLifecycle()
    val shown = buttons.filter { it != app.bobbee.music.data.PlayerButton.Queue }
    if (shown.isEmpty()) return
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
        shown.forEach { b ->
            when (b) {
                app.bobbee.music.data.PlayerButton.Lyrics -> QuietButton(
                    Icons.Rounded.Lyrics, "Lyrics",
                    Modifier.onGloballyPositioned { panel.placeButton(PlayerPage.Lyrics, it.boundsInWindow()) },
                ) { panel.openPage(PlayerPage.Lyrics) }
                app.bobbee.music.data.PlayerButton.Sound -> QuietButton(
                    Icons.Rounded.Tune, "Sound",
                    Modifier.onGloballyPositioned { panel.placeButton(PlayerPage.Sound, it.boundsInWindow()) },
                ) { panel.openPage(PlayerPage.Sound) }
                app.bobbee.music.data.PlayerButton.Shuffle -> QuietToggle(
                    on = state.shuffled,
                    icon = Icons.Rounded.Shuffle,
                    label = "Shuffle upcoming",
                    state = if (state.shuffled) "On" else "Off",
                    onClick = hub::toggleShuffle,
                )
                app.bobbee.music.data.PlayerButton.Repeat -> QuietToggle(
                    on = state.repeatMode != Player.REPEAT_MODE_OFF,
                    icon = if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    label = "Repeat",
                    state = when (state.repeatMode) {
                        Player.REPEAT_MODE_ONE -> "This song"
                        Player.REPEAT_MODE_ALL -> "All songs"
                        else -> "Off"
                    },
                    onClick = hub::cycleRepeat,
                )
                app.bobbee.music.data.PlayerButton.Queue -> {}
            }
        }
    }
}

@Composable
private fun QuietButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = modifier.size(48.dp)) {
        Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Shuffle / Repeat: an icon in the play button's colour when on, with a small dot under it. One node for TalkBack, as
 * the heart is: [label], on or off, and [state] ("Shuffle upcoming, Off"; "Repeat, All songs"). The dot is drawn on the
 * button rather than being a child of its own, which split the label off the toggle (and looks the same: a 4 dp circle
 * 7 dp up from the bottom, laid out as `Box(Modifier.align(BottomCenter).padding(bottom = 7.dp).size(4.dp))` was).
 */
@Composable
private fun QuietToggle(on: Boolean, icon: ImageVector, label: String, state: String, onClick: () -> Unit) {
    val pop = app.bobbee.music.ui.theme.LocalPop.current
    val tint = androidx.compose.animation.animateColorAsState(
        if (on) pop.container else MaterialTheme.colorScheme.onSurfaceVariant, Motion.effect(), label = "quietTint",
    )
    // As Material's IconToggleButton drew it: a 48 dp circle, a bounded ripple, no container colour.
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .toggleable(
                value = on,
                interactionSource = null,
                indication = ripple(),
                role = Role.Switch,
                onValueChange = { onClick() },
            )
            .semantics {
                contentDescription = label
                stateDescription = state
            }
            .drawBehind {
                if (!on) return@drawBehind
                val d = 4.dp.roundToPx()
                val left = ((size.width - d) / 2f).roundToInt().toFloat()
                val top = size.height - 7.dp.roundToPx() - d
                drawRoundRect(
                    tint.value,
                    topLeft = Offset(left, top),
                    size = androidx.compose.ui.geometry.Size(d.toFloat(), d.toFloat()),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(d / 2f),
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint.value)
    }
}

/** The song that plays after this one (see [upNextOf]), or null when playback stops after it. */
@Composable
private fun rememberUpNext(): Track? {
    val hub = LocalAppGraph.current.player
    val state by hub.state.collectAsStateWithLifecycle()
    return upNextOf(state.queue, state.index, state.repeatMode)?.track
}

/**
 * What plays after the entry at [index] of [queue]: the same one again with repeat-one on, else the next one, else the
 * first again with repeat-all on (the same song, in a queue of one). Null only when playback really stops after it.
 */
internal fun <T> upNextOf(queue: List<T>, index: Int, repeatMode: Int): T? = when {
    queue.isEmpty() || index !in queue.indices -> null
    repeatMode == Player.REPEAT_MODE_ONE -> queue[index]
    index + 1 < queue.size -> queue[index + 1]
    repeatMode == Player.REPEAT_MODE_ALL -> queue.first()
    else -> null
}

/**
 * Up next: the next song in a pill wearing the play button's accent a third darker, glowing underneath. Tap it to open
 * the queue, or drag up on it (like anywhere on the player) and the queue follows your finger. When nothing is up
 * next, the quiet [EndOfQueuePill] takes its place, so the player keeps its shape on the last song.
 */
@Composable
private fun UpNextPill(modifier: Modifier = Modifier, next: Track? = rememberUpNext()) {
    if (next == null) {
        EndOfQueuePill(modifier)
        return
    }
    val pop = app.bobbee.music.ui.theme.LocalPop.current
    val deep = androidx.compose.ui.graphics.lerp(pop.container, Color.Black, 0.34f)
    val content = pop.content
    QueuePill(
        modifier,
        fill = Modifier.accentFill(deep, CircleShape),
        rippleColor = content,
        description = "Up next: ${next.title} by ${next.artist}",
    ) {
        app.bobbee.music.ui.components.PlayerArtwork(
            next,
            Modifier.size(44.dp).softShadow(Color.Black.copy(alpha = 0.3f), CircleShape, blur = 3.dp, offset = DpOffset(0.dp, 1.dp)),
            CircleShape,
        )
        Column(Modifier.weight(1f)) {
            Text(
                "UP NEXT",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.88.sp),
                color = content.copy(alpha = 0.68f),
                maxLines = 1,
            )
            Text(
                "${next.title} · ${next.artist}",
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                color = content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(Modifier.size(36.dp).background(content.copy(alpha = 0.14f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = null, tint = content)
        }
    }
}

/**
 * The last song of the queue, with nothing to repeat: a quiet pill in the Up next pill's place, the same size and
 * shape but in the page's own colours, without the accent or the glow. It opens the queue like the Up next pill.
 */
@Composable
private fun EndOfQueuePill(modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    QueuePill(
        modifier,
        fill = Modifier.background(cs.surfaceContainerHigh, CircleShape),
        rippleColor = cs.onSurface,
        description = "Nothing up next, open queue",
    ) {
        Box(Modifier.size(44.dp).background(cs.surfaceContainerHighest, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null, tint = cs.onSurfaceVariant)
        }
        Column(Modifier.weight(1f)) {
            Text(
                "Nothing up next",
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "That's the end of the queue",
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * The pill at the foot of the player, Up next or the end of the queue: 60 dp tall and round-ended, squeezing a little
 * while pressed, with a faint light along its top edge over [fill]. Tapping it opens the queue.
 */
@Composable
private fun QueuePill(
    modifier: Modifier,
    fill: Modifier,
    rippleColor: Color,
    description: String,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    val panel = LocalPlayerPanel.current
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val squeeze by animateFloatAsState(if (pressed) 0.97f else 1f, androidx.compose.animation.core.spring(dampingRatio = 0.45f, stiffness = 600f), label = "upNext")
    Row(
        modifier
            .fillMaxWidth()
            .height(60.dp)
            .graphicsLayer {
                scaleX = squeeze
                scaleY = squeeze
            }
            .then(fill)
            // A faint light along the top edge.
            .drawWithCache {
                val outline = CircleShape.createOutline(size, layoutDirection, this)
                val light = androidx.compose.ui.graphics.Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0.07f), 4.dp.toPx() / size.height to Color.Transparent,
                )
                val stroke = Stroke(1.dp.toPx())
                onDrawBehind { drawOutline(outline, light, style = stroke) }
            }
            .clip(CircleShape)
            .clickable(interactionSource = src, indication = ripple(color = rippleColor), onClickLabel = "Open queue") { panel.openQueue() }
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

/**
 * Immersive's artwork shadow: a soft, neutral one (black at half strength, 14 dp down, blurred 40 dp, drawn 12 dp in
 * from the edges), so the artwork sits above the blurred background without colouring it. It's the same playing or
 * paused, and settles back with the artwork, since it's drawn inside the artwork's own scaled layer. It's a blurred
 * rounded square rather than the artwork's turning shape; blurred this much the difference doesn't show. Kept in a
 * layer of its own ([keptShadow]): blurred once, it's then only moved and scaled with the artwork (opening, closing,
 * settling, a swipe), where drawn straight in every frame of those made a new 2 MB blur.
 */
private fun Modifier.artShadow(): Modifier = keptShadow(
    extent = { box ->
        val inset = 12.dp.toPx()
        val down = 14.dp.toPx()
        val reach = blurReach(40.dp.toPx())
        androidx.compose.ui.geometry.Rect(inset - reach, inset + down - reach, box.width - inset + reach, box.height - inset + down + reach)
    },
) { box ->
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        maskFilter = android.graphics.BlurMaskFilter(40.dp.toPx(), android.graphics.BlurMaskFilter.Blur.NORMAL)
        color = Color.Black.copy(alpha = 0.5f).toArgb()
    }
    val inset = 12.dp.toPx()
    val down = 14.dp.toPx()
    val rect = android.graphics.RectF(inset, inset + down, box.width - inset, box.height - inset + down)
    val r = box.minDimension * 0.28f
    drawIntoCanvas { it.nativeCanvas.drawRoundRect(rect, r, r, paint) }
}

/**
 * The artwork, ready for the player's gestures: drag sideways to skip (it follows the finger and flies off, tilting
 * when [tilt]), double-tap to like with a heart burst. [scale] shrinks it (Immersive settles back while paused) and
 * [behind] draws under it, such as its shadow. [art] draws one song's artwork; a new song slides in from the side it
 * came from.
 */
@Composable
private fun SwipeableArt(
    modifier: Modifier,
    track: Track,
    forward: Boolean,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onLike: () -> Unit,
    tilt: Boolean = true,
    scale: () -> Float = { 1f },
    behind: Modifier = Modifier,
    /** One song's artwork, told whether it's at rest (not dragged, tilted or scaled: drawn exactly as laid out). */
    art: @Composable (track: Track, still: () -> Boolean) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val drag = remember { Animatable(0f) }
    val skipAt = with(density) { 90.dp.toPx() }
    // The double-tap heart: it springs in, sparks fly out around it, then it lifts away.
    val heart = remember { Animatable(0f) }
    val heartOut = remember { Animatable(0f) }
    val burst = remember { Animatable(1f) }
    val nextNow by rememberUpdatedState(onNext)
    val prevNow by rememberUpdatedState(onPrevious)
    val likeNow by rememberUpdatedState(onLike)

    Box(
        modifier
            .graphicsLayer {
                translationX = drag.value
                if (tilt) rotationZ = drag.value / 40f
                val s = (1f - (abs(drag.value) / (size.width * 4f)).coerceAtMost(0.08f)) * scale()
                scaleX = s
                scaleY = s
            }
            .then(behind)
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = {
                    haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                    likeNow()
                    scope.launch {
                        heart.snapTo(0f)
                        heartOut.snapTo(0f)
                        burst.snapTo(0f)
                        launch { burst.animateTo(1f, tween(560, easing = FastOutSlowInEasing)) }
                        heart.animateTo(1f, Motion.spatial(stiffness = 380f, damping = 0.45f))
                        delay(160)
                        heartOut.animateTo(1f, tween(260, easing = FastOutSlowInEasing))
                    }
                })
            }
            .pointerInput(Unit) {
                var armed = false
                detectHorizontalDragGestures(
                    onDragEnd = {
                        val v = drag.value
                        armed = false
                        scope.launch {
                            if (abs(v) > skipAt) {
                                drag.animateTo(if (v < 0) -size.width * 1.2f else size.width * 1.2f, tween(160))
                                if (v < 0) nextNow() else prevNow()
                                drag.snapTo(0f)
                            } else {
                                drag.animateTo(0f, Motion.spatial())
                            }
                        }
                    },
                    onDragCancel = { scope.launch { drag.animateTo(0f, Motion.spatial()) } },
                ) { change, dx ->
                    change.consume()
                    scope.launch { drag.snapTo(drag.value + dx) }
                    val now = abs(drag.value) > skipAt
                    if (now != armed) {
                        armed = now
                        if (now) haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                    }
                }
            }
            .semantics {
                contentDescription = "Artwork for ${track.album}"
                customActions = listOf(
                    CustomAccessibilityAction("Next track") { nextNow(); true },
                    CustomAccessibilityAction("Previous track") { prevNow(); true },
                    CustomAccessibilityAction("Favourite") { likeNow(); true },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        val scaleNow by rememberUpdatedState(scale)
        val still = remember { { drag.value == 0f && scaleNow() == 1f } }
        // Not clipped to its box while one song's artwork slides out and the next slides in (AnimatedContent clips by
        // default): that cut both flat at the box's edges, and the one leaving faded out as a straight-edged ghost.
        AnimatedContent(track, transitionSpec = { directional(forward) using androidx.compose.animation.SizeTransform(clip = false) }, label = "art") { t -> art(t, still) }
        if (heart.value > 0.01f && heartOut.value < 0.99f || burst.value in 0.001f..0.999f) {
            HeartBurst(heart = { heart.value }, out = { heartOut.value }, burst = { burst.value })
        }
    }
}

/**
 * The heart that answers a double-tap on the artwork: the heart shape in the accent, filled and glowing like the
 * play button, with sparks of the same colour flying out from behind it. [heart] springs it in (0 to 1, it may
 * overshoot), [out] lifts it away and fades it, and [burst] carries the sparks out.
 */
@Composable
private fun HeartBurst(heart: () -> Float, out: () -> Float, burst: () -> Float) {
    val pop = app.bobbee.music.ui.theme.LocalPop.current
    val heartShape = remember { PolygonShape(MaterialShapes.Heart) }
    Box(Modifier.size(240.dp), contentAlignment = Alignment.Center) {
        Spacer(
            Modifier.matchParentSize().drawBehind {
                val b = burst()
                if (b <= 0f || b >= 1f) return@drawBehind
                val dist = size.minDimension / 2f * (0.3f + 0.62f * b)
                val r = 7.dp.toPx() * (1f - b)
                for (i in 0 until 8) {
                    val a = (i * 45f + 22.5f) * PI.toFloat() / 180f
                    drawCircle(
                        // Light and accent sparks in turn, so some show up whatever colour the artwork is.
                        color = if (i % 2 == 0) pop.content else pop.container,
                        radius = if (i % 2 == 0) r else r * 0.7f,
                        center = Offset(center.x + cos(a) * dist, center.y + sin(a) * dist),
                        alpha = 1f - b * b,
                    )
                }
            },
        )
        Box(
            Modifier
                .size(128.dp)
                .graphicsLayer {
                    val h = heart()
                    val o = out()
                    val s = (0.3f + 0.7f * h) * (1f + 0.15f * o)
                    scaleX = s
                    scaleY = s
                    translationY = -24.dp.toPx() * o
                    alpha = (h * 2f).coerceIn(0f, 1f) * (1f - o)
                    // Fades the glow along with the heart, rather than clipping it to the heart's box.
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                // A dark shadow and a light rim lift it off artwork of the same colour as the accent.
                .softShadow(Color.Black.copy(alpha = 0.4f), heartShape, blur = 18.dp, offset = DpOffset(0.dp, 4.dp))
                .accentFill(pop.container, heartShape)
                .drawWithCache {
                    val outline = heartShape.createOutline(size, layoutDirection, this)
                    val rim = Stroke(width = 3.dp.toPx())
                    onDrawWithContent {
                        drawContent()
                        drawOutline(outline, pop.content.copy(alpha = 0.9f), style = rim)
                    }
                },
        )
    }
}

/**
 * The heart by the title, in every layout: a plain heart as in the quiet row, outlined in the page's quieter text colour,
 * or filled in the play button's colour with a dot under it once liked. It pops when it becomes liked, from here or from a
 * double-tap on the artwork.
 */
@Composable
private fun LikeButton(liked: Boolean, onToggle: () -> Unit) {
    val play = app.bobbee.music.ui.theme.LocalPop.current.container
    val tint by androidx.compose.animation.animateColorAsState(
        if (liked) play else MaterialTheme.colorScheme.onSurfaceVariant, Motion.effect(), label = "likeTint",
    )
    val pop = remember { Animatable(1f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(liked) {
        if (first) {
            first = false
            return@LaunchedEffect
        }
        if (liked) {
            pop.snapTo(0.7f)
            pop.animateTo(1f, Motion.spatial(stiffness = 500f, damping = 0.35f))
        }
    }
    val src = remember { MutableInteractionSource() }
    // One node for TalkBack: "Favourite", on or off, in favourites or not.
    Box(
        Modifier
            .size(48.dp)
            .pressScale(src, 0.88f)
            .graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
            }
            .clip(CircleShape)
            .toggleable(
                value = liked,
                interactionSource = src,
                indication = androidx.compose.material3.ripple(),
                role = Role.Switch,
                onValueChange = { onToggle() },
            )
            .semantics {
                contentDescription = "Favourite"
                stateDescription = if (liked) "In favourites" else "Not in favourites"
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, contentDescription = null, tint = tint)
    }
}

/** Previous / play-pause / next: skip buttons that pop when tapped, either side of the expressive play button. */
@Composable
fun TransportRow(playing: Boolean, onPrev: () -> Unit, onToggle: () -> Unit, onNext: () -> Unit, playSize: Dp = 76.dp) {
    val cs = MaterialTheme.colorScheme
    val pop = app.bobbee.music.ui.theme.LocalPop.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        SkipButton(Icons.Rounded.SkipPrevious, "Previous track", direction = -1, size = 64.dp, iconSize = 38.dp, tint = cs.onSurfaceVariant, onClick = onPrev)
        PlayButton(
            playing = playing,
            color = pop.container,
            content = pop.content,
            size = playSize,
            iconSize = 38.dp,
            modifier = Modifier.padding(horizontal = 20.dp),
            onClick = onToggle,
        )
        SkipButton(Icons.Rounded.SkipNext, "Next track", direction = 1, size = 64.dp, iconSize = 38.dp, tint = cs.onSurfaceVariant, onClick = onNext)
    }
}

/**
 * What's behind the Immersive player: the artwork, blurred, under a scrim of the page colour that thickens towards the
 * bottom (see [app.bobbee.music.ui.components.ArtBlur]); the velvet backdrop with a stronger glow; an even wash of
 * the track's accent; or the accent fading down into the page.
 */
@Composable
private fun PlayerBackdrop(kind: app.bobbee.music.data.PlayerBackground, track: Track?, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val pop = app.bobbee.music.ui.theme.LocalPop.current
    val dark = app.bobbee.music.ui.theme.LocalIsDark.current
    val gradient = androidx.compose.ui.graphics.Brush.verticalGradient(
        0f to pop.container.copy(alpha = if (dark) 0.65f else 0.45f),
        0.65f to pop.container.copy(alpha = 0.08f),
        1f to Color.Transparent,
    )
    when (kind) {
        app.bobbee.music.data.PlayerBackground.Artwork -> {
            val image = track?.let { app.bobbee.music.ui.components.rememberArtBackdrop(it).value }
            val surface = cs.surface
            Box(modifier.background(surface)) {
                androidx.compose.animation.Crossfade(image, animationSpec = tween(600), label = "backdrop") { img ->
                    Canvas(Modifier.fillMaxSize()) {
                        if (img != null) {
                            // Wider than the screen and reaching above it, as the blur would spread it, filling the top and
                            // fading out by four fifths of the way down.
                            drawImage(
                                img,
                                dstOffset = androidx.compose.ui.unit.IntOffset((-0.3f * size.width).toInt(), (-0.2f * size.height).toInt()),
                                dstSize = androidx.compose.ui.unit.IntSize((1.6f * size.width).toInt(), size.height.toInt()),
                                filterQuality = androidx.compose.ui.graphics.FilterQuality.Low,
                            )
                        } else {
                            drawRect(gradient)
                        }
                    }
                }
                Spacer(
                    Modifier.matchParentSize().background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            0f to surface.copy(alpha = 0.3f),
                            0.42f to surface.copy(alpha = 0.52f),
                            0.78f to surface.copy(alpha = 0.92f),
                            1f to surface,
                        ),
                    ),
                )
            }
        }
        app.bobbee.music.data.PlayerBackground.Velvet -> app.bobbee.music.ui.theme.VelvetBackdrop(modifier, glowStrength = 1.7f)
        app.bobbee.music.data.PlayerBackground.Accent -> Box(
            modifier.background(cs.surface).background(pop.container.copy(alpha = if (dark) 0.22f else 0.16f)),
        )
        app.bobbee.music.data.PlayerBackground.Gradient -> Box(modifier.background(cs.surface).background(gradient))
    }
}

/**
 * The seekbar and the times under it. The seekbar reads the position only while drawing, and the times recompose only
 * when the second they show changes, so nothing in the player recomposes for the position's four updates a second.
 * While dragging, the time shows where the seekbar will jump to.
 */
@Composable
private fun SeekArea(durationMs: Long, playing: Boolean, timeLeft: Boolean, besideTurningArt: Boolean = false) {
    val hub = LocalAppGraph.current.player
    val position = hub.position.collectAsStateWithLifecycle()
    var seeking by remember { mutableStateOf<Long?>(null) }
    val panel = LocalPlayerPanel.current
    val covered by remember { androidx.compose.runtime.derivedStateOf { panel.playerCovered } }
    // While the artwork turns above it, the seekbar's changes count as the whole window: both change every frame while
    // playing, and drawn by itself, its rectangle and the turning artwork's made one tall rectangle, which on the phone
    // took the GPU longer than drawing the whole screen does (about 3.8 ms against 2). Only where the turning artwork
    // is shown: elsewhere (Full-bleed) it would only make every step redraw the whole window.
    val turning = besideTurningArt && LocalPlayerArtShape.current?.turning == true
    WavySeekbar(position, durationMs = durationMs, playing = playing, onSeek = hub::seekTo, resting = covered, onDragging = { seeking = it }, alone = !turning)
    val shown by remember { androidx.compose.runtime.derivedStateOf { (seeking ?: position.value).let { it - it % 1000 } } }
    TimeRow(shown, durationMs, timeLeft = timeLeft)
}
