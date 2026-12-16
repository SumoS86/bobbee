package app.bobbee.music.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.bobbee.music.ui.theme.accentFill
import app.bobbee.music.ui.theme.rememberPress
import kotlinx.coroutines.launch

/**
 * A progress ring around [PlayButton]: [progress] (0 to 1) is read only while drawing, so playback doesn't recompose
 * anything. [color] is the played part, [track] the rest.
 */
@androidx.compose.runtime.Immutable
internal class PlayRing(val progress: () -> Float, val color: Color, val track: Color)

/** How far the ring's box reaches beyond the button on each side: a 40 dp button sits in a 52 dp ring. */
internal val RingInset = 6.dp

/**
 * Play/pause, the same in the mini player and the full player, with the expressive shape change: round while
 * paused, a rounded square while playing. Pressing squeezes it squarer and a little smaller, and it springs back
 * when you let go. It's filled with the track's [color], glowing underneath, and vibrates as soon as it's pressed.
 * With a [ring], progress runs around it in the button's own shape, an even 3 dp from its edge through every change
 * of shape and squeeze (a round ring around a squarish button looked uneven).
 */
@Composable
internal fun PlayButton(
    playing: Boolean,
    color: Color,
    content: Color,
    size: Dp,
    iconSize: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    ring: PlayRing? = null,
) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val press = rememberPress(src)
    VibrateOnPress(src, HapticFeedbackType.ToggleOn)
    val cornerState = animateFloatAsState(
        targetValue = when {
            pressed -> 20f
            playing -> 30f
            else -> 50f
        },
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 520f),
        label = "playCorner",
    )
    val squeezeState = animateFloatAsState(
        targetValue = if (pressed) 0.9f else 1f,
        animationSpec = spring(dampingRatio = 0.45f, stiffness = 600f),
        label = "playSqueeze",
    )
    val corner by cornerState
    val squeeze by squeezeState
    val shape = PercentRoundedShape(corner.coerceIn(0f, 50f))
    val button: @Composable (Modifier) -> Unit = { m ->
        Box(
            m
                .size(size)
                .graphicsLayer {
                    scaleX = squeeze
                    scaleY = squeeze
                }
                .accentFill(color, shape, pressed = { press.value })
                .clip(shape)
                .clickable(
                    interactionSource = src,
                    indication = ripple(color = content),
                    role = Role.Button,
                    onClickLabel = if (playing) "Pause" else "Play",
                    onClick = onClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            CompositionLocalProvider(LocalContentColor provides content.copy(alpha = 0.9f)) {
                PlayPauseIcon(playing, Modifier.size(iconSize))
            }
        }
    }
    if (ring == null) {
        button(modifier)
    } else {
        Box(modifier.size(size + RingInset * 2), contentAlignment = Alignment.Center) {
            PlayRingDrawing(ring, cornerState, squeezeState, Modifier.matchParentSize())
            button(Modifier)
        }
    }
}

/**
 * Draws [ring] around the button in the middle of this box: a rounded square starting at the top centre and running
 * clockwise, with its centre line 4.5 dp outside the button's edge (a 3 dp gap, then the 3 dp stroke) and its corner
 * the button's corner plus the same, so the two stay concentric. The path is only rebuilt when the button's shape
 * changes; progress just takes a piece of it. It redraws by itself as the song plays ([drawAlone]), so that redraws
 * just the ring, with a pixel of room past the box for the stroke's outer edge, which reaches it.
 */
@Composable
private fun PlayRingDrawing(ring: PlayRing, corner: androidx.compose.runtime.State<Float>, squeeze: androidx.compose.runtime.State<Float>, modifier: Modifier) {
    val path = remember { RingPath() }
    Spacer(modifier.drawAlone(outset = 1.dp) { path.draw(this, ring, corner.value, squeeze.value) })
}

private class RingPath {
    private val full = Path()
    private val part = Path()
    private val measure = PathMeasure()
    private var lastSize = androidx.compose.ui.geometry.Size.Unspecified
    private var lastH = -1f
    private var lastR = -1f
    private var length = 0f
    private var strokePx = 0f
    private var trackStroke = Stroke(0f)
    private var progressStroke = Stroke(0f)

