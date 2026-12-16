@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.bobbee.music.ui.components

import android.graphics.BlurMaskFilter
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import app.bobbee.music.ui.LocalActions
import app.bobbee.music.ui.screens.LyricsScreen
import app.bobbee.music.ui.screens.NowPlayingScreen
import app.bobbee.music.ui.screens.QueueScreen
import app.bobbee.music.ui.screens.SoundScreen
import app.bobbee.music.ui.theme.LocalAppGraph
import app.bobbee.music.ui.theme.SeedCache
import app.bobbee.music.ui.theme.blurReach
import app.bobbee.music.ui.theme.keptShadow
import app.bobbee.music.ui.theme.VelvetBackdrop
import kotlin.math.ceil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * The speed of a vertical drag, in px/s, in screen terms. The dragged card moves with the finger, so an event's own
 * positions can't be used, but within one event (including the samples batched into it) they share a frame, so
 * their differences can. If the app was too busy to deliver samples often enough for the tracker (it treats a
 * 40 ms gap as the finger stopping), a quick gesture falls back to its average speed.
 */
internal class DragSpeed {
    private val tracker = VelocityTracker()
    private var start = -1L
    private var last = 0L
    private var distance = 0f

    fun reset() {
        tracker.resetTracking()
        start = -1L
        distance = 0f
    }

    /** Adds one drag event: [before] is how far the drag had gone before it, [delta] how far it moved in it. */
    fun add(change: PointerInputChange, before: Float, delta: Float) {
        if (start < 0) start = change.previousUptimeMillis
        last = change.uptimeMillis
        distance = before + delta
        val from = change.previousPosition.y
        change.historical.forEach { tracker.addPosition(it.uptimeMillis, Offset(0f, before + it.position.y - from)) }
        tracker.addPosition(change.uptimeMillis, Offset(0f, before + change.position.y - from))
    }

    fun velocity(): Float {
        val v = tracker.calculateVelocity().y
        val ms = last - start
        return if (v == 0f && start >= 0 && ms in 1..300) distance / ms * 1000f else v
    }
}

/** How far Immersive's artwork settles back while paused. */
internal const val PausedArtScale = 0.86f

/** Pages that open inside the full player. */
enum class PlayerPage { Lyrics, Sound }

/**
 * How open the player is, shared by the mini player, the full player and the queue. [open] runs from 0 (the mini
 * player) to 1 (the full player) and follows your finger while you drag; [queue] does the same for the queue
 * rising over the full player.
 */
@Stable
class PlayerPanelState(private val scope: CoroutineScope) {
    // These run 0 to 1 across the whole screen height (about 2,000 px), so they need a much finer finish than the
    // default 0.01: a spring stops within its threshold and jumps the rest, which was a 20 px snap at the end.
    val open = Animatable(0f, visibilityThreshold = FINISH).apply { updateBounds(0f, 1f) }
    val queue = Animatable(0f, visibilityThreshold = FINISH).apply { updateBounds(0f, 1f) }
    var page by mutableStateOf<PlayerPage?>(null)

    /** How far (px) the player's top edge moves between the mini player and the full player. */
    internal var openTravel = 1f

    /** How far (px) the queue moves between hidden and open. */
    internal var queueTravel = 1f

    /** A release faster than this (px/s) goes the way it was moving, wherever it is. */
    internal var flingVelocity = 1000f

    val isOpen: Boolean get() = open.value > 0f || open.targetValue > 0f

    /** Lyrics, Sound or the queue is all the way over the full player, so nothing moving on it can be seen. */
    val playerCovered: Boolean get() = open.value >= 1f && (queue.value >= 1f || (page != null && pageProgress.value >= 1f))

    /** 0 while the open page is still the button it grew from, 1 once it fills the player (see [openPage]). */
    val pageProgress = Animatable(0f, visibilityThreshold = FINISH)

    /** Where the open page grows from and shrinks back into: its button's bounds in the window, or null. */
    var pageOrigin by mutableStateOf<Rect?>(null)
        private set

    private val buttons = HashMap<PlayerPage, Rect>()
    private var pageJob: kotlinx.coroutines.Job? = null

    /** Remembers where [page]'s button is, so the page can grow out of it. */
    fun placeButton(page: PlayerPage, boundsInWindow: Rect) {
        buttons[page] = boundsInWindow
    }

