package app.bobbee.music.widget

import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.activity.ComponentActivity
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.lifecycle.lifecycleScope
import app.bobbee.music.BobbeeApp
import kotlinx.coroutines.launch

/**
 * Debug only: renders the widget's real RemoteViews at the small, wide and tall sizes on a plain backdrop, for
 * checking the widget on emulators that have no launcher. Start with
 * `am start -n app.bobbee.music/app.bobbee.music.widget.WidgetPreviewActivity`.
 */
@OptIn(ExperimentalGlanceRemoteViewsApi::class)
class WidgetPreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val density = resources.displayMetrics.density
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((24 * density).toInt(), (48 * density).toInt(), (24 * density).toInt(), (24 * density).toInt())
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(0xFF52606D.toInt())
            addView(column)
        })
        lifecycleScope.launch {
            (application as BobbeeApp).graph.widgets.refreshNow()
            val snap = WidgetStore.read(this@WidgetPreviewActivity)
            val art = WidgetStore.art(this@WidgetPreviewActivity)
            val button = WidgetStore.button(this@WidgetPreviewActivity)
            // `--ef w 329 --ef h 145`: just that size, in dp.
            val one = intent.getFloatExtra("w", 0f).takeIf { it > 0f }?.let { androidx.compose.ui.unit.DpSize(androidx.compose.ui.unit.Dp(it), androidx.compose.ui.unit.Dp(intent.getFloatExtra("h", 0f))) }
            for (size in one?.let(::listOf) ?: listOf(BobbeeWidget.SMALL, BobbeeWidget.WIDE, BobbeeWidget.WIDER, BobbeeWidget.TALL, BobbeeWidget.WIDE, BobbeeWidget.ROOMY, BobbeeWidget.SQUARISH)) {
                val empty = column.childCount == 4
                val result = GlanceRemoteViews().compose(this@WidgetPreviewActivity, size) {
                    WidgetContent(if (empty) WidgetSnapshot() else snap, art, button)
                }
                val view = result.remoteViews.apply(this@WidgetPreviewActivity, column)
                column.addView(
                    view,
                    LinearLayout.LayoutParams((size.width.value * density).toInt(), (size.height.value * density).toInt()).apply {
                        bottomMargin = (20 * density).toInt()
                    } as ViewGroup.LayoutParams,
                )
            }
        }
    }
}