    fun draw(scope: androidx.compose.ui.graphics.drawscope.DrawScope, ring: PlayRing, corner: Float, squeeze: Float) = with(scope) {
        val px = 3.dp.toPx()
        if (px != strokePx) {
            strokePx = px
            trackStroke = Stroke(px)
            progressStroke = Stroke(px, cap = StrokeCap.Round)
        }
        val out = 4.5.dp.toPx()
        val btn = size.width - RingInset.toPx() * 2
        val h = btn / 2f * squeeze + out
        val r = ((corner.coerceIn(0f, 50f) / 100f * btn) * squeeze + out).coerceAtMost(h)
        // Made again whenever its box changes at all: the box grows from nothing as the Capsule comes in (after the
        // dark theme is switched on, say), and a path kept from then sat on its top edge.
        if (h != lastH || r != lastR || size != lastSize) {
            lastSize = size
            lastH = h
            lastR = r
            val cx = size.width / 2f
            val cy = size.height / 2f
            full.reset()
            full.moveTo(cx, cy - h)
            full.lineTo(cx + h - r, cy - h)
            full.arcTo(Rect(cx + h - 2 * r, cy - h, cx + h, cy - h + 2 * r), -90f, 90f, false)
            full.lineTo(cx + h, cy + h - r)
            full.arcTo(Rect(cx + h - 2 * r, cy + h - 2 * r, cx + h, cy + h), 0f, 90f, false)
            full.lineTo(cx - h + r, cy + h)
            full.arcTo(Rect(cx - h, cy + h - 2 * r, cx - h + 2 * r, cy + h), 90f, 90f, false)
            full.lineTo(cx - h, cy - h + r)
            full.arcTo(Rect(cx - h, cy - h, cx - h + 2 * r, cy - h + 2 * r), 180f, 90f, false)
            full.close()
            measure.setPath(full, false)
            length = measure.length
        }
        drawPath(full, ring.track, style = trackStroke)
        val p = ring.progress().coerceIn(0f, 1f)
        if (p > 0.004f) {
            part.reset()
            measure.getSegment(0f, p * length, part, true)
            drawPath(part, ring.color, style = progressStroke)
        }
    }
}

/**
 * Play for a list of songs, with its menu of other ways to play folded into the same pill (the arrow at the end).
 * It moves like the player's [PlayButton]: fully round at rest, squeezed squarer and a little smaller while pressed,
 * and a rounded square, showing Pause, while this list is the one playing (or while the menu is open).
 */
@Composable
internal fun PlayPill(
    playing: Boolean,
    menuOpen: Boolean,
    onClick: () -> Unit,
    onMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pop = app.bobbee.music.ui.theme.LocalPop.current
    // One source for both halves, so the whole pill squeezes whichever half is pressed.
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val press = rememberPress(src)
    VibrateOnPress(src, HapticFeedbackType.ToggleOn)
    val corner by animateFloatAsState(
        targetValue = when {
            pressed -> 20f
            playing || menuOpen -> 30f
            else -> 50f
        },
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 520f),
        label = "pillCorner",
    )
    val squeeze by animateFloatAsState(
        targetValue = if (pressed) 0.93f else 1f,
        animationSpec = spring(dampingRatio = 0.45f, stiffness = 600f),
        label = "pillSqueeze",
    )
    val chevron by animateFloatAsState(if (menuOpen) 180f else 0f, spring(dampingRatio = 0.6f, stiffness = 500f), label = "pillChevron")
    val shape = PercentRoundedShape(corner.coerceIn(0f, 50f))
    Box(
        modifier
            .height(48.dp)
            .graphicsLayer {
                scaleX = squeeze
                scaleY = squeeze
            }
            .accentFill(pop.container, shape, pressed = { press.value })
            .clip(shape)
            .animateContentSize(spring(dampingRatio = 0.8f, stiffness = 500f)),
    ) {
        CompositionLocalProvider(LocalContentColor provides pop.content.copy(alpha = 0.92f)) {
            Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier
                        .fillMaxHeight()
                        .combinedClickable(
                            interactionSource = src,
                            indication = null,
                            role = Role.Button,
                            onClickLabel = if (playing) "Pause" else "Play",
                            onLongClickLabel = "More ways to play",
                            onLongClick = onMenu,
                            onClick = onClick,
                        )
                        .padding(start = 18.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlayPauseIcon(playing, Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (playing) "Pause" else "Play", style = MaterialTheme.typography.titleSmall)
                }
                // A faint divider between Play and the menu arrow, in the pill's own colour so it suits any theme.
                Box(
                    Modifier
                        .size(width = 1.dp, height = 20.dp)
                        .background(LocalContentColor.current.copy(alpha = 0.3f), androidx.compose.foundation.shape.CircleShape),
                )
                Box(
                    Modifier
                        .fillMaxHeight()
                        .clickable(interactionSource = src, indication = null, role = Role.Button, onClick = onMenu)
                        .semantics { contentDescription = "More ways to play" }
                        .padding(start = 8.dp, end = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.KeyboardArrowDown, contentDescription = null,
                        modifier = Modifier.size(22.dp).graphicsLayer { rotationZ = chevron },
                    )
                }
            }
        }
    }
}