    /**
     * Opens [page] over the full player, growing it out of its button (or from the middle when it wasn't opened from
     * one, such as from Settings).
     */
    fun openPage(page: PlayerPage, fromButton: Boolean = true) {
        pageOrigin = if (fromButton) buttons[page] else null
        this.page = page
        pageJob?.cancel()
        pageJob = scope.launch {
            if (pageProgress.value >= 1f) pageProgress.snapTo(0f)
            pageProgress.animateTo(1f, pageSpec())
        }
    }

    /** Closes the open page, shrinking it back into its button. */
    fun closePage() {
        if (page == null) return
        pageJob?.cancel()
        pageJob = scope.launch {
            pageProgress.animateTo(0f, pageSpec())
            page = null
        }
    }

    /** A back swipe on a page: it shrinks a little toward its button as the finger moves ([progress] 0 to 1). */
    fun backProgress(progress: Float) {
        pageJob?.cancel()
        scope.launch { pageProgress.snapTo(1f - 0.35f * progress) }
    }

    /** The back swipe was let go without going back: the page grows back. */
    fun backCancelled() {
        pageJob?.cancel()
        pageJob = scope.launch { pageProgress.animateTo(1f, pageSpec()) }
    }

    private fun pageSpec(): androidx.compose.animation.core.AnimationSpec<Float> = when (app.bobbee.music.ui.theme.LookNow.look.motion) {
        app.bobbee.music.data.MotionStyle.Reduced -> tween(160)
        app.bobbee.music.data.MotionStyle.Standard -> spring(dampingRatio = 1f, stiffness = 380f, visibilityThreshold = FINISH)
        app.bobbee.music.data.MotionStyle.Expressive -> spring(dampingRatio = 0.86f, stiffness = 380f, visibilityThreshold = FINISH)
    }

    fun expand(velocity: Float = 0f) {
        scope.launch { open.animateTo(1f, Settle, velocity) }
    }

    fun collapse(velocity: Float = 0f) {
        page = null
        pageJob?.cancel()
        scope.launch { pageProgress.snapTo(0f) }
        scope.launch { queue.animateTo(0f, Settle) }
        scope.launch { open.animateTo(0f, Settle, velocity) }
    }

    fun openQueue(velocity: Float = 0f) {
        scope.launch { queue.animateTo(1f, Settle, velocity) }
    }

    fun closeQueue(velocity: Float = 0f) {
        scope.launch { queue.animateTo(0f, Settle, velocity) }
    }

    /** Follows a drag of [dy] px (up is negative). */
    fun dragOpen(dy: Float) {
        scope.launch { open.snapTo(open.value - dy / openTravel) }
    }

    fun dragQueue(dy: Float) {
        scope.launch { queue.snapTo(queue.value - dy / queueTravel) }
    }

    /** Lets go of a drag moving at [vy] px/s: a fling goes its way, otherwise it settles at the nearer end. */
    fun settleOpen(vy: Float) {
        if (opens(open.value, vy)) expand(-vy / openTravel) else collapse(-vy / openTravel)
    }

    fun settleQueue(vy: Float) {
        if (opens(queue.value, vy)) openQueue(-vy / queueTravel) else closeQueue(-vy / queueTravel)
    }

    private fun opens(value: Float, vy: Float) = when {
        vy < -flingVelocity -> true
        vy > flingVelocity -> false
        else -> value > 0.5f
    }

    private companion object {
        /** About a pixel of the screen height: where a settling spring may stop and land exactly. */
        const val FINISH = 0.0005f
        val Settle = spring<Float>(dampingRatio = 1f, stiffness = 420f, visibilityThreshold = FINISH)
    }
}

val LocalPlayerPanel = staticCompositionLocalOf<PlayerPanelState> { error("PlayerPanelState not provided") }

/**
 * The player, over the whole app.
 * - Collapsed, it's the mini player in [slot] (the space kept for it above the navigation bar). Swipe it sideways
 *   to skip (it warps out and the next track's card warps in), or down to close the player.
 * - Drag it up (or tap it) and it grows into the full player under your finger, the artwork travelling from the
 *   thumbnail to its place in the full player. Drag the full player down and it shrinks back the same way.
 * - Drag the full player up and the queue rises over it, following your finger too.
 */
@Composable
fun PlayerPanel(slot: Rect?, miniVisible: Boolean) {
    val panel = LocalPlayerPanel.current
    val hub = LocalAppGraph.current.player
    val state by hub.state.collectAsStateWithLifecycle()
    val track = state.current
    val isOpen by remember { derivedStateOf { panel.open.value > 0f } }
    // A text field left under the player (a search box, say) would keep its focus, and its cursor handle, which is a
    // popup of its own, would float over the player; so the field lets go (and the keyboard goes) as the player opens.
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(isOpen) { if (isOpen) focusManager.clearFocus() }
    LaunchedEffect(track == null) {
        if (track == null) {
            panel.page = null
            panel.queue.snapTo(0f)
            panel.open.snapTo(0f)
        }
    }
    val shown by animateFloatAsState(if (miniVisible || isOpen) 1f else 0f, Motion.effect(), label = "playerShown")
    if (track == null || slot == null || (shown == 0f && !miniVisible && !isOpen)) return
    PanelBody(slot, shown)
}

