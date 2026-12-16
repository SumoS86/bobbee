@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.bobbee.music.ui.components

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.bobbee.music.data.formatDuration
import kotlin.math.roundToInt

/**
 * The player's seekbar. At rest it's a thin straight line, the played part in [color] and the rest in [trackColor], with
 * no thumb and nothing moving. A finger on it springs it open to the look chosen in Settings › Seekbar (Wavy waves,
 * drifting while playing; Straight is flat; Thick is thick) with a thumb that grows while dragging, and half a second
 * after the finger lifts it springs shut again. Wavy is also open, its wave drifting every frame, the whole time a song
 * plays, and shuts as soon as it's paused. Tap or drag to seek; the touch area is 48 dp tall either way.
 *
 * It reads [position] only while drawing, so nothing around it recomposes for it, and at rest it redraws only when the
 * played part has grown by a whole pixel (a few times a second), not every frame.
 */
@Composable
fun WavySeekbar(
    position: androidx.compose.runtime.State<Long>,
    durationMs: Long,
    playing: Boolean,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    /** Holds the wave still while the seekbar can't be seen. */
    resting: Boolean = false,
    /** Where a drag would seek to (null when not dragging), for a time display that follows the finger. */
    onDragging: (Long?) -> Unit = {},
    /**
     * Redrawn by itself, so that a change counts only as the seekbar's own rectangle ([drawAlone]). Off, it's a layer
     * of its own whose change counts as the whole window, which is cheaper beside something that changes every frame
     * in another place (see the full player's).
     */
    alone: Boolean = true,
) {
    val style = app.bobbee.music.ui.theme.LocalAppGraph.current.settings.settings.collectAsStateWithLifecycle().value.playerSeekbar
    val density = LocalDensity.current
    val bar = remember(position) { SeekbarDraw(position) }
    bar.durationMs = durationMs
    bar.color = color
    bar.trackColor = trackColor
    bar.openStroke = with(density) { (if (style == app.bobbee.music.data.SeekbarStyle.Thick) 8.dp else 4.dp).toPx() }
    bar.restStroke = with(density) { SEEK_REST_STROKE.toPx() }
    val thick = style == app.bobbee.music.data.SeekbarStyle.Thick
    val dragging by remember(bar) { androidx.compose.runtime.derivedStateOf { bar.drag != null } }
    val held by remember(bar) { androidx.compose.runtime.derivedStateOf { bar.held } }
    // Open under a finger; Wavy is open while a song plays, too.
    val expanded = held || (playing && style == app.bobbee.music.data.SeekbarStyle.Wavy)
    // The thumb grows while dragging so it's easy to see under a finger (read while drawing, as it springs).
    bar.thumbW = androidx.compose.animation.core.animateDpAsState(
        if (dragging) 6.dp + (if (thick) 2.dp else 0.dp) else if (thick) 6.dp else 4.dp, Motion.spatial(), label = "thumbW",
    )
    bar.thumbH = androidx.compose.animation.core.animateDpAsState(if (dragging) 42.dp else 30.dp, Motion.spatial(), label = "thumbH")
    // Open, the wavy style shows its wave, drifting every frame while playing (as in 0.12); shut, there's no wave at all.
    bar.wave = rememberWave(expanded && style == app.bobbee.music.data.SeekbarStyle.Wavy, resting = resting, drift = playing)
    val openSpec = Motion.spatial<Float>()
    LaunchedEffect(bar, expanded) {
        if (expanded) {
            bar.open.animateTo(1f, openSpec)
        } else {
            // It stays open a moment after a finger lifts; paused, it shuts at once.
            val wait = SEEK_CLOSE_DELAY_MS - (android.os.SystemClock.uptimeMillis() - bar.releasedAt)
            if (wait > 0) kotlinx.coroutines.delay(wait)
            bar.open.animateTo(0f, openSpec)
        }
    }
    val draggingNow by rememberUpdatedState(onDragging)
    val seekNow by rememberUpdatedState(onSeek)
    // Announced once a second, as the time under it changes, rather than at every position update.
    val second by remember(bar) { androidx.compose.runtime.derivedStateOf { position.value / 1000 } }
    val announced = if (durationMs > 0) (second * 1000).coerceAtMost(durationMs) else 0L

    Box(
        modifier
            .fillMaxWidth()
            .height(48.dp)
            .onSizeChanged { bar.width = it.width }
            // Any finger on it opens it, whether it goes on to tap, drag or nothing; this only watches, the gestures
            // below still get every event.
            .pointerInput(bar) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    bar.held = true
                    do {
                        val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Final)
                    } while (e.changes.any { it.pressed })
                    bar.releasedAt = android.os.SystemClock.uptimeMillis()
                    bar.held = false
                }
            }
            .pointerInput(bar) {
                detectTapGestures { o -> if (bar.durationMs > 0) seekNow((o.x / size.width * bar.durationMs).toLong()) }
            }
            .pointerInput(bar) {
                fun at(x: Float) = (x / size.width).coerceIn(0f, 1f)
                detectHorizontalDragGestures(
                    onDragStart = { o ->
                        bar.drag = at(o.x)
                        draggingNow((at(o.x) * bar.durationMs).toLong())
                    },
                    onDragEnd = {
                        bar.drag?.let { if (bar.durationMs > 0) seekNow((it * bar.durationMs).toLong()) }
                        bar.drag = null
                        draggingNow(null)
                    },
                    onDragCancel = {
                        bar.drag = null
                        draggingNow(null)
                    },
                ) { change, _ ->
                    change.consume()
                    bar.drag = at(change.position.x)
                    draggingNow((at(change.position.x) * bar.durationMs).toLong())
                }
            }
            .semantics {
                contentDescription = "Seek"
                stateDescription = "${formatDuration(announced)} of ${formatDuration(durationMs)}"
                progressBarRangeInfo = ProgressBarRangeInfo(if (durationMs > 0) announced.toFloat() / durationMs else 0f, 0f..1f)
                setProgress { v ->
                    seekNow((v.coerceIn(0f, 1f) * durationMs).toLong())
                    true
                }
            }
            // Redrawn by itself ([drawAlone]): as the song plays, and every frame while it's open and the wave drifts,
            // that redraws just the seekbar, not the player or the window around it. Or a layer of its own (beside the
            // full player's turning artwork): then each change records the window again (a little), and counts as all
            // of it.
            .then(if (alone) Modifier.drawAlone(outset = 1.dp, onDraw = bar.onDraw) else Modifier.graphicsLayer().drawBehind(bar.onDraw)),
    )
}

