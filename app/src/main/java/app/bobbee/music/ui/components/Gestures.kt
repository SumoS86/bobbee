package app.bobbee.music.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.delay
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sqrt

data class SwipeAction(
    val icon: ImageVector,
    val label: String,
    val container: Color,
    val content: Color,
    /** Takes the row away (out of a playlist or the queue): it slides off and the gap closes before [onSwipe] runs. */
    val dismiss: Boolean = false,
    val onSwipe: () -> Unit,
)

/**
 * Swipe a row sideways to reveal an action; let go past the threshold to trigger it.
 * The row follows the finger, with resistance past the threshold, and its corners round off as it lifts away. It
 * buzzes once when armed, and you can pull it back to cancel at any point. A [SwipeAction.dismiss] action slides
 * the row off the way it was going and closes the gap; any other springs back.
 * Both actions are also offered to accessibility services as custom actions.
 */
@Composable
fun SwipeActions(
    start: SwipeAction?,
    end: SwipeAction?,
    shape: Shape,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    surface: Color = MaterialTheme.colorScheme.surface,
    content: @Composable () -> Unit,
) {
    if (!enabled) {
        Box(modifier) { content() }
        return
    }
    if (start == null && end == null) {
        // No action either way (both swipes set to Nothing, or picking songs): a sideways drag is still the row's, and
        // does nothing. Otherwise a slow one, held past the long-press time, was taken for a long press and picked the song.
        Box(modifier.pointerInput(Unit) { detectHorizontalDragGestures { change, _ -> change.consume() } }) { content() }
        return
    }
    val offset = remember { Animatable(0f) }
    // 1 while the row is there; runs down to 0 as the gap closes after a dismiss.
    val gap = remember { Animatable(1f) }
    // Where the finger is, before resistance. The row's offset is worked out from this, so pulling back always works.
    val finger = remember { floatArrayOf(0f) }
    val velocity = remember { VelocityTracker() }
    var width by remember { mutableIntStateOf(1) }
    var armed by remember { mutableStateOf(false) }
    // True only while a dismissed row closes up, so rows otherwise carry no extra clipping layer.
    var closing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val startNow by rememberUpdatedState(start)
    val endNow by rememberUpdatedState(end)
    val density = LocalDensity.current
    val lift = with(density) { 28.dp.toPx() }
    val threshold = width * 0.26f

    fun resist(raw: Float): Float {
        val over = abs(raw) - threshold
        return if (over > 0) sign(raw) * (threshold + sqrt(over) * 9f) else raw
    }
    fun unresist(shown: Float): Float {
        val over = abs(shown) - threshold
        return if (over > 0) sign(shown) * (threshold + (over / 9f) * (over / 9f)) else shown
    }

    val action = when {
        offset.value > 0f -> start
        offset.value < 0f -> end
        else -> null
    }
    val iconScale by animateFloatAsState(if (armed) 1.25f else 0.85f, Motion.spatial(stiffness = 800f, damping = 0.45f), label = "swipeIcon")

    Box(
        // Closing the gap: the row's height, padding and all, runs down with [gap], clipped so nothing spills over.
        (if (closing) Modifier.clipToBounds() else Modifier)
            .layout { measurable, constraints ->
                val p = measurable.measure(constraints)
                val h = (p.height * gap.value).roundToInt()
                layout(p.width, h) { p.place(0, 0) }
            }
            .then(modifier)
            .onSizeChanged { width = it.width.coerceAtLeast(1) }
            .clip(shape)
            .semantics {
                customActions = listOfNotNull(
                    start?.let { CustomAccessibilityAction(it.label) { it.onSwipe(); true } },
                    end?.let { CustomAccessibilityAction(it.label) { it.onSwipe(); true } },
                )
            },
    ) {
        if (action != null) {
            val fromStart = offset.value > 0f
            Row(
                Modifier
                    .matchParentSize()
                    .drawBehind {
                        // The colour comes up as the row is pulled, full once it's armed.
                        val pull = (abs(offset.value) / threshold).coerceIn(0f, 1f)
                        drawRect(action.container.copy(alpha = (if (armed) 1f else 0.35f + 0.4f * pull) * gap.value))
                    }
                    .padding(horizontal = 24.dp),
                horizontalArrangement = if (fromStart) Arrangement.Start else Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val iconMod = Modifier.graphicsLayer {
                    // The icon slides in with the row and grows as it nears the threshold.
                    val pull = (abs(offset.value) / threshold).coerceIn(0f, 1f)
                    val s = iconScale * (0.6f + 0.4f * pull)
                    scaleX = s
                    scaleY = s
                    alpha = pull * gap.value
                }
                if (fromStart) {
                    Icon(action.icon, null, tint = action.content, modifier = iconMod)
                    Text("  " + action.label, color = action.content, style = MaterialTheme.typography.labelLarge, modifier = Modifier.graphicsLayer { alpha = (abs(offset.value) / threshold).coerceIn(0f, 1f) * gap.value })
                } else {
                    Text(action.label + "  ", color = action.content, style = MaterialTheme.typography.labelLarge, modifier = Modifier.graphicsLayer { alpha = (abs(offset.value) / threshold).coerceIn(0f, 1f) * gap.value })
                    Icon(action.icon, null, tint = action.content, modifier = iconMod)
                }
            }
        }
        Box(
            Modifier
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                .graphicsLayer {
                    // As the row lifts away its corners round off, so it reads as picked up rather than cut.
                    val pull = (abs(offset.value) / threshold).coerceIn(0f, 1f)
                    if (pull > 0f) {
                        clip = true
                        this.shape = androidx.compose.foundation.shape.RoundedCornerShape(lift * pull)
                    } else clip = false
                }
                .then(if (action != null) Modifier.background(surface, shape) else Modifier)
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = {
                            // Catching a row on its way back picks it up where it is.
                            finger[0] = unresist(offset.value)
                            velocity.resetTracking()
                        },
                        onDragEnd = {
                            val a = if (finger[0] > 0) startNow else endNow
                            val fire = armed && a != null
                            val dir = sign(finger[0])
                            val v = velocity.calculateVelocity().x
                            armed = false
                            finger[0] = 0f
                            scope.launch {
                                if (fire && a != null) {
                                    haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                    if (a.dismiss) {
                                        // Off the way it was going, carrying the finger's speed, then the gap closes.
                                        offset.animateTo(
                                            dir * width * 1.1f,
                                            Motion.spatial(stiffness = Spring.StiffnessMediumLow, damping = 1f),
                                            initialVelocity = if (sign(v) == dir) v else 0f,
                                        )
                                        closing = true
                                        gap.animateTo(0f, tween(260, easing = FastOutSlowInEasing))
                                        // The newest action, not the one from when the finger lifted: in the queue the row
                                        // may have moved (a song ended) while it slid away.
                                        ((if (dir > 0) startNow else endNow) ?: a).onSwipe()
                                        // Normally the row is gone by now. If it's still here (nothing was removed), bring it back.
                                        delay(900)
                                        offset.snapTo(0f)
                                        gap.animateTo(1f, Motion.spatial())
                                        closing = false
                                        return@launch
                                    }
                                    a.onSwipe()
                                }
                                offset.animateTo(0f, Motion.spatial(stiffness = 600f, damping = 0.62f))
                            }
                        },
                        onDragCancel = {
                            armed = false
                            finger[0] = 0f
                            scope.launch { offset.animateTo(0f, Motion.spatial()) }
                        },
                    ) { change, dx ->
                        val raw = finger[0] + dx
                        val allowed = (raw > 0 && startNow != null) || (raw < 0 && endNow != null) || raw == 0f
                        // Pulled past the middle towards a side with no action: stop at the middle.
                        finger[0] = if (allowed) raw else 0f
                        change.consume()
                        velocity.addPosition(change.uptimeMillis, Offset(finger[0], 0f))
                        val shown = resist(finger[0]).coerceIn(-width.toFloat(), width.toFloat())
                        scope.launch { offset.snapTo(shown) }
                        val nowArmed = abs(finger[0]) >= threshold
                        if (nowArmed != armed) {
                            armed = nowArmed
                            haptic.performHapticFeedback(if (nowArmed) HapticFeedbackType.GestureThresholdActivate else HapticFeedbackType.SegmentTick)
                        }
                    }
                },
        ) { content() }
    }
}

/** Keeps the swipe background as tall as the row it belongs to. */
fun Modifier.fillRowHeight() = this.fillMaxHeight()