@Composable
private fun PanelBody(slot: Rect, shown: Float) {
    val panel = LocalPlayerPanel.current
    val graph = LocalAppGraph.current
    val hub = graph.player
    val actions = LocalActions.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val state by hub.state.collectAsStateWithLifecycle()
    val track = state.current ?: return
    val surface = MaterialTheme.colorScheme.surface
    // The Capsule, with a faint rim: the nearly opaque colour it has always had (a real background blur would need a
    // library), as it looks over the page's own background. The screens run on behind it, and the little it let through
    // showed their titles as a ghost behind the song's.
    val capsule = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f).compositeOver(surface)
    val rim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)

    // ---- the mini player's own gestures: skip sideways, close downwards ----
    val dx = remember { Animatable(0f) }
    val dy = remember { Animatable(0f) }
    val warpAmt = remember { Animatable(0f) }
    var warpDir by remember { mutableFloatStateOf(-1f) }
    val off = remember { Animatable(0f) }
    var gestureSwap by remember { mutableStateOf(false) }
    val skipAt = with(density) { 72.dp.toPx() }
    val vertAt = with(density) { 40.dp.toPx() }
    val width = slot.width.coerceAtLeast(1f)

    val repeatAll = state.repeatMode == Player.REPEAT_MODE_ALL
    // Which way this change goes, for skips made with buttons (the card slides that way).
    val forward = rememberSlidesForward(state)
    // Work out the neighbours' colours early so a swipe brings them in already coloured.
    LaunchedEffect(state.index, state.queue.size) {
        listOfNotNull(state.queue.getOrNull(state.index + 1), state.queue.getOrNull(state.index - 1))
            .forEach { SeedCache.seedFor(context, it.track) }
    }
    val canNext by rememberUpdatedState(state.index < state.queue.lastIndex || repeatAll)
    val canPrev by rememberUpdatedState(state.index > 0 || repeatAll)

    // The full player is built (invisibly) as soon as a finger touches the mini player, so a quick flick
    // doesn't stall while it's put together. It's let go again a moment after the player is back to the mini, or as soon
    // as the touch turns out to be a skip (kept, it was recomposed on every step of the colour fade, unseen).
    var warm by remember { mutableStateOf(false) }

    // Warp out in the direction of the swipe, change track, then warp the new card in from the other side.
    fun swipeTo(next: Boolean) {
        warm = false
        scope.launch {
            val dir = if (next) -1f else 1f
            warpDir = dir
            coroutineScope {
                launch { dx.animateTo(dir * width * 0.55f, tween(230, easing = FastOutLinearInEasing)) }
                warpAmt.animateTo(1f, tween(230, easing = FastOutLinearInEasing))
            }
            gestureSwap = true
            val old = hub.state.value.index
            if (next) hub.next() else hub.previousTrack()
            withTimeoutOrNull(700) { hub.state.first { it.index != old } }
            dx.snapTo(-dir * width * 0.55f)
            warpAmt.snapTo(1f)
            coroutineScope {
                launch { dx.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = 480f)) }
                warpAmt.animateTo(0f, spring(dampingRatio = 0.48f, stiffness = 440f))
            }
            gestureSwap = false
        }
    }

    // Swipe down: switch off like an old TV, then close.
    fun close() {
        scope.launch {
            launch { dy.animateTo(0f, Motion.spatial()) }
            off.animateTo(1f, tween(340, easing = FastOutLinearInEasing))
            hub.dismiss()
            actions.snack("Player closed", "Undo") { hub.undoDismiss() }
        }
    }

    fun settle() {
        scope.launch { dx.animateTo(0f, Motion.spatial()) }
        scope.launch { dy.animateTo(0f, Motion.spatial()) }
        scope.launch { warpAmt.animateTo(0f, spring(dampingRatio = 0.5f, stiffness = 500f)) }
    }

    // Screens inside the player go back by shrinking the player, closing the queue or closing the page.
    val playerActions = remember(actions) { actions.withBack { panel.collapse() } }
    val queueActions = remember(actions) { actions.withBack { panel.closeQueue() } }
    val pageActions = remember(actions) { actions.withBack { panel.closePage() } }

    val showMini by remember { derivedStateOf { panel.open.value < 0.35f } }
    // All the way open, the player hides the screen under it, and with it everything the ambient clock moves there (a
    // playing row's bars, Speed dial's): the clock stops until the player starts closing, or the queue (whose playing
    // row has bars) comes up. Each step would otherwise redraw the whole window, unseen.
    val hidesScreen by remember { derivedStateOf { panel.open.value >= 1f && panel.queue.value <= 0f } }
    AmbientClock.Cover(hidesScreen)
    val showFull by remember { derivedStateOf { warm || panel.open.value > 0f } }
    val closed by remember { derivedStateOf { panel.open.value == 0f && panel.open.targetValue == 0f } }
    LaunchedEffect(closed, warm) {
        if (closed && warm) {
            delay(1500)
            warm = false
        }
    }
    val morphing by remember { derivedStateOf { panel.open.value > 0f && panel.open.value < 1f } }
    var contentCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var bigArt by remember { mutableStateOf<Rect?>(null) }

    BackHandler(enabled = showFull) {
        when {
            panel.page != null -> panel.closePage()
            panel.queue.value > 0f -> panel.closeQueue()
            else -> panel.collapse()
        }
    }

    // The player sits outside the app's Scaffold, so give it the theme's text colour itself: screens inside it
    // (the queue, sound, lyrics) would otherwise fall back to black, unreadable in dark mode.
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val covered by remember { derivedStateOf { panel.playerCovered } }
    // Whether any of the full player shows (open, or opening or closing).
    val playerShowing by remember { derivedStateOf { panel.open.value > 0f } }
    val fullBleed = settings.playerLayout == app.bobbee.music.data.PlayerLayout.FullBleed
    val roundMini = settings.miniArtwork == app.bobbee.music.data.MiniArtwork.Glow
    // The artwork's turn: every frame while the full player shows; with the player closed, in steps for the mini
    // player's Spinning artwork, or not at all when the mini player's round Glow artwork doesn't show it. Covered by the
    // queue or a page, it rests too.
    val artShape = rememberPlayerArtShape(
        settings.artShape, state.playWhenReady,
        resting = covered || (!playerShowing && roundMini),
        stepped = !playerShowing,
    )
    // Immersive's artwork settles back a little while paused. The full player and the artwork travelling into it
    // share this one value, so the travelling artwork lands exactly where the real one is.
    val artScale = animateFloatAsState(
        if (state.playWhenReady || fullBleed) 1f else PausedArtScale,
        spring(dampingRatio = 0.6f, stiffness = 170f),
        label = "artScale",
    )
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface, LocalPlayerArtShape provides artShape) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val screenW = constraints.maxWidth.toFloat()
            val screenH = constraints.maxHeight.toFloat()
            SideEffect {
                panel.openTravel = slot.top.coerceAtLeast(1f)
                panel.queueTravel = screenH
                panel.flingVelocity = with(density) { 150.dp.toPx() }
            }
            // The card's bounds: the mini player's slot at 0, the whole screen at 1.
            fun bounds(p: Float) = Rect(lerp(slot.left, 0f, p), lerp(slot.top, 0f, p), lerp(slot.right, screenW, p), lerp(slot.bottom, screenH, p))
            val miniArt = with(density) { Rect(Offset(MiniArtStart.toPx(), ((MiniHeight - MiniArtSize) / 2).toPx()), Size(MiniArtSize.toPx(), MiniArtSize.toPx())) }
            val pill = with(density) { (MiniHeight / 2).toPx() }
            // Wide windows lay the player out as Immersive whatever the setting (see [NowPlayingScreen]).
            val sideways = maxWidth > maxHeight && maxWidth >= 600.dp
            val travel = remember(panel, slot, screenW, screenH, miniArt, roundMini, fullBleed, sideways) {
                ArtTravel(
                    panel, slot, Size(screenW, screenH), miniArt,
                    resting = { bigArt }, settled = { artScale.value }, fromRound = roundMini, bleeds = fullBleed && !sideways,
                )
            }
            val shadowPaint = remember {
                android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.Black.toArgb()
                    maskFilter = BlurMaskFilter(with(density) { 22.dp.toPx() }, BlurMaskFilter.Blur.NORMAL)
                }
            }
            val shadowPath = remember { Path() }
            // On the way (Android 12 and up) the Capsule's shadow is blurred as a layer, not as a mask: the GPU keeps a
            // blurred mask for every size it's drawn at (about 80 MB over one close), while a layer's room only grows
            // in steps and is used again. The layer is made at a quarter of the size and drawn four times larger, with
            // a blur a quarter as wide: on screen it's the same blur, from a sixteenth of the pixels.
            val shadowLayer = rememberGraphicsLayer()
            val shadowBlur = remember(density) {
                val sigma = 0.57735f * with(density) { 22.dp.toPx() } + 0.5f
                ((sigma / ShadowScale - 0.5f) / 0.57735f).let { BlurEffect(it, it, TileMode.Decal) }
            }

            Box(
                Modifier
                    .offset {
                        val b = bounds(panel.open.value)
                        IntOffset(b.left.roundToInt(), b.top.roundToInt())
                    }
                    .layout { m, _ ->
                        val b = bounds(panel.open.value)
                        val w = b.width.roundToInt().coerceAtLeast(0)
                        val h = b.height.roundToInt().coerceAtLeast(0)
                        val placeable = m.measure(Constraints.fixed(w, h))
                        layout(w, h) { placeable.place(0, 0) }
                    }
                    // The mini player's swipes move, tilt and warp the whole card; it fades in and out with the page.
                    .graphicsLayer {
                        translationX = dx.value
                        rotationZ = dx.value / 140f
                        val down = dy.value.coerceAtLeast(0f)
                        translationY = down * 0.6f + (1f - shown) * 96.dp.toPx()
                        val s = 1f - (down / (vertAt * 30f)).coerceAtMost(0.06f)
                        scaleX = s
                        scaleY = s
                        alpha = (1f - down / (vertAt * 6f)).coerceIn(0f, 1f) * shown
                        with(Warp) {
                            warp(warpAmt.value, warpDir)
                            switchOff(off.value)
                        }
                    }
                    // A soft shadow below lifts the Capsule off the page; it fades as the player opens. While it's the
                    // Capsule it's kept in a layer of its own, so its swipes only move it (see [keptShadow]); on the way,
                    // where its size and corners change every frame anyway, it's blurred again each frame (see shadowLayer).
                    .keptShadow(
                        extent = { box ->
                            val reach = blurReach(22.dp.toPx())
                            val down = 10.dp.toPx()
                            Rect(-reach, down - reach, box.width + reach, box.height + down + reach)
                        },
                        kept = { panel.open.value == 0f },
                    ) { box ->
                        val p = panel.open.value
                        val a = 0.28f * (1f - p * 4f).coerceIn(0f, 1f)
                        if (a > 0f) {
                            shadowPath.reset()
                            shadowPath.addOutline(RoundedCornerShape(lerp(pill, 0f, p)).createOutline(box, layoutDirection, this))
                            if (p > 0f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                                drawContext.canvas.nativeCanvas.isHardwareAccelerated
                            ) {
                                // Room for the blur all round, so none of it is cut off.
                                val room = ceil(blurReach(22.dp.toPx()) / ShadowScale).toInt()
                                val w = ceil(box.width / ShadowScale).toInt() + room * 2
                                val h = ceil(box.height / ShadowScale).toInt() + room * 2
                                shadowLayer.renderEffect = shadowBlur
                                shadowLayer.alpha = a
                                shadowLayer.pivotOffset = Offset.Zero
                                shadowLayer.scaleX = ShadowScale
                                shadowLayer.scaleY = ShadowScale
                                shadowLayer.record(this, layoutDirection, IntSize(w, h)) {
                                    translate(room.toFloat(), room.toFloat()) {
                                        scale(1f / ShadowScale, pivot = Offset.Zero) { drawPath(shadowPath, Color.Black) }
                                    }
                                }
                                val edge = (room * ShadowScale).toInt()
                                shadowLayer.topLeft = IntOffset(-edge, 10.dp.roundToPx() - edge)
                                drawLayer(shadowLayer)
                            } else {
                                shadowPaint.alpha = (255 * a).toInt()
                                shadowPath.translate(Offset(0f, 10.dp.toPx()))
                                drawIntoCanvas { it.nativeCanvas.drawPath(shadowPath.asAndroidPath(), shadowPaint) }
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        // Not for taps on the play and next buttons (on the right): building the full player there
                        // cost every skip a recomposition of the whole player. A drag from them still warms it.
                        val buttons = 130.dp.toPx()
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (panel.open.value > 0f || down.position.x < size.width - buttons) warm = true
                        }
                    }
                    .pointerInput(Unit) {
                        var axis = 0 // 0 undecided, 1 sideways, 2 up/down
                        var total = Offset.Zero
                        var armed = false
                        var active = false
                        val speed = DragSpeed()
                        detectDragGestures(
                            onDragStart = {
                                warm = true
                                axis = 0
                                total = Offset.Zero
                                armed = false
                                speed.reset()
                                // Only the mini player handles drags here; the full player has its own.
                                active = panel.open.value == 0f
                            },
                            onDragEnd = {
                                if (!active) return@detectDragGestures
                                val x = dx.value
                                when {
                                    axis == 1 && x < -skipAt && canNext -> swipeTo(next = true)
                                    axis == 1 && x > skipAt && canPrev -> swipeTo(next = false)
                                    axis == 2 && panel.open.value > 0f -> panel.settleOpen(speed.velocity())
                                    axis == 2 && dy.value > vertAt -> close()
                                    else -> settle()
                                }
                            },
                            onDragCancel = {
                                if (!active) return@detectDragGestures
                                settle()
                                if (panel.open.value > 0f) panel.settleOpen(0f)
                            },
                        ) { change, drag ->
                            if (!active) return@detectDragGestures
                            speed.add(change, total.y, drag.y)
                            total += drag
                            if (axis == 0 && total.getDistance() > 12f) axis = if (abs(total.x) > abs(total.y)) 1 else 2
                            change.consume()
                            when (axis) {
                                1 -> {
                                    // Resist when there's nothing to skip to in that direction.
                                    val blocked = (dx.value + drag.x < 0 && !canNext) || (dx.value + drag.x > 0 && !canPrev)
                                    val nx = dx.value + drag.x * if (blocked) 0.25f else 1f
                                    if (nx != 0f) warpDir = sign(nx)
                                    scope.launch {
                                        dx.snapTo(nx)
                                        // A little elastic stretch while pulling, before it lets go and warps.
                                        warpAmt.snapTo((abs(nx) / width * 0.5f).coerceAtMost(if (blocked) 0.06f else 0.22f))
                                    }
                                }
                                2 -> {
                                    // Up grows the player under your finger; down pulls the mini player away to close it.
                                    if (panel.open.value == 0f && dy.value + drag.y > 0f) {
                                        scope.launch { dy.snapTo(dy.value + drag.y) }
                                    } else {
                                        if (dy.value != 0f) scope.launch { dy.snapTo(0f) }
                                        panel.dragOpen(drag.y)
                                    }
                                }
                            }
                            val now = (axis == 1 && abs(dx.value) > skipAt && (if (dx.value < 0) canNext else canPrev)) ||
                                (axis == 2 && dy.value > vertAt)
                            if (now != armed) {
                                armed = now
                                if (now) haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                            }
                        }
                    }
                    // Changes inside the card (the glow breathing, the artwork turning) redraw only the card, not the
                    // page behind it. A little room past its edges keeps them smooth while a swipe tilts it.
                    .damageClip(outset = 1.dp)
                    // The card: a pill while it's the Capsule, square edges once it fills the screen.
                    .graphicsLayer {
                        shape = RoundedCornerShape(lerp(pill, 0f, panel.open.value))
                        clip = true
                    }
                    .drawBehind {
                        val p = panel.open.value
                        drawRect(androidx.compose.ui.graphics.lerp(capsule, surface, (p / 0.3f).coerceIn(0f, 1f)))
                        val a = (1f - p * 6f).coerceIn(0f, 1f)
                        if (a > 0f) {
                            val w = 1f
                            drawRoundRect(
                                rim,
                                topLeft = Offset(w / 2f, w / 2f),
                                size = Size(size.width - w, size.height - w),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(lerp(pill, 0f, p) - w / 2f),
                                style = androidx.compose.ui.graphics.drawscope.Stroke(w),
                                alpha = a,
                            )
                        }
                    }
                    .semantics {
                        if (!showFull) {
                            contentDescription = "Now playing: ${track.title} by ${track.artist}"
                            customActions = listOf(
                                CustomAccessibilityAction("Open player") { panel.expand(); true },
                                CustomAccessibilityAction("Previous track") { hub.previousTrack(); true },
                                CustomAccessibilityAction("Next track") { hub.next(); true },
                                CustomAccessibilityAction("Close player") { close(); true },
                            )
                        }
                    },
            ) {
                // The full player, laid out at full size from the card's top edge, so it rises with the card.
                if (showFull) {
                    val fullW = with(density) { screenW.toDp() }
                    val fullH = with(density) { screenH.toDp() }
                    Box(
                        Modifier
                            .wrapContentSize(Alignment.TopCenter, unbounded = true)
                            .requiredSize(fullW, fullH)
                            .onGloballyPositioned { contentCoords = it }
                            .graphicsLayer { alpha = travel.playerAlpha() },
                    ) {
                        CompositionLocalProvider(LocalActions provides playerActions) {
                            // The player sinks back a little as the queue comes up over it.
                            Box(
                                Modifier.graphicsLayer {
                                    val q = panel.queue.value
                                    val s = 1f - 0.06f * q
                                    scaleX = s
                                    scaleY = s
                                    alpha = 1f - 0.5f * q
                                },
                            ) {
                                NowPlayingScreen(
                                    artModifier = Modifier.onGloballyPositioned { c -> contentCoords?.let { bigArt = it.localBoundingBoxOf(c) } },
                                    travel = travel,
                                )
                            }
                        }
                        CompositionLocalProvider(LocalActions provides queueActions) { QueueSheet() }
                        CompositionLocalProvider(LocalActions provides pageActions) { PlayerPages() }
                    }
                }

                // The mini player fades out as the full player grows in. It sits above the full player, which is
                // built early and could otherwise catch the mini player's taps while still invisible.
                if (showMini) {
                    // As big as the card, so fading doesn't cut the glow off in a line at the mini player's own height as
                    // the card grows.
                    Box(Modifier.fillMaxSize().graphicsLayer { alpha = (1f - panel.open.value / 0.14f).coerceIn(0f, 1f) }) {
                        AnimatedContent(
                            targetState = track,
                            contentKey = { it.path to state.index },
                            transitionSpec = {
                                // The card itself is what clips (it can be taller than this while it opens).
                                val unclipped = androidx.compose.animation.SizeTransform(clip = false)
                                if (gestureSwap) {
                                    EnterTransition.None togetherWith ExitTransition.None using unclipped
                                } else {
                                    Motion.cardChange(forward) using unclipped
                                }
                            },
                            label = "miniCard",
                        ) { t ->
                            MiniCard(
                                track = t,
                                playing = state.playWhenReady,
                                artStyle = settings.miniArtwork,
                                ring = settings.miniSeekbar == app.bobbee.music.data.MiniSeekbar.Ring,
                                artAlpha = { if (panel.open.value > 0f && bigArt != null) 0f else 1f },
                                onOpen = { panel.expand() },
                                onToggle = { hub.togglePlay() },
                                onNext = { if (canNext) hub.next() },
                            )
                        }
                    }
                }

                // The artwork travelling between the thumbnail and the full player's artwork. From the round Glow
                // artwork it changes into the player's shape on the way; into Full-bleed it opens out into a rectangle.
                val target = bigArt
                if (morphing && target != null) TravellingArt(travel, target, track, forward, roundMini, artShape)
            }

            // The Wave seek pill floats above the Capsule, apart from it, and fades with it as the player opens.
            val wavePill by remember { derivedStateOf { panel.open.value < 0.14f } }
            if (settings.miniSeekbar == app.bobbee.music.data.MiniSeekbar.Wave && wavePill) {
                WaveSeekPill(
                    Modifier
                        .offset { IntOffset(slot.left.roundToInt(), (slot.top - WavePillSpace.toPx()).roundToInt()) }
                        .layout { m, _ ->
                            val placeable = m.measure(Constraints.fixedWidth(slot.width.roundToInt()))
                            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                        }
                        .graphicsLayer {
                            val down = dy.value.coerceAtLeast(0f)
                            translationY = (1f - shown) * 96.dp.toPx()
                            alpha = (1f - panel.open.value / 0.14f).coerceIn(0f, 1f) * (1f - down / (vertAt * 6f)).coerceIn(0f, 1f) * shown
                        },
                )
            }
        }
    }
}