/** How thick the seekbar's line is at rest. */
internal val SEEK_REST_STROKE = 3.dp

/** How long the seekbar stays open after the finger lifts. */
internal const val SEEK_CLOSE_DELAY_MS = 500L

/**
 * What [WavySeekbar] draws from, all read while drawing: the composable sets the plain values each time it composes
 * (writing the same value again changes nothing), and the drawing reads only what it needs, so at rest a redraw comes
 * only from [restPx].
 */
@androidx.compose.runtime.Stable
internal class SeekbarDraw(private val position: androidx.compose.runtime.State<Long>) {
    var durationMs by androidx.compose.runtime.mutableLongStateOf(0L)
    var width by androidx.compose.runtime.mutableIntStateOf(0)
    /** Where the finger is while dragging, 0..1; null otherwise. */
    var drag by mutableStateOf<Float?>(null)
    /** A finger is on it. */
    var held by mutableStateOf(false)
    /** When (uptime) the last finger lifted. */
    var releasedAt = 0L
    /** 0 shut (the thin line) to 1 open (the chosen style); springs, and may overshoot a little. */
    val open = androidx.compose.animation.core.Animatable(0f)
    var color by mutableStateOf(Color.Unspecified)
    var trackColor by mutableStateOf(Color.Unspecified)
    var restStroke by androidx.compose.runtime.mutableFloatStateOf(1f)
    var openStroke by androidx.compose.runtime.mutableFloatStateOf(1f)
    var thumbW: androidx.compose.runtime.State<Dp> = mutableStateOf(0.dp)
    var thumbH: androidx.compose.runtime.State<Dp> = mutableStateOf(0.dp)
    var wave: WaveMotion? = null

    /** The played part's length in whole pixels: it changes only when the line would look different. */
    val restPx = androidx.compose.runtime.derivedStateOf {
        val d = durationMs
        val w = width
        if (d <= 0 || w <= 0) 0 else (w * (position.value.toFloat() / d).coerceIn(0f, 1f)).toInt()
    }

