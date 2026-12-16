package app.bobbee.music.ui.theme

import android.graphics.BlurMaskFilter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp

// The player's accent styling: flat surfaces washed with the track's colour, and key
// buttons filled with a soft gradient of it that glows underneath. No texture.

/**
 * A soft blurred shadow of [shape] behind the content, like a CSS box-shadow: grown by [spread] (shrunk if
 * negative), moved by [offset] and blurred by [blur]. It's a blur mask rather than Modifier.dropShadow, which left
 * hard-edged rectangles under small buttons. Kept in a layer of its own ([keptShadow]), so a press or a moving
 * parent doesn't blur it again every frame.
 */
fun Modifier.softShadow(
    color: Color,
    shape: Shape,
    blur: Dp,
    spread: () -> Dp = { 0.dp },
    offset: DpOffset = DpOffset.Zero,
): Modifier = keptShadow(
    extent = { box ->
        val s = spread().toPx()
        val reach = if (blur > 0.dp) blurReach(blur.toPx()) else 0f
        val x = offset.x.toPx() - s
        val y = offset.y.toPx() - s
        Rect(x - reach, y - reach, x + box.width + s * 2 + reach, y + box.height + s * 2 + reach)
    },
) { box ->
    val s = spread().toPx()
    val w = box.width + s * 2
    val h = box.height + s * 2
    if (w > 0f && h > 0f) {
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color.toArgb()
            if (blur > 0.dp) maskFilter = BlurMaskFilter(blur.toPx(), BlurMaskFilter.Blur.NORMAL)
        }
        val path = Path()
        path.addOutline(shape.createOutline(Size(w, h), layoutDirection, this))
        path.translate(Offset(offset.x.toPx() - s, offset.y.toPx() - s))
        drawIntoCanvas { it.nativeCanvas.drawPath(path.asAndroidPath(), paint) }
    }
}

/**
 * The filled accent for play/pause and the other key buttons: [color] fading to a greyed tone across the button,
 * with a glow of the same colour that spreads a little while [pressed] (0 to 1, see [rememberPress]).
 * Put it before the button's clip and click handling, on a button with no colour of its own.
 */
fun Modifier.accentFill(color: Color, shape: Shape, pressed: () -> Float = { 0f }): Modifier =
    graphicsLayer {
        val s = 1f - 0.03f * pressed()
        scaleX = s
        scaleY = s
    }
        .softShadow(color.copy(alpha = 0.63f), shape, blur = 8.dp, spread = { lerp(1.dp, 3.dp, pressed()) }, offset = DpOffset(0.dp, 2.dp))
        .accentGradient(color, shape)

/** Just the fill of [accentFill], no glow: for things inside a clip, like the playing row of a song list. */
fun Modifier.accentGradient(color: Color, shape: Shape): Modifier =
    drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val fill = Brush.linearGradient(
            0f to color,
            0.7f to color.copy(alpha = 0.78f).compositeOver(Grey),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        )
        onDrawBehind { drawOutline(outline, fill) }
    }

/**
 * The mini player's card: the page [surface] colour with a soft wash of the track's [tint], stronger at the top,
 * lifted off the page by a faint shadow.
 */
fun Modifier.tintedPanel(tint: Color, shape: Shape, surface: Color, onSurface: Color): Modifier =
    softShadow(Color.Black.copy(alpha = 0.2f), shape, blur = 20.dp)
        .drawWithCache {
            val outline = shape.createOutline(size, layoutDirection, this)
            val top = onSurface.copy(alpha = 0.39f).compositeOver(tint).copy(alpha = 0.38f)
            val bottom = onSurface.copy(alpha = 0.16f).compositeOver(tint).copy(alpha = 0.10f)
            val wash = Brush.verticalGradient(listOf(top, bottom))
            onDrawBehind {
                drawOutline(outline, surface)
                drawOutline(outline, wash)
            }
        }

/** 0 to 1 while [source] is pressed: it goes in quickly and comes back a little slower. */
@Composable
fun rememberPress(source: InteractionSource): State<Float> {
    val pressed by source.collectIsPressedAsState()
    return animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = if (pressed) spring(dampingRatio = 0.9f, stiffness = 1400f) else spring(dampingRatio = 0.8f, stiffness = 300f),
        label = "press",
    )
}

private val Grey = Color(0xFF9E9E9E)
