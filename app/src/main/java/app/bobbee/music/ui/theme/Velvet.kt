package app.bobbee.music.ui.theme

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.bobbee.music.data.VelvetFinish
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import kotlin.math.max
import kotlin.random.Random

/**
 * Velvet: deep colour with a soft sheen and a fine directional pile.
 * - The pile is a tiled grain where neighbouring specks are smeared along a diagonal, so it reads as fabric
 *   fibres rather than film noise.
 * - The sheen is a light band across the diagonal and a darker fall-off at the far corner, the way velvet catches
 *   light on one side of a fold.
 */
object Velvet {
    /** 192×192 grain tile: light and dark specks with alpha, smeared along the nap direction. */
    val pile: ImageBitmap by lazy {
        val n = 192
        val rnd = Random(7)
        val base = FloatArray(n * n) { rnd.nextFloat() }
        val px = IntArray(n * n)
        for (y in 0 until n) for (x in 0 until n) {
            // Average along a diagonal to make fibres.
            var s = 0f
            for (k in 0 until 5) {
                val xx = (x + k) % n
                val yy = (y + k * 2) % n
                s += base[yy * n + xx]
            }
            val v = s / 5f - 0.5f // -0.5..0.5
            val a = (kotlin.math.abs(v) * 2f * 255f).toInt().coerceIn(0, 255)
            px[y * n + x] = if (v >= 0) (a shl 24) or 0xFFFFFF else (a shl 24)
        }
        Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888).asImageBitmap()
    }

    /** One shader for the grain, shared by every draw, rather than a new one each frame. */
    val pileBrush: ShaderBrush by lazy { ShaderBrush(ImageShader(pile, TileMode.Repeated, TileMode.Repeated)) }

    fun DrawScope.drawPile(alpha: Float) {
        drawRect(pileBrush, alpha = alpha)
    }

    /** The sheen's two gradients for a container of [size]. */
    fun sheen(size: Size, strength: Float): Pair<Brush, Brush> {
        val w = size.width
        val h = size.height
        return Brush.linearGradient(
            0f to Color.White.copy(alpha = 0f),
            0.28f to Color.White.copy(alpha = 0.10f * strength),
            0.5f to Color.White.copy(alpha = 0f),
            1f to Color.Black.copy(alpha = 0.16f * strength),
            start = Offset(0f, 0f),
            end = Offset(w, h),
        ) to Brush.radialGradient(
            listOf(Color.White.copy(alpha = 0.08f * strength), Color.Transparent),
            center = Offset(w * 0.18f, h * 0.1f),
            radius = max(w, h) * 0.7f,
        )
    }
}

/** Sheen and pile for a container, as far as the look's velvet finish allows. Put it as the first child inside a coloured Surface. */
fun Modifier.velvet(strength: Float = 1f): Modifier = this then VelvetElement(strength)

private data class VelvetElement(val strength: Float) : ModifierNodeElement<VelvetNode>() {
    override fun create() = VelvetNode(strength)

    override fun update(node: VelvetNode) = node.update(strength)

    override fun InspectorInfo.inspectableProperties() {
        name = "velvet"
    }
}

private class VelvetNode(private var strength: Float) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    // Built once per size, not on every draw.
    private var sheen: Pair<Brush, Brush>? = null
    private var sheenSize = Size.Unspecified

    fun update(strength: Float) {
        if (strength == this.strength) return
        this.strength = strength
        sheen = null
        invalidateDraw()
    }

    override fun ContentDrawScope.draw() {
        // A new look redraws this: a composition local changing invalidates the nodes that use them.
        val finish = currentValueOf(LocalLook).velvet
        if (finish != VelvetFinish.Off) {
            val (linear, radial) = sheen?.takeIf { sheenSize == size } ?: Velvet.sheen(size, strength).also {
                sheen = it
                sheenSize = size
            }
            drawRect(linear)
            drawRect(radial)
            if (finish == VelvetFinish.Full) with(Velvet) { drawPile(0.07f * strength) }
        }
        drawContent()
    }
}

/**
 * App backdrop: the surface colour with a slow glow of the theme colour in one corner, a darker opposite corner,
 * and the velvet pile over everything. Nothing is drawn while it's [covered].
 */
@Composable
fun VelvetBackdrop(
    modifier: Modifier = Modifier,
    glow: Color = MaterialTheme.colorScheme.primaryContainer,
    glowStrength: Float = 1f,
    covered: () -> Boolean = { false },
) {
    val cs = MaterialTheme.colorScheme
    val dark = LocalIsDark.current
    val pileAlpha = if (dark) 0.06f else 0.045f
    val glowAlpha = (if (dark) 0.42f else 0.55f) * glowStrength
    val surface = cs.surface
    val corner = cs.tertiaryContainer
    val fading = LocalColoursFading.current
    val grain = LocalLook.current.velvet == VelvetFinish.Full
    Box(modifier.fillMaxSize()) {
        Spacer(
            Modifier
                .fillMaxSize()
                // Drawn once into a layer the GPU keeps: every frame of a screen transition or a scroll then shows the
                // kept image instead of four full-screen passes at 1440p. While the colours fade to a new song's, it
                // draws directly instead, since the kept layer would have to be redrawn on every step anyway. (Not while
                // it's covered: there's nothing to draw then, and letting the layer go means 18 MB to find again after.)
                .graphicsLayer {
                    compositingStrategy = if (fading.value && !covered()) androidx.compose.ui.graphics.CompositingStrategy.Auto
                    else androidx.compose.ui.graphics.CompositingStrategy.Offscreen
                }
                .drawWithCache {
                // Gradients are rebuilt only when the size or colours change, not on every frame.
                val main = Brush.radialGradient(
                    listOf(glow.copy(alpha = glowAlpha), glow.copy(alpha = glowAlpha * 0.35f), Color.Transparent),
                    center = Offset(size.width * 0.15f, size.height * 0.02f),
                    radius = max(size.width, size.height) * 0.75f,
                )
                val far = Brush.radialGradient(
                    listOf(corner.copy(alpha = glowAlpha * 0.45f), Color.Transparent),
                    center = Offset(size.width * 1.05f, size.height * 0.85f),
                    radius = max(size.width, size.height) * 0.6f,
                )
                onDrawBehind {
                    if (covered()) return@onDrawBehind
                    drawRect(surface)
                    drawRect(main)
                    drawRect(far)
                    if (grain) with(Velvet) { drawPile(pileAlpha) }
                }
            },
        )
    }
}