    val onDraw: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit = {
        val o = open.value.coerceAtLeast(0f)
        val finger = drag
        val fraction = when {
            finger != null -> finger
            // Open, it follows the position exactly (it's redrawing every frame anyway while the wave drifts).
            o > 0f -> if (durationMs > 0) (position.value.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
            else -> if (size.width > 0f) restPx.value / size.width else 0f
        }
        drawSeekbar(
            wave = wave, fraction = fraction, open = o, color = color, trackColor = trackColor,
            restStroke = restStroke, openStroke = openStroke, thumbW = thumbW.value.toPx(), thumbH = thumbH.value.toPx(),
        )
    }
}

/**
 * Draws the seekbar played up to [fraction], [open] of the way from the thin resting line (straight, no gap, no end dot,
 * no thumb) to the full look: [openStroke] thick, waving as far as [wave] is up, a gap after the playhead, a dot at the
 * end and the thumb.
 */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSeekbar(
    wave: WaveMotion?,
    fraction: Float,
    open: Float,
    color: Color,
    trackColor: Color,
    restStroke: Float,
    openStroke: Float,
    thumbW: Float,
    thumbH: Float,
) {
    val stroke = restStroke + (openStroke - restStroke) * open
    val half = stroke / 2f
    if (size.width <= stroke) return
    val cy = size.height / 2f
    val end = size.width - half
    val head = (size.width * fraction).coerceIn(half, end)
    val amp = if (wave != null) wave.maxAmplitude * wave.amplitude.value * open.coerceIn(0f, 1f) else 0f
    if (fraction > 0f) {
        if (amp > 0.01f && wave != null) {
            val path = wave.path
            path.reset()
            val shift = wave.shift.value
            val k = 2f * Math.PI.toFloat() / wave.wavelength
            var x = half
            path.moveTo(x, cy + amp * kotlin.math.sin((x - shift) * k))
            while (x < head) {
                x = (x + 2f).coerceAtMost(head)
                path.lineTo(x, cy + amp * kotlin.math.sin((x - shift) * k))
            }
            drawPath(path, color, style = Stroke(width = stroke, cap = StrokeCap.Round))
        } else {
            drawLine(color, Offset(half, cy), Offset(head, cy), strokeWidth = stroke, cap = StrokeCap.Round)
        }
    }
    // The rest of the track: straight on from the playhead at rest, after a gap once open.
    val gap = (wave?.gap ?: 10.dp.toPx()) * open.coerceIn(0f, 1f)
    val trackStart = if (fraction > 0f) head + gap else half
    if (trackStart < end) drawLine(trackColor, Offset(trackStart, cy), Offset(end, cy), strokeWidth = stroke, cap = StrokeCap.Round)
    if (open > 0.01f) {
        val a = open.coerceIn(0f, 1f)
        drawCircle(color, radius = half, center = Offset(end, cy), alpha = a)
        val w = thumbW * a
        val h = thumbH * open
        val left = (head - w / 2f).coerceIn(0f, (size.width - w).coerceAtLeast(0f))
        drawRoundRect(
            color,
            topLeft = Offset(left, cy - h / 2f),
            size = androidx.compose.ui.geometry.Size(w, h),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(w / 2f, w / 2f),
        )
    }
}

/** The moving parts of a wave line: how high it is (it flattens when paused) and how far it has drifted. Read them while drawing. */
@androidx.compose.runtime.Stable
internal class WaveMotion(
    val amplitude: androidx.compose.runtime.State<Float>,
    val shift: androidx.compose.runtime.State<Float>,
    val wavelength: Float,
    val maxAmplitude: Float,
    val gap: Float,
) {
    val path = Path()
}

/**
 * The wave's motion while [waving]: its height eases up and down, and it drifts every frame, or every [stepMs] when
 * given (for small waves left playing on screen, so they don't keep it redrawing at full rate). The drift is one of
 * the effects that can be switched off (the wave then holds still), and only runs while the wave is up, [drift] (the
 * seekbar's wave stands still while paused) and it isn't [resting] (out of sight).
 */
@Composable
internal fun rememberWave(waving: Boolean, stepMs: Long = 0L, resting: Boolean = false, drift: Boolean = true): WaveMotion {
    val density = LocalDensity.current
    val wavelength = with(density) { 30.dp.toPx() }
    val amplitude = androidx.compose.animation.core.animateFloatAsState(if (waving) 1f else 0f, Motion.effect(), label = "waveAmp")
    val shift = remember { mutableFloatStateOf(0f) }
    val drifting = waving && drift && !resting && app.bobbee.music.ui.theme.LocalLook.current.waveAnimation
    val step by androidx.compose.runtime.rememberUpdatedState(stepMs)
    LaunchedEffect(drifting) {
        if (!drifting) return@LaunchedEffect
        val speed = wavelength / 2f // px per second
        var last = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                shift.floatValue = (shift.floatValue + (now - last) / 1_000_000_000f * speed) % wavelength
                last = now
            }
            if (step > 0) kotlinx.coroutines.delay(step)
        }
    }
    return remember(density) {
        with(density) { WaveMotion(amplitude, shift, wavelength, 3.5.dp.toPx(), 10.dp.toPx()) }
    }
}

