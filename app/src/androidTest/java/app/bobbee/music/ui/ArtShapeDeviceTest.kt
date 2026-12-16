@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package app.bobbee.music.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import android.util.Log
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.graphics.shapes.Morph
import androidx.compose.material3.MaterialShapes
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.bobbee.music.data.ArtShape
import app.bobbee.music.ui.components.MorphShape
import app.bobbee.music.ui.components.PlayerArtShape
import app.bobbee.music.ui.components.polygon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/**
 * The player's artwork outline, kept per morph progress and sized and turned for each step, is the same outline the
 * morph gave worked out from scratch (main's [MorphShape]): the very same points, so the very same pixels.
 */
@RunWith(AndroidJUnit4::class)
class ArtShapeDeviceTest {
    private val density = Density(2.75f)

    private fun points(o: Outline): FloatArray = (o as Outline.Generic).path.asAndroidPath().approximate(0.1f)

    @Test fun theKeptOutlineTurnsAsTheMorphDid() {
        for (art in listOf(ArtShape.Cookie, ArtShape.Scallop, ArtShape.Sunny)) {
            val morph = Morph(art.polygon(), MaterialShapes.Circle)
            val progress = mutableFloatStateOf(0f)
            val rotation = mutableFloatStateOf(0f)
            @Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")
            val shape = PlayerArtShape(morph, progress, { rotation.floatValue }, true)
            for (size in listOf(Size(158f, 158f), Size(900f, 900f), Size(300f, 360f))) for (p in listOf(0f, 0.37f, 1f)) for (r in listOf(0f, 0.375f, 37.5f, 200f, 359.6f)) {
                progress.floatValue = p
                rotation.floatValue = r
                val was = points(MorphShape(morph, p, r).createOutline(size, LayoutDirection.Ltr, density))
                val now = points(shape.current().createOutline(size, LayoutDirection.Ltr, density))
                assertEquals("$art $size p=$p r=$r: points", was.size, now.size)
                val worst = was.indices.maxOf { abs(was[it] - now[it]) }
                assertTrue("$art $size p=$p r=$r: off by $worst", worst == 0f)
            }
        }
    }

    /**
     * Drawn: artwork filled into the kept, turned outline and into the outline worked out from scratch (main's way) at
     * the same angle comes out as the same pixels, at the mini player's size and the full player's.
     */
    @Test fun theTurnedArtworkDrawsTheSamePixels() {
        for (side in listOf(132, 1176)) {
            // A picture with detail everywhere, so any difference in the edge shows.
            val art = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
            val px = IntArray(side * side) { i ->
                val x = i % side
                val y = i / side
                0xFF000000.toInt() or ((x * 255 / side) shl 16) or ((y * 255 / side) shl 8) or (((x xor y) * 37) and 0xFF)
            }
            art.setPixels(px, 0, side, 0, 0, side, side)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
            val size = Size(side.toFloat(), side.toFloat())
            fun draw(o: Outline): IntArray {
                val b = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
                Canvas(b).drawPath((o as Outline.Generic).path.asAndroidPath(), paint)
                return IntArray(side * side).also { b.getPixels(it, 0, side, 0, 0, side, side) }
            }
            for (shapeArt in listOf(ArtShape.Cookie, ArtShape.Scallop, ArtShape.Sunny)) {
                val morph = Morph(shapeArt.polygon(), MaterialShapes.Circle)
                val progress = mutableFloatStateOf(0f)
                val rotation = mutableFloatStateOf(0f)
                @Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")
                val shape = PlayerArtShape(morph, progress, { rotation.floatValue }, true)
                for (p in listOf(0f, 1f)) for (r in listOf(7.3f, 37.5f, 123.4f, 271.9f)) {
                    progress.floatValue = p
                    rotation.floatValue = r
                    val was = draw(MorphShape(morph, p, r).createOutline(size, LayoutDirection.Ltr, density))
                    val now = draw(shape.current().createOutline(size, LayoutDirection.Ltr, density))
                    var differing = 0
                    var worst = 0
                    for (i in was.indices) if (was[i] != now[i]) {
                        differing++
                        for (shift in intArrayOf(0, 8, 16, 24)) worst = maxOf(worst, abs((was[i] ushr shift and 0xFF) - (now[i] ushr shift and 0xFF)))
                    }
                    Log.i("ArtShapePixels", "$shapeArt side=$side p=$p r=$r: $differing of ${was.size} pixels differ, by at most $worst")
                    assertEquals("$shapeArt side=$side p=$p r=$r: pixels that differ (by up to $worst)", 0, differing)
                }
            }
        }
    }

    /** Travelling from the round Glow artwork: [PlayerArtShape.current] with a circle amount matches too. */
    @Test fun theTravellingOutlineMatchesToo() {
        val morph = Morph(ArtShape.Cookie.polygon(), MaterialShapes.Circle)
        val progress = mutableFloatStateOf(0.2f)
        val rotation = mutableFloatStateOf(91f)
        @Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")
        val shape = PlayerArtShape(morph, progress, { rotation.floatValue }, true)
        for (c in listOf(0f, 0.5f, 1f)) {
            val p = 0.2f + 0.8f * c
            val was = points(MorphShape(morph, p, 91f).createOutline(Size(500f, 500f), LayoutDirection.Ltr, density))
            val now = points(shape.current(c).createOutline(Size(500f, 500f), LayoutDirection.Ltr, density))
            assertEquals(was.size, now.size)
            assertTrue(was.indices.maxOf { abs(was[it] - now[it]) } == 0f)
        }
    }
}