/**
 * The queue, rising over the full player. Drag its top down (or pull the list down from the top) to send it back;
 * dragging up anywhere on it while it's part-way brings it the rest of the way.
 */
@Composable
private fun QueueSheet() {
    val panel = LocalPlayerPanel.current
    val showQueue by remember { derivedStateOf { panel.queue.value > 0f } }
    if (!showQueue) return
    val nested = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                // Pushing the list up while the sheet is part-way opens the sheet first.
                if (available.y < 0f && panel.queue.value < 1f) {
                    panel.dragQueue(available.y)
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                // Pulling down past the top of the list brings the sheet down with it.
                if (available.y > 0f && source == NestedScrollSource.UserInput) {
                    panel.dragQueue(available.y)
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                val q = panel.queue.value
                if (q > 0f && q < 1f) {
                    panel.settleQueue(available.y)
                    return available
                }
                return Velocity.Zero
            }
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { translationY = (1f - panel.queue.value) * size.height }
            .pointerInput(Unit) {
                var total = 0f
                val speed = DragSpeed()
                detectVerticalDragGestures(
                    onDragStart = {
                        total = 0f
                        speed.reset()
                    },
                    onDragEnd = { panel.settleQueue(speed.velocity()) },
                    onDragCancel = { panel.settleQueue(0f) },
                ) { change, drag ->
                    change.consume()
                    speed.add(change, total, drag)
                    total += drag
                    panel.dragQueue(drag)
                }
            }
            .nestedScroll(nested)
            .graphicsLayer {
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
                clip = true
            },
    ) {
        VelvetBackdrop(Modifier.matchParentSize())
        QueueScreen()
    }
}

