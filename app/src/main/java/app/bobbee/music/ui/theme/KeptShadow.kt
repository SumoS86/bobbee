package app.bobbee.music.ui.theme

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.ceil
import kotlin.math.floor

/**
 * How far past its shape a blur mask of [radius] (a [android.graphics.BlurMaskFilter]'s, in pixels) reaches: the
 * blur's sigma is 0.57735 of the radius plus half a pixel, and it's drawn out to three sigma (one pixel more to be safe).
 */
fun blurReach(radius: Float): Float = ceil(3f * (0.57735f * radius + 0.5f)) + 1f

/**
 * Draws [shadow], a blurred shadow, behind the element's content, from a layer of its own. [extent] is everything
 * the shadow draws, in the element's coordinates (it reaches past the element, see [blurReach]), for the element's
 * size; [shadow] gets the element's size too.
 *
 * The GPU makes a blurred shadow as a mask, made again whenever its size, scale or angle on screen changes. Drawn
 * straight in with a parent that moves, scales or tilts (the player opening, a swipe, a press), that's a full blur
 * every frame, and the masks for each new size and scale stay in the GPU's cache (2 MB each for the artwork's),
 * filling it. In a layer of its own it's blurred once, and moving the parent only moves the finished image. At rest it looks the same (within a level or two of rounding, from going
 * through the layer); moving, the finished blur is moved instead of blurred again.
 *
 * Not [kept] (while its own size or shape changes every frame anyway) it's drawn straight in, as is everything on a
 * canvas that can't hold layers (screenshots, previews).
 */
fun Modifier.keptShadow(
    extent: Density.(Size) -> Rect,
    kept: () -> Boolean = { true },
    shadow: DrawScope.(Size) -> Unit,
): Modifier = drawWithCache {
    val box = size
    val r = if (kept()) extent(box) else Rect.Zero
    val left = floor(r.left).toInt()
    val top = floor(r.top).toInt()
    val w = ceil(r.right).toInt() - left
    val h = ceil(r.bottom).toInt() - top
    if (w <= 0 || h <= 0) return@drawWithCache onDrawBehind { shadow(box) }
    val layer = obtainGraphicsLayer().apply {
        compositingStrategy = CompositingStrategy.Offscreen
        record(this@drawWithCache, layoutDirection, IntSize(w, h)) {
            translate(-left.toFloat(), -top.toFloat()) { shadow(box) }
        }
        topLeft = IntOffset(left, top)
    }
    onDrawBehind {
        if (drawContext.canvas.nativeCanvas.isHardwareAccelerated) drawLayer(layer) else shadow(box)
    }
}