/** Draws the wave line of [wave] across this scope's width, played up to [fraction]. */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawWave(
    wave: WaveMotion,
    fraction: Float,
    color: Color,
    trackColor: Color,
    stroke: Stroke,
    endDot: Color = color,
) {
    val half = stroke.width / 2f
    // Not laid out yet (or squeezed to nothing): there's no line to draw.
    if (size.width <= stroke.width) return
    val cy = size.height / 2f
    val end = size.width - half
    val head = (size.width * fraction).coerceIn(half, end)
    // The played part, ending exactly at the playhead (the thumb sits over its end).
    if (fraction > 0f) {
        val path = wave.path
        path.reset()
        val amp = wave.maxAmplitude * wave.amplitude.value
        val shift = wave.shift.value
        val k = 2f * Math.PI.toFloat() / wave.wavelength
        var x = half
        path.moveTo(x, cy + amp * kotlin.math.sin((x - shift) * k))
        while (x < head) {
            x = (x + 2f).coerceAtMost(head)
            path.lineTo(x, cy + amp * kotlin.math.sin((x - shift) * k))
        }
        drawPath(path, color, style = stroke)
    }
    // The rest of the track, after a gap, with a dot marking the end.
    val trackStart = head + wave.gap
    if (trackStart < end) drawLine(trackColor, Offset(trackStart, cy), Offset(end, cy), strokeWidth = stroke.width, cap = StrokeCap.Round)
    drawCircle(endDot, radius = half, center = Offset(end, cy))
}

