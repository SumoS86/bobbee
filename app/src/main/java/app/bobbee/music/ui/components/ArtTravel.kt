package app.bobbee.music.ui.components

import android.graphics.BlurMaskFilter
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import app.bobbee.music.data.Track
import app.bobbee.music.ui.components.Motion.directional
import kotlin.math.roundToInt

/**
 * The artwork's way between the mini player and the full player, as the card grows from [slot] to the whole screen.
 *
 * It's the full player's own artwork that travels, shadow and all: it's drawn somewhere along the way instead of in its
 * place, and is in its place once the player is open, so nothing is swapped or faded over at the end. The full player
 * is still fading in for the first part of the way, though, so until it's solid a copy ([TravellingArt]) is drawn over
 * it at exactly the same place, and that's the artwork you see.
 *
 * Everything here is read while drawing or laying out, so the artwork moves without recomposing.
 */
@Stable
internal class ArtTravel(
    private val panel: PlayerPanelState,
    private val slot: Rect,
    /** The whole screen, which the full player is laid out at whatever the card's size. */
    private val screen: Size,
    /** The mini player's artwork, in the card. */
    val mini: Rect,
    /** Where the full player's artwork is when it's open, in the full player. Null until it has been laid out. */
    private val resting: () -> Rect?,
    /** How far Immersive's artwork has settled back (it shrinks a little while paused). */
    val settled: () -> Float,
    /** The mini player's artwork is round, and becomes the player's shape on the way. */
    private val fromRound: Boolean,
    /** Into Full-bleed, which is a rectangle and fades out at the bottom. */
    val bleeds: Boolean,
) {
    val open: Float get() = panel.open.value

    /** How far the full player has faded in. */
    fun playerAlpha(p: Float = open): Float = ((p - 0.16f) / (SOLID - 0.16f)).coerceIn(0f, 1f)

    /**
     * The copy is all there is to see, so the full player's own artwork isn't drawn under it (only its shadow is): two
     * soft edges one over the other would be harder than one.
     */
    val copied: Boolean get() = open > 0f && open < SOLID && resting() != null

    /** How much of a circle the artwork's shape still is. */
    fun circle(): Float = if (fromRound) 1f - open else 0f

    /** The card's width at [p], and how far right of its left edge the full player (centred on it) is then. */
    private fun inset(p: Float): Int = ((lerp(slot.width, screen.width, p).roundToInt() - screen.width) / 2f).roundToInt()

    /** The artwork at [p], in the card. */
    fun rect(p: Float, to: Rect): Rect {
        val k = settled()
        val c = to.center
        val x = inset(p)
        val w = lerp(mini.width, to.width * k, p)
        val h = lerp(mini.height, to.height * k, p)
        val left = lerp(mini.left, c.x - to.width * k / 2f + x, p)
        val top = lerp(mini.top, c.y - to.height * k / 2f, p)
        return Rect(left, top, left + w, top + h)
    }

    /** Immersive's artwork, in the full player: moves and scales it from its place to where it is on the way. */
    fun Modifier.travels(): Modifier = graphicsLayer {
        val p = open
        val to = resting() ?: return@graphicsLayer
        if (p >= 1f) return@graphicsLayer
        val r = rect(p, to)
        val s = r.width / (to.width * settled())
        scaleX = s
        scaleY = s
        translationX = r.center.x - inset(p) - to.center.x
        translationY = r.center.y - to.center.y
    }

    /** Full-bleed's artwork, in the full player: it's cropped differently on the way, so it's laid out again instead. */
    fun Modifier.travelsBleeding(): Modifier = layout { m, c ->
        val p = open
        val to = resting()
        if (to == null || p >= 1f) {
            val placeable = m.measure(c)
            return@layout layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        }
        val r = rect(p, to)
        val placeable = m.measure(Constraints.fixed(r.width.roundToInt(), r.height.roundToInt()))
        layout(c.maxWidth, c.maxHeight) {
            placeable.place(r.left.roundToInt() - inset(p) - to.left.roundToInt(), r.top.roundToInt() - to.top.roundToInt())
        }
    }.graphicsLayer {
        val p = open
        // Open, it's kept in a layer (for its fade); on the way its size changes every frame, so it isn't.
        compositingStrategy = if (p >= 1f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
        shape = if (p >= 1f) RectangleShape else RoundedCornerShape(lerp(mini.width / 2f, 0f, p))
        clip = p < 1f
    }

    /** Over the copy only: the queue, if it's closing along with the player, sinks and dims the player under it. */
    fun Modifier.sinksWithPlayer(): Modifier = graphicsLayer {
        val q = panel.queue.value
        if (q <= 0f || size.width <= 0f || size.height <= 0f) return@graphicsLayer
        val s = 1f - 0.06f * q
        scaleX = s
        scaleY = s
        alpha = 1f - 0.5f * q
        transformOrigin = TransformOrigin((inset(open) + screen.width / 2f) / size.width, screen.height / 2f / size.height)
    }
}

/** How far open the player is when it has faded in completely, and its own artwork takes over from the copy. */
internal const val SOLID = 0.6f

/** Draws nothing while the copy stands in for it (see [ArtTravel.copied]). */
internal fun Modifier.unlessCopied(travel: ArtTravel): Modifier = drawWithContent { if (!travel.copied) drawContent() }

/**
 * Full-bleed's artwork fades out from 58% of its height, and has a soft shade at the top so the status bar and the
 * buttons read on any artwork. [amount] is how much of both: 0 for plain artwork, 1 in the open player. With [layered]
 * the artwork is already in a layer of its own, which the fade can cut into.
 */
internal fun ContentDrawScope.drawBleed(amount: Float, layered: Boolean) {
    fun fade() = drawRect(
        Brush.verticalGradient(0.58f to Color.Black, 1f to Color.Black.copy(alpha = 1f - amount)),
        blendMode = BlendMode.DstIn,
    )
    if (layered || amount <= 0f) {
        drawContent()
        if (amount > 0f) fade()
        return
    }
    drawIntoCanvas { canvas ->
        canvas.saveLayer(size.toRect(), Paint())
        drawContent()
        fade()
        canvas.restore()
    }
}

/**
 * The artwork on its way while the full player is still fading in (see [ArtTravel]): drawn over it, at exactly the
 * place and in the shape the full player's own artwork has then. Near the mini player it also wears the mini artwork's
 * rim and shadow, so those don't come and go at once.
 */
@Composable
internal fun TravellingArt(travel: ArtTravel, to: Rect, track: Track, forward: Boolean, roundMini: Boolean, artShape: PlayerArtShape) {
    // Full-bleed's buttons and title are drawn over its artwork, so there the copy lets go gradually.
    val needed by remember(travel) { derivedStateOf { travel.open < if (travel.bleeds) SOLID + 0.2f else SOLID } }
    if (!needed) return
    val density = LocalDensity.current
    val shadow = remember(density) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.Black.toArgb()
            maskFilter = BlurMaskFilter(with(density) { 6.dp.toPx() }, BlurMaskFilter.Blur.NORMAL)
        }
    }
    Box(
        with(travel) { Modifier.fillMaxSize().sinksWithPlayer() }
            .drawWithContent {
                val p = travel.open
                val near = if (roundMini) (1f - p / 0.14f).coerceIn(0f, 1f) else 0f
                val r = travel.rect(p, to)
                if (near > 0f) {
                    shadow.alpha = (255 * 0.3f * near).toInt()
                    drawIntoCanvas { it.nativeCanvas.drawCircle(r.center.x, r.center.y + 2.dp.toPx(), r.width / 2f, shadow) }
                }
                drawContent()
                if (near > 0f) drawCircle(Color.White.copy(alpha = 0.1f * near), r.width / 2f - 0.5f, r.center, style = Stroke(1f))
            },
    ) {
        if (travel.bleeds) {
            Box(
                Modifier
                    .layout { m, c ->
                        val r = travel.rect(travel.open, to)
                        val placeable = m.measure(Constraints.fixed(r.width.roundToInt(), r.height.roundToInt()))
                        layout(c.maxWidth, c.maxHeight) { placeable.place(r.left.roundToInt(), r.top.roundToInt()) }
                    }
                    .graphicsLayer {
                        val p = travel.open
                        shape = RoundedCornerShape(lerp(travel.mini.width / 2f, 0f, p))
                        clip = true
                        alpha = 1f - ((p - SOLID) / 0.2f).coerceIn(0f, 1f)
                    }
                    .drawWithContent { drawBleed(travel.open, layered = false) },
            ) { BleedArt(track) { travel.open } }
        } else {
            Box(
                Modifier
                    .layout { m, c ->
                        val placeable = m.measure(Constraints.fixed(to.width.roundToInt(), to.height.roundToInt()))
                        layout(c.maxWidth, c.maxHeight) { placeable.place(0, 0) }
                    }
                    .graphicsLayer {
                        val r = travel.rect(travel.open, to)
                        val s = r.width / to.width
                        scaleX = s
                        scaleY = s
                        translationX = r.center.x - size.width / 2f
                        translationY = r.center.y - size.height / 2f
                    },
            ) {
                AnimatedContent(track, transitionSpec = { directional(forward) }, label = "travellingArt") { t ->
                    // Clipped directly, not kept as a mask like the settled player's ([ShapedPlayerArtwork]): for the short
                    // trip, two more full-size layers would push the GPU's cache past its limit, and what it then has to
                    // make again every frame costs more than the clip.
                    PlayerArtwork(
                        t,
                        Modifier.fillMaxSize().graphicsLayer {
                            shape = artShape.current(travel.circle())
                            clip = true
                        },
                        RectangleShape,
                    )
                }
            }
        }
    }
}

/** Full-bleed's artwork and the shade at its top, [amount] of it. */
@Composable
internal fun BleedArt(track: Track, amount: () -> Float) {
    PlayerArtwork(
        track,
        Modifier.fillMaxSize().drawWithContent {
            drawContent()
            val h = 140.dp.toPx().coerceAtMost(size.height)
            drawRect(
                Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.28f), Color.Transparent), endY = 140.dp.toPx()),
                topLeft = Offset.Zero,
                size = Size(size.width, h),
                alpha = amount().coerceIn(0f, 1f),
            )
        },
        RectangleShape,
    )
}
