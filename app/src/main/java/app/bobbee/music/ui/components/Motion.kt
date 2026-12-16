@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.bobbee.music.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import app.bobbee.music.data.MotionStyle
import app.bobbee.music.ui.theme.LocalLook
import app.bobbee.music.ui.theme.LookNow

/**
 * Motion for the app, built on springs so things settle with a little life instead of easing to a stop.
 * Spatial springs (position, size, shape) are bouncier; effect springs (alpha, colour) are not.
 */
object Motion {
    private val style: MotionStyle get() = LookNow.look.motion

    /** Expressive springs bounce a little; Standard settles without bouncing; Reduced is quick and plain. */
    private fun damping(expressive: Float) = when (style) {
        MotionStyle.Expressive -> expressive
        else -> 1f
    }

    private fun stiffness(normal: Float) = if (style == MotionStyle.Reduced) maxOf(normal * 4f, Spring.StiffnessHigh) else normal

    fun <T> spatial(stiffness: Float = 520f, damping: Float = 0.72f) = spring<T>(dampingRatio = damping(damping), stiffness = stiffness(stiffness))
    fun <T> spatialSlow() = spring<T>(dampingRatio = damping(0.8f), stiffness = stiffness(240f))
    fun <T> effect() = spring<T>(dampingRatio = 1f, stiffness = stiffness(900f))
    val offset get() = spring(dampingRatio = damping(0.86f), stiffness = stiffness(420f), visibilityThreshold = IntOffset(1, 1))

    /** Slide content in the direction of travel (next = from the right), for track changes. Reduced motion just fades. */
    fun <S> AnimatedContentTransitionScope<S>.directional(forward: Boolean): ContentTransform {
        if (style == MotionStyle.Reduced) return fadeIn(effect()) togetherWith fadeOut(effect())
        val sign = if (forward) 1 else -1
        return (slideInHorizontally(offset) { sign * it / 3 } + fadeIn(effect()) + scaleIn(spatial(), initialScale = 0.92f)) togetherWith
            (slideOutHorizontally(offset) { -sign * it / 3 } + fadeOut(effect()) + scaleOut(effect(), targetScale = 0.92f))
    }

    /** The mini player's card changing song: the new one slides the whole width in the direction of travel, pushing
     *  the old one out. Reduced motion just fades, as [directional] does. */
    fun cardChange(forward: Boolean): ContentTransform {
        if (style == MotionStyle.Reduced) return fadeIn(effect()) togetherWith fadeOut(effect())
        val d = if (forward) 1 else -1
        return (slideInHorizontally(offset) { d * it } + fadeIn(effect())) togetherWith (slideOutHorizontally(offset) { -d * it } + fadeOut(effect()))
    }
}

/** Squishes a little while pressed, then springs back. The press is read only while placing, so nothing recomposes. */
fun Modifier.pressScale(interaction: InteractionSource, pressed: Float = 0.94f): Modifier = this then PressScaleElement(interaction, pressed)

private data class PressScaleElement(val interaction: InteractionSource, val pressed: Float) : ModifierNodeElement<PressScaleNode>() {
    override fun create() = PressScaleNode(interaction, pressed)

    override fun update(node: PressScaleNode) = node.update(interaction, pressed)

    override fun InspectorInfo.inspectableProperties() {
        name = "pressScale"
    }
}

private class PressScaleNode(private var interaction: InteractionSource, private var pressed: Float) : Modifier.Node(), LayoutModifierNode {
    private var scale = Animatable(1f)
    private var watching: Job? = null

    override fun onAttach() {
        // A reused row starts unpressed.
        scale = Animatable(1f)
        watch()
    }

    fun update(interaction: InteractionSource, pressed: Float) {
        val moved = interaction != this.interaction
        this.interaction = interaction
        this.pressed = pressed
        if (moved && isAttached) watch()
    }

    private fun watch() {
        watching?.cancel()
        val scale = scale
        watching = coroutineScope.launch {
            val presses = ArrayList<PressInteraction.Press>()
            // A new source starts unpressed, whatever the last one was doing.
            if (scale.value != 1f) launch { scale.animateTo(1f, Motion.spatial(stiffness = 900f, damping = 0.55f)) }
            interaction.interactions.collect { i ->
                when (i) {
                    is PressInteraction.Press -> presses.add(i)
                    is PressInteraction.Release -> presses.remove(i.press)
                    is PressInteraction.Cancel -> presses.remove(i.press)
                }
                val target = if (presses.isEmpty()) 1f else pressed
                if (target != scale.targetValue) launch { scale.animateTo(target, Motion.spatial(stiffness = 900f, damping = 0.55f)) }
            }
        }
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            val scale = scale
            placeable.placeWithLayer(0, 0) {
                scaleX = scale.value
                scaleY = scale.value
            }
        }
    }
}

/** Fades and lifts in once when first shown; [order] staggers neighbours. */
fun Modifier.enterOnce(order: Int = 0): Modifier = this then EnterOnceElement(order)

private data class EnterOnceElement(val order: Int) : ModifierNodeElement<EnterOnceNode>() {
    override fun create() = EnterOnceNode(order)

    override fun update(node: EnterOnceNode) {
        node.order = order
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "enterOnce"
    }
}

private class EnterOnceNode(var order: Int) : Modifier.Node(), LayoutModifierNode, CompositionLocalConsumerModifierNode {
    // Only [onAttach] reads the look, so a new one (or the colours of a new song) needn't measure this again.
    override val shouldAutoInvalidate get() = false

    /** Null where staggered entrances are off: everything is simply there. */
    private var shown: Animatable<Float, AnimationVector1D>? = null

    override fun onAttach() {
        if (!currentValueOf(LocalLook).entrances) {
            shown = null
            return
        }
        val a = Animatable(0f)
        shown = a
        coroutineScope.launch {
            delay((order.coerceAtMost(8) * 45).toLong())
            a.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessLow))
        }
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            val a = shown
            if (a == null) placeable.place(0, 0)
            else placeable.placeWithLayer(0, 0) {
                alpha = a.value.coerceIn(0f, 1f)
                translationY = (1f - a.value) * 28.dp.toPx()
                // Fade each drawing rather than render the card into its own offscreen layer first.
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
        }
    }
}

/** Corner radius that rounds out when selected, like the expressive chips and toggle buttons. */
@Composable
fun animatedCorner(selected: Boolean, on: Dp = 18.dp, off: Dp = 10.dp): Shape {
    val r by animateDpAsState(if (selected) on else off, Motion.spatial(), label = "corner")
    return RoundedCornerShape(r)
}

/** Play / pause icon that pops between states. */
@Composable
fun PlayPauseIcon(playing: Boolean, modifier: Modifier = Modifier) {
    AnimatedContent(
        targetState = playing,
        transitionSpec = {
            (scaleIn(Motion.spatial(stiffness = 700f, damping = 0.5f), initialScale = 0.4f) + fadeIn(Motion.effect())) togetherWith
                (scaleOut(Motion.effect(), targetScale = 0.4f) + fadeOut(Motion.effect()))
        },
        label = "playpause",
    ) { p ->
        Icon(if (p) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = if (p) "Pause" else "Play", modifier = modifier)
    }
}
