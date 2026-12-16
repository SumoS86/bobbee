package app.bobbee.music.ui.components

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect

/**
 * The "warp" used when the mini player is swiped away: the card stretches in the direction of travel, pinches
 * into a streak (most at its leading edge), its middle lags behind like it's being pulled through, and the colour
 * channels split slightly. Arriving runs the same effect backwards with a springy overshoot.
 *
 * On Android 13+ the pinch, bend and colour split are a GPU shader; older versions get the stretch and squash only.
 */
object Warp {
    private const val SHADER = """
        uniform shader content;
        uniform float2 size;
        uniform float amount;
        uniform float dir;

        half4 main(float2 p) {
            float a = clamp(amount, 0.0, 1.0);
            if (a < 0.001) { return content.eval(p); }
            float2 uv = p / size;
            float lead = dir > 0.0 ? uv.x : 1.0 - uv.x;
            float k = a * (0.3 + 0.7 * lead);
            float y = 0.5 + (uv.y - 0.5) / max(1.0 - 0.94 * k, 0.04);
            float mid = 1.0 - pow(abs(uv.y - 0.5) * 2.0, 2.0);
            float x = uv.x - dir * a * 0.12 * mid;
            if (y < 0.0 || y > 1.0 || x < 0.0 || x > 1.0) { return half4(0.0); }
            float2 q = float2(x, y) * size;
            float2 off = float2(dir * a * 16.0, 0.0);
            half4 c = content.eval(q);
            half4 r = content.eval(q - off);
            half4 b = content.eval(q + off);
            half alpha = max(c.a, max(r.a, b.a));
            return half4(r.r, c.g, b.b, alpha) * (1.0 - a * a * 0.85);
        }
    """

    private var shader: Any? = null

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun shader(): RuntimeShader = (shader as? RuntimeShader) ?: RuntimeShader(SHADER).also { shader = it }

    /**
     * Applies the warp to a graphics layer. [amount] 0 = normal, 1 = fully warped (gone); it may dip below 0 on a
     * springy arrival, which gives a small jelly bulge. [dir] is -1 when travelling left, +1 when travelling right.
     */
    fun GraphicsLayerScope.warp(amount: Float, dir: Float) {
        val a = amount
        val shaderOn = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && app.bobbee.music.ui.theme.LookNow.look.warpShader
        transformOrigin = TransformOrigin(if (dir < 0) 0f else 1f, 0.5f)
        // Stretch along the direction of travel; squash across it. The shader adds the pinch on newer Androids.
        scaleX *= 1f + (if (shaderOn) 0.28f else 0.45f) * a
        scaleY *= 1f - (if (shaderOn) 0.18f else 0.75f) * a
        if (!shaderOn) alpha *= (1f - a * a).coerceIn(0f, 1f)
        if (shaderOn && a > 0.002f) {
            val s = shader()
            s.setFloatUniform("size", size.width, size.height)
            s.setFloatUniform("amount", a)
            s.setFloatUniform("dir", dir)
            renderEffect = RenderEffect.createRuntimeShaderEffect(s, "content").asComposeRenderEffect()
        } else {
            renderEffect = null
        }
    }

    /**
     * "Switch off" for closing: squashes to a bright line, then shrinks to a point and fades — like an old TV.
     * [p] goes 0 → 1.
     */
    fun GraphicsLayerScope.switchOff(p: Float) {
        if (p <= 0f) return
        transformOrigin = TransformOrigin.Center
        val squash = (p / 0.55f).coerceIn(0f, 1f)
        val shrink = ((p - 0.55f) / 0.45f).coerceIn(0f, 1f)
        scaleY *= 1f - 0.96f * squash
        scaleX *= 1f - shrink
        alpha *= 1f - shrink * shrink
    }
}
