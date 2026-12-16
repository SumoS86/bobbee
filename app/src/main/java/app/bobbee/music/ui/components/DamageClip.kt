package app.bobbee.music.ui.components

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.draw
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ObserverModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.observeReads
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.requireLayoutDirection
import androidx.compose.ui.node.requireView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Keeps a change inside this element (a layer turning, say) from redrawing the whole window. The window is redrawn
 * only where something changed, but a Compose layer never tells the renderer it stays within its bounds (it clips to
 * an outline instead), so any change in one counts as the whole window. Drawn through a render node that does clip to
 * its bounds, a change inside counts only as this element's own rectangle. Nothing is drawn past the bounds widened by
 * [outset] on every side: room for what the element draws outside its box, and for the clip's own edge, which isn't
 * smoothed, so where something is drawn right up to the bounds and the element is turned, a little room keeps it smooth.
 *
 * It only helps a layer's own changes (where it is, its size, alpha or shape). A change in what's drawn makes the whole
 * window be recorded again, which counts as all of it; for drawing that changes by itself, see [drawAlone].
 */
fun Modifier.damageClip(outset: Dp = 0.dp): Modifier = this then DamageClipElement(outset, null)

/**
 * Draws [onDraw] in place of this element's content, the way [damageClip] draws, and redraws it by itself whenever
 * anything [onDraw] reads changes: just this drawing, without recording the window again, so the change counts only as
 * this element's rectangle (widened by [outset]). Where there's no render node to draw through, it's drawn straight in
 * and redrawn as any drawing is.
 */
fun Modifier.drawAlone(outset: Dp = 0.dp, onDraw: DrawScope.() -> Unit): Modifier = this then DamageClipElement(outset, onDraw)

private class DamageClipElement(val outset: Dp, val onDraw: (DrawScope.() -> Unit)?) : ModifierNodeElement<DamageClipNode>() {
    override fun create() = DamageClipNode(outset, onDraw)
    override fun update(node: DamageClipNode) {
        node.outset = outset
        node.onDraw = onDraw
        node.invalidateDraw()
    }
    override fun hashCode(): Int = outset.hashCode() * 31 + onDraw.hashCode()
    override fun equals(other: Any?): Boolean = other is DamageClipElement && other.outset == outset && other.onDraw === onDraw
}

private class DamageClipNode(var outset: Dp, var onDraw: (DrawScope.() -> Unit)?) : Modifier.Node(), DrawModifierNode, ObserverModifierNode {
    private var clipNode: android.graphics.RenderNode? = null
    private val alone = CanvasDrawScope()

    /** The size [onDraw] was last drawn at, in whole pixels (0 until it's drawn through the render node). */
    private var drawnW = 0
    private var drawnH = 0

    override fun ContentDrawScope.draw() {
        val content = this
        val target = drawContext.canvas.nativeCanvas
        val w = size.width.roundToInt()
        val h = size.height.roundToInt()
        val own = onDraw
        if (!target.isHardwareAccelerated || w <= 0 || h <= 0) {
            drawnW = 0
            if (own != null) own() else drawContent()
            return
        }
        val rn = clipNode ?: android.graphics.RenderNode("damageClip").also { clipNode = it }
        val o = ceil(outset.toPx()).toInt()
        rn.setPosition(-o, -o, w + o, h + o)
        rn.clipToBounds = true
        if (own != null) {
            drawnW = w
            drawnH = h
            // Read on its own, not as part of the drawing around it: a change redraws only this (see [redraw]).
            Snapshot.withoutReadObservation { record(rn, w, h, o, own) }
        } else {
            val recording = rn.beginRecording(w + o * 2, h + o * 2)
            try {
                recording.translate(o.toFloat(), o.toFloat())
                draw(this, layoutDirection, Canvas(recording), size, drawContext.graphicsLayer) { content.drawContent() }
            } finally {
                rn.endRecording()
            }
        }
        target.drawRenderNode(rn)
    }

    private fun record(rn: android.graphics.RenderNode, w: Int, h: Int, o: Int, own: DrawScope.() -> Unit) {
        val recording = rn.beginRecording(w + o * 2, h + o * 2)
        try {
            recording.translate(o.toFloat(), o.toFloat())
            observeReads {
                alone.draw(requireDensity(), requireLayoutDirection(), Canvas(recording), androidx.compose.ui.geometry.Size(w.toFloat(), h.toFloat())) { own() }
            }
        } finally {
            rn.endRecording()
        }
    }

    /** Something [onDraw] read changed: draws it again into its own node and asks for a frame, as a layer's move does. */
    override fun onObservedReadsChanged() {
        val rn = clipNode
        val own = onDraw
        if (rn == null || own == null || drawnW == 0) {
            invalidateDraw()
            return
        }
        record(rn, drawnW, drawnH, ceil(outset.value * requireDensity().density).toInt(), own)
        val view = requireView()
        view.parent?.onDescendantInvalidated(view, view)
    }

    override fun onDetach() {
        clipNode?.discardDisplayList()
        clipNode = null
        drawnW = 0
    }
}