/**
 * A skip button that pops out when tapped: it springs up, nudges the way it skips ([direction] -1 for back,
 * 1 for forward), then bounces back into place. It vibrates as soon as it's pressed.
 */
@Composable
internal fun SkipButton(
    icon: ImageVector,
    label: String,
    direction: Int,
    size: Dp,
    iconSize: Dp,
    tint: Color,
    onClick: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val pop = remember { Animatable(0f) }
    val src = remember { MutableInteractionSource() }
    VibrateOnPress(src, HapticFeedbackType.VirtualKey)
    IconButton(
        interactionSource = src,
        onClick = {
            onClick()
            scope.launch {
                pop.animateTo(1f, spring(dampingRatio = 1f, stiffness = 2200f))
                pop.animateTo(0f, spring(dampingRatio = 0.35f, stiffness = 380f))
            }
        },
        modifier = Modifier
            .size(size)
            .graphicsLayer {
                val p = pop.value
                scaleX = 1f + 0.35f * p
                scaleY = 1f + 0.35f * p
                translationX = direction * 6.dp.toPx() * p
            },
        colors = IconButtonDefaults.iconButtonColors(contentColor = tint),
    ) { Icon(icon, contentDescription = label, modifier = Modifier.size(iconSize)) }
}

/** Rounded corners as a percentage of the shorter side (50 is a circle), animatable smoothly. */
internal class PercentRoundedShape(private val percent: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        RoundedCornerShape(size.minDimension * percent / 100f).createOutline(size, layoutDirection, density)
}

/** Vibrates the moment [source] is pressed, rather than when the press is let go. */
@Composable
internal fun VibrateOnPress(source: MutableInteractionSource, type: HapticFeedbackType) {
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(source) {
        source.interactions.collect { if (it is PressInteraction.Press) haptic.performHapticFeedback(type) }
    }
}

/**
 * The app's filled button, dressed like the play button: the track's accent fading across it, glowing underneath,
 * squeezing a little while pressed and vibrating as soon as it's pressed. Disabled, it's flat and dim. Text-only
 * buttons and choice toggles keep their own styles.
 */
@Composable
fun AccentButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = androidx.compose.foundation.shape.CircleShape,
    contentPadding: androidx.compose.foundation.layout.PaddingValues = androidx.compose.material3.ButtonDefaults.ContentPadding,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    val pop = app.bobbee.music.ui.theme.LocalPop.current
    val cs = androidx.compose.material3.MaterialTheme.colorScheme
    val src = remember { MutableInteractionSource() }
    val press = rememberPress(src)
    VibrateOnPress(src, HapticFeedbackType.VirtualKey)
    Box(
        modifier
            .defaultMinSize(minWidth = 58.dp, minHeight = 40.dp)
            .then(
                if (enabled) Modifier.accentFill(pop.container, shape, pressed = { press.value })
                else Modifier.background(cs.onSurface.copy(alpha = 0.12f), shape),
            )
            .clip(shape)
            .clickable(interactionSource = src, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides if (enabled) pop.content.copy(alpha = 0.92f) else cs.onSurface.copy(alpha = 0.38f)) {
            androidx.compose.material3.ProvideTextStyle(androidx.compose.material3.MaterialTheme.typography.labelLarge) {
                androidx.compose.foundation.layout.Row(
                    Modifier.padding(contentPadding),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                    content = content,
                )
            }
        }
    }
}

/** A round (or [shape]d) icon button in the same accent style as [AccentButton]. */
@Composable
fun AccentIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = androidx.compose.foundation.shape.CircleShape,
    content: @Composable () -> Unit,
) {
    val pop = app.bobbee.music.ui.theme.LocalPop.current
    val src = remember { MutableInteractionSource() }
    val press = rememberPress(src)
    VibrateOnPress(src, HapticFeedbackType.VirtualKey)
    Box(
        modifier
            .size(48.dp)
            .accentFill(pop.container, shape, pressed = { press.value })
            .clip(shape)
            .clickable(interactionSource = src, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides pop.content.copy(alpha = 0.92f), content = content)
    }
}