/** Elapsed / total time row under a seekbar, or elapsed / time left with [timeLeft]. */
@Composable
fun TimeRow(positionMs: Long, durationMs: Long, modifier: Modifier = Modifier, timeLeft: Boolean = false) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        // The file can run a few ms past its stated length; don't show 0:40 of 0:39.
        val shown = if (durationMs > 0) positionMs.coerceAtMost(durationMs) else positionMs
        Text(formatDuration(shown), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            if (timeLeft && durationMs > 0) "−" + formatDuration((durationMs - shown).coerceAtLeast(0)) else formatDuration(durationMs),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Connected button group (single choice). The selected button rounds fully, the others stay squarer. */
@Composable
fun <T> ConnectedChoice(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    icon: (@Composable (T) -> Unit)? = null,
    /** Size each button to its label (with tighter padding) instead of sharing the width equally, for uneven labels. */
    fitLabels: Boolean = false,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { i, opt ->
            val shapes = when (i) {
                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
            }
            val colors = ToggleButtonDefaults.colors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
                if (icon != null) {
                    icon(opt)
                    androidx.compose.foundation.layout.Spacer(Modifier.width(6.dp))
                }
                Text(label(opt), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (fitLabels) {
                ToggleButton(
                    checked = opt == selected,
                    onCheckedChange = { onSelect(opt) },
                    shapes = shapes,
                    colors = colors,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.weight(label(opt).length + 3f),
                    content = content,
                )
            } else {
                ToggleButton(
                    checked = opt == selected,
                    onCheckedChange = { onSelect(opt) },
                    shapes = shapes,
                    colors = colors,
                    modifier = Modifier.weight(1f),
                    content = content,
                )
            }
        }
    }
}

/** The bars standing still, for when the playing-bars animation is off. */
@Composable
private fun StillBars(color: Color, modifier: Modifier) {
    Row(modifier.size(16.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
        listOf(0.55f, 1f, 0.75f).forEach { h ->
            Box(Modifier.weight(1f).fillMaxHeight(h).clip(RoundedCornerShape(2.dp)).background(color))
        }
    }
}

/**
 * Little animated equaliser bars marking the playing row. They read the time only while drawing, and the time steps
 * about 30 times a second ([AmbientClock], in step with the mini player's other motions): the bars move slowly enough
 * that it looks the same, and a playing row doesn't keep the screen redrawing (and the row recomposing) every frame.
 * They redraw by themselves ([drawAlone]), so a step redraws just the bars, not the row or the window around them.
 */
@Composable
fun EqBars(color: Color, modifier: Modifier = Modifier, playing: Boolean = true) {
    if (!app.bobbee.music.ui.theme.LocalLook.current.playingBars) {
        StillBars(color, modifier)
        return
    }
    AmbientClock.Use(playing)
    // A pixel of room: the clip's edge isn't smoothed, and the bars' rounded ends reach their box's edges.
    Spacer(modifier.size(16.dp).drawAlone(outset = 1.dp) {
        val gap = 2.dp.toPx()
        val w = (size.width - gap * 2) / 3f
        val corner = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx())
        val time = if (playing) AmbientClock.nanos / 1_000_000L else 0L
        for (i in 0..2) {
            val h = size.height * if (playing) barHeight(i, time) else 0.3f
            drawRoundRect(color, topLeft = Offset(i * (w + gap), size.height - h), size = androidx.compose.ui.geometry.Size(w, h), cornerRadius = corner)
        }
    })
}

private val EQ_PERIODS = intArrayOf(900, 700, 1100)

/** Bar [i]'s height (0.25 to 1) at [timeMs]: up and down over its own period, each bar starting a little after the last, easing at the ends. */
private fun barHeight(i: Int, timeMs: Long): Float {
    val d = EQ_PERIODS[i]
    val x = (Math.floorMod(timeMs - i * 120L, 2L * d)).toFloat() / d
    val tri = if (x < 1f) x else 2f - x
    return 0.25f + 0.75f * (0.5f - 0.5f * kotlin.math.cos(Math.PI.toFloat() * tri))
}

/**
 * Vertical expressive slider for an EQ band: thick track, bar handle with gaps, stop dot at the top.
 * Drag up or down; values snap to whole steps.
 */
@Composable
fun BandSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 168.dp,
) {
    val cs = MaterialTheme.colorScheme
    val span = range.endInclusive - range.start
    val frac = ((value - range.start) / span).coerceIn(0f, 1f)
    val latestValue by rememberUpdatedState(value)
    val latestOnChange by rememberUpdatedState(onChange)
    val handleGap = 6.dp
    val handle = 4.dp
    BoxWithConstraints(
        modifier
            .width(52.dp)
            .height(height)
            .pointerInput(enabled, range) {
                if (!enabled) return@pointerInput
                fun at(y: Float) = (range.start + (1f - (y / size.height).coerceIn(0f, 1f)) * span).roundToInt().toFloat()
                detectTapGestures { o -> at(o.y).let { if (it != latestValue) latestOnChange(it) } }
            }
            .pointerInput(enabled, range) {
                if (!enabled) return@pointerInput
                fun at(y: Float) = (range.start + (1f - (y / size.height).coerceIn(0f, 1f)) * span).roundToInt().toFloat()
                detectVerticalDragGestures { change, _ ->
                    change.consume()
                    at(change.position.y).let { if (it != latestValue) latestOnChange(it) }
                }
            }
            .semantics {
                contentDescription = label
                stateDescription = "${value.roundToInt()} decibels"
                progressBarRangeInfo = ProgressBarRangeInfo(value, range, steps = span.roundToInt() - 1)
                setProgress { v ->
                    onChange(v.coerceIn(range.start, range.endInclusive).roundToInt().toFloat())
                    true
                }
            },
        contentAlignment = Alignment.BottomCenter,
    ) {
        val total = maxHeight
        val activeH = ((total - handle - handleGap * 2) * frac).coerceAtLeast(0.dp)
        val inactiveH = (total - activeH - handle - handleGap * 2).coerceAtLeast(0.dp)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier
                    .width(20.dp)
                    .height(inactiveH)
                    .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp, bottomStart = 3.dp, bottomEnd = 3.dp))
                    .background(cs.secondaryContainer),
                contentAlignment = Alignment.TopCenter,
            ) {
                if (inactiveH > 14.dp) Box(Modifier.padding(top = 7.dp).size(4.dp).background(cs.onSecondaryContainer, CircleShape))
            }
            Box(Modifier.height(handleGap))
            Box(Modifier.width(44.dp).height(handle).background(cs.primary, CircleShape))
            Box(Modifier.height(handleGap))
            Box(
                Modifier
                    .width(20.dp)
                    .height(activeH)
                    .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp, bottomStart = 10.dp, bottomEnd = 10.dp))
                    .background(cs.primary),
            )
        }
    }
}

/** Row content helper so callers can pass "RowScope" lambdas around. */
typealias RowContent = @Composable RowScope.() -> Unit