/**
 * Lyrics and Sound open inside the full player, over it, as a container transform: the page grows out of the icon
 * that opened it (starting as a raised surface, with its content fading in over the second half) and shrinks back
 * into it on close. A back swipe shrinks it toward the button as the finger moves. With reduced motion
 * (Performance, or Android's Remove animations) it simply fades.
 */
@Composable
private fun PlayerPages() {
    val panel = LocalPlayerPanel.current
    val page = panel.page ?: return
    val reduced = app.bobbee.music.ui.theme.LocalLook.current.motion == app.bobbee.music.data.MotionStyle.Reduced
    // All the way open, the page hides everything the ambient clock moves, so it stops until the page starts closing.
    val hides by remember { androidx.compose.runtime.derivedStateOf { panel.open.value >= 1f && panel.pageProgress.value >= 1f } }
    AmbientClock.Cover(hides)
    val raised = MaterialTheme.colorScheme.surfaceContainerHighest
    val surface = MaterialTheme.colorScheme.surface
    var origin by remember { mutableStateOf(Offset.Zero) }

    androidx.activity.compose.PredictiveBackHandler(enabled = true) { events ->
        try {
            events.collect { e -> panel.backProgress(e.progress) }
            panel.closePage()
        } catch (_: kotlin.coroutines.cancellation.CancellationException) {
            panel.backCancelled()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { origin = it.positionInWindow() }
            .graphicsLayer {
                val p = panel.pageProgress.value
                if (reduced) {
                    alpha = p.coerceIn(0f, 1f)
                    return@graphicsLayer
                }
                val full = Rect(Offset.Zero, size)
                // The button's bounds in this box, or a slightly smaller page in the middle when there's no button.
                val from = panel.pageOrigin?.translate(-origin)
                    ?: Rect(full.center, 0f).inflate(minOf(size.width, size.height) * 0.4f)
                val r = Rect(
                    lerp(from.left, full.left, p), lerp(from.top, full.top, p),
                    lerp(from.right, full.right, p), lerp(from.bottom, full.bottom, p),
                )
                val radius = lerp(from.minDimension / 2f, 0f, p.coerceIn(0f, 1f))
                shape = object : androidx.compose.ui.graphics.Shape {
                    override fun createOutline(size: Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: androidx.compose.ui.unit.Density) =
                        androidx.compose.ui.graphics.Outline.Rounded(androidx.compose.ui.geometry.RoundRect(r, androidx.compose.ui.geometry.CornerRadius(radius)))
                }
                clip = true
            },
    ) {
        // The container: a raised surface at the icon, turning into the page's as it grows.
        if (!reduced) {
            Spacer(
                Modifier.matchParentSize().drawBehind {
                    val p = panel.pageProgress.value
                    val t = (p / 0.6f).coerceIn(0f, 1f)
                    // Right at the button it fades, so the button shows through as the page arrives from or returns into it.
                    val a = (p / 0.15f).coerceIn(0f, 1f)
                    drawRect(androidx.compose.ui.graphics.lerp(raised, surface, t), alpha = a)
                },
            )
        }
        // The page itself, arriving over the second half (and leaving over the first half of closing).
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                if (reduced) return@graphicsLayer
                val p = panel.pageProgress.value
                alpha = ((p - 0.35f) / 0.55f).coerceIn(0f, 1f)
                val s = lerp(0.94f, 1f, p.coerceIn(0f, 1f))
                scaleX = s
                scaleY = s
            },
        ) {
            VelvetBackdrop(Modifier.matchParentSize())
            when (page) {
                PlayerPage.Lyrics -> LyricsScreen()
                PlayerPage.Sound -> SoundScreen()
            }
        }
    }
}

/** How much smaller the Capsule's shadow on the way is made than it's drawn (see the shadow in [PanelBody]). */
private const val ShadowScale = 4f
