package app.bobbee.music.widget

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartService
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import app.bobbee.music.BobbeeApp
import app.bobbee.music.MainActivity
import app.bobbee.music.R
import app.bobbee.music.playback.PlaybackService

/**
 * Bobbee's home-screen widget. It adapts to its size:
 *  - small (2×2): the cover, with the play button in its corner;
 *  - wide (4×2 and wider): the cover, as tall as the widget, beside the title, artist and like, over the controls;
 *  - tall (4×3 and up, and squarer ones): the cover and titles above the controls, and what's up next.
 * Colours come from the song's artwork, for light and dark. Before anything has played it shows Bobbee's mark.
 */
class BobbeeWidget : GlanceAppWidget() {
    // Laid out for its real size, so covers stay square whatever the launcher's cells measure.
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        // What's playing right now, in case this widget has only just been placed.
        (context.applicationContext as BobbeeApp).graph.widgets.refreshNow()
        // Glance runs this once and then keeps the widget composed for a while, so what it shows is read as it changes:
        // a play, pause or skip in that time would otherwise not appear.
        provideContent {
            val shown by WidgetStore.shown.collectAsState()
            WidgetContent(shown.snap, shown.art, shown.button)
        }
    }

    /** The sizes the debug preview draws. */
    companion object {
        val SMALL = DpSize(120.dp, 120.dp)
        val WIDE = DpSize(250.dp, 110.dp)
        val WIDER = DpSize(320.dp, 110.dp)
        val TALL = DpSize(250.dp, 250.dp)

        /** 4×2 on a Samsung phone, whose home screen then draws it at five sixths of that. */
        val ROOMY = DpSize(430.dp, 228.dp)
        val SQUARISH = DpSize(230.dp, 190.dp)
    }
}

class BobbeeWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = BobbeeWidget()
}

/** From this height there's room for what's up next under the cover and the controls. */
private val TALL_FROM = 236.dp

/** The room the title and controls need beside a cover as tall as the widget. Squarer than that, they go under it. */
private val BESIDE = 140.dp

/** The room previous, play, next and the heart need in one row. With less, the heart goes beside the title. */
private val ROW_OF_FOUR = 150.dp

/** Too low for the controls to go under the cover: they're beside it, and the cover gives way if it must. */
private val LOW = 150.dp

/** The widget's layout for [snap], chosen by its size. Also used by the debug preview. */
@Composable
fun WidgetContent(snap: WidgetSnapshot, art: android.graphics.Bitmap?, button: android.graphics.Bitmap?) {
    val size = LocalSize.current
    val c = WidgetColours(snap)
    val open = actionStartActivity<MainActivity>()
    val root = GlanceModifier.fillMaxSize().cornerRadius(28.dp).background(c.surface)
    when {
        snap.isEmpty -> Box(root.clickable(open), contentAlignment = Alignment.Center) { EmptyWidget(c) }
        size.width < 200.dp -> Box(root.clickable(open)) { SmallWidget(snap, art, button, c) }
        size.height < LOW || (size.height < TALL_FROM && size.width - size.height >= BESIDE) -> {
            val pad = if (size.height < LOW) 10.dp else 14.dp
            Row(root.clickable(open).padding(pad), verticalAlignment = Alignment.CenterVertically) { WideWidget(snap, art, button, c, pad) }
        }
        else -> Column(root.clickable(open).padding(14.dp)) { TallWidget(snap, art, button, c) }
    }
}

private class WidgetColours(s: WidgetSnapshot) {
    val surface = ColorProvider(day = Color(s.surfaceDay), night = Color(s.surfaceNight))
    val text = ColorProvider(day = Color(s.textDay), night = Color(s.textNight))
    val sub = ColorProvider(day = Color(s.subDay), night = Color(s.subNight))
    val onPop = ColorProvider(day = Color(s.popContent), night = Color(s.popContent))
}

@Composable
private fun EmptyWidget(c: WidgetColours) {
    // The app's own name, from its launcher label.
    val name = androidx.glance.LocalContext.current.getString(R.string.app_name)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Image(ImageProvider(R.drawable.widget_mark), name, GlanceModifier.size(48.dp))
        Spacer(GlanceModifier.height(6.dp))
        Text(name, style = TextStyle(color = c.text, fontSize = 16.sp, fontWeight = FontWeight.Bold))
        Text("Tap to start listening", style = TextStyle(color = c.sub, fontSize = 12.sp))
    }
}

@Composable
private fun Cover(art: android.graphics.Bitmap?, modifier: GlanceModifier, radius: androidx.compose.ui.unit.Dp) {
    if (art != null) {
        Image(ImageProvider(art), null, modifier.cornerRadius(radius), contentScale = ContentScale.Crop)
    } else {
        Box(modifier.cornerRadius(radius).background(ColorProvider(day = Color(0x22000000), night = Color(0x22FFFFFF))), contentAlignment = Alignment.Center) {
            Image(ImageProvider(R.drawable.widget_mark), null, GlanceModifier.size(36.dp))
        }
    }
}

/** The play button: Bobbee's accent as a picture, with the play or pause icon on top. */
@Composable
private fun PlayButton(snap: WidgetSnapshot, button: android.graphics.Bitmap?, c: WidgetColours, size: androidx.compose.ui.unit.Dp) {
    val context = LocalContext.current
    Box(
        GlanceModifier.size(size)
            .clickable(mediaKey(context, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, foreground = !snap.playing))
            .semantics { contentDescription = if (snap.playing) "Pause" else "Play" },
        contentAlignment = Alignment.Center,
    ) {
        if (button != null) Image(ImageProvider(button), null, GlanceModifier.fillMaxSize())
        Image(
            ImageProvider(if (snap.playing) R.drawable.widget_pause else R.drawable.widget_play), null,
            GlanceModifier.size(size * 0.38f), colorFilter = ColorFilter.tint(c.onPop),
        )
    }
}

@Composable
private fun SmallWidget(snap: WidgetSnapshot, art: android.graphics.Bitmap?, button: android.graphics.Bitmap?, c: WidgetColours) {
    Cover(art, GlanceModifier.fillMaxSize(), 28.dp)
    Box(GlanceModifier.fillMaxSize().padding(4.dp), contentAlignment = Alignment.BottomEnd) {
        PlayButton(snap, button, c, 60.dp)
    }
}

/** The heart, at the end of [modifier]'s room. */
@Composable
private fun Like(snap: WidgetSnapshot, c: WidgetColours, modifier: GlanceModifier, align: Alignment = Alignment.Center) {
    Box(
        modifier
            .clickable(actionRunCallback<LikeAction>(actionParametersOf(LikeAction.path to (snap.path ?: ""))))
            .semantics { contentDescription = if (snap.liked) "Remove from favourites" else "Favourite" },
        contentAlignment = align,
    ) {
        Image(
            ImageProvider(if (snap.liked) R.drawable.widget_heart else R.drawable.widget_heart_outline), null,
            GlanceModifier.size(23.dp), colorFilter = ColorFilter.tint(if (snap.liked) c.text else c.sub),
        )
    }
}

/**
 * Previous, play and next. Play is in the middle, unless [lead] is given: then previous starts that far in, under the
 * titles, and the heart is at the other end of the row. The room round the icons is theirs to tap too.
 */
@Composable
private fun Controls(snap: WidgetSnapshot, button: android.graphics.Bitmap?, c: WidgetColours, play: androidx.compose.ui.unit.Dp, lead: androidx.compose.ui.unit.Dp? = null) {
    val context = LocalContext.current
    Row(GlanceModifier.fillMaxWidth().height(play), verticalAlignment = Alignment.CenterVertically) {
        Box(
            (if (lead != null) GlanceModifier.width(lead + SkipWidth + SkipGap) else GlanceModifier.defaultWeight()).fillMaxHeight()
                .clickable(mediaKey(context, KeyEvent.KEYCODE_MEDIA_PREVIOUS, foreground = false)).semantics { contentDescription = "Previous" }
                .padding(end = SkipGap),
            contentAlignment = Alignment.CenterEnd,
        ) { SkipIcon(R.drawable.widget_previous, c) }
        PlayButton(snap, button, c, play)
        Box(
            GlanceModifier.defaultWeight().fillMaxHeight()
                .clickable(mediaKey(context, KeyEvent.KEYCODE_MEDIA_NEXT, foreground = false)).semantics { contentDescription = "Next" }
                .padding(start = SkipGap),
            contentAlignment = Alignment.CenterStart,
        ) { SkipIcon(R.drawable.widget_next, c) }
        if (lead != null) Like(snap, c, GlanceModifier.width(44.dp).fillMaxHeight(), Alignment.CenterEnd)
    }
}

/** Between the play button's picture (which has a soft glow round it) and the icons beside it. */
private val SkipGap = 17.dp
private val SkipWidth = 12.dp

@Composable
private fun SkipIcon(icon: Int, c: WidgetColours) =
    Image(ImageProvider(icon), null, GlanceModifier.width(SkipWidth).height(SkipWidth * 2), colorFilter = ColorFilter.tint(c.text))

@Composable
private fun Titles(snap: WidgetSnapshot, c: WidgetColours, big: Boolean) {
    Text(snap.title, maxLines = if (big) 2 else 1, style = TextStyle(color = c.text, fontSize = if (big) 18.sp else 15.sp, fontWeight = FontWeight.Bold))
    Text(snap.artist, maxLines = 1, style = TextStyle(color = c.sub, fontSize = if (big) 14.sp else 13.sp))
}

@Composable
private fun androidx.glance.layout.RowScope.WideWidget(
    snap: WidgetSnapshot,
    art: android.graphics.Bitmap?,
    button: android.graphics.Bitmap?,
    c: WidgetColours,
    pad: androidx.compose.ui.unit.Dp,
) {
    val size = LocalSize.current
    val big = size.height >= LOW
    val gap = if (big) 16.dp else 12.dp
    // As tall as the widget, with the same margin all round, unless that leaves too little beside it.
    val side = minOf(size.height - pad * 2, size.width - pad * 2 - gap - (BESIDE - 18.dp))
    val beside = size.width - pad * 2 - side - gap
    Cover(art, GlanceModifier.size(side), 20.dp)
    if (beside >= ROW_OF_FOUR) {
        // The gap beside the cover is inside the column, so it's part of previous's tap area.
        Column(GlanceModifier.defaultWeight().fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
            Column(GlanceModifier.fillMaxWidth().padding(start = gap)) { Titles(snap, c, big) }
            Spacer(GlanceModifier.height(if (big) 12.dp else 6.dp))
            Controls(snap, button, c, 50.dp, lead = gap)
        }
    } else {
        Spacer(GlanceModifier.width(gap))
        Column(GlanceModifier.defaultWeight().fillMaxHeight()) {
            Row(GlanceModifier.fillMaxWidth().defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
                Column(GlanceModifier.defaultWeight()) { Titles(snap, c, big) }
                Like(snap, c, GlanceModifier.width(34.dp).height(40.dp), Alignment.CenterEnd)
            }
            Controls(snap, button, c, 50.dp)
        }
    }
}

@Composable
private fun androidx.glance.layout.ColumnScope.TallWidget(snap: WidgetSnapshot, art: android.graphics.Bitmap?, button: android.graphics.Bitmap?, c: WidgetColours) {
    val roomForNext = LocalSize.current.height >= TALL_FROM
    Row(GlanceModifier.fillMaxWidth().defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
        // What's left above the controls and "Up next".
        val rest = if (roomForNext) 132.dp else 104.dp
        val side = (LocalSize.current.height - rest).coerceAtMost(LocalSize.current.width * 0.45f)
        Cover(art, GlanceModifier.size(side), 24.dp)
        Spacer(GlanceModifier.width(14.dp))
        Column(GlanceModifier.defaultWeight()) { Titles(snap, c, big = true) }
    }
    Spacer(GlanceModifier.height(8.dp))
    Box(GlanceModifier.fillMaxWidth().height(64.dp), contentAlignment = Alignment.CenterEnd) {
        Controls(snap, button, c, 64.dp)
        Like(snap, c, GlanceModifier.width(44.dp).height(44.dp), Alignment.CenterEnd)
    }
    snap.next?.takeIf { roomForNext }?.let { n ->
        Spacer(GlanceModifier.height(8.dp))
        Text("Up next · $n", maxLines = 1, style = TextStyle(color = c.sub, fontSize = 12.sp))
    }
}

/**
 * A media button for the playback service, as Media3's own notification sends them: started in the foreground only
 * when it may start playback, so pressing play works even when Bobbee isn't running (it resumes the saved queue).
 * Each key gets its own identifier, so the four buttons' PendingIntents stay distinct.
 */
private fun mediaKey(context: Context, keyCode: Int, foreground: Boolean) = actionStartService(
    Intent(Intent.ACTION_MEDIA_BUTTON)
        .setComponent(ComponentName(context, PlaybackService::class.java))
        .setIdentifier("widget-key-$keyCode")
        .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, keyCode)),
    isForegroundService = foreground,
)

/** Liking or unliking the widget's song, from the widget's heart. */
class LikeAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val path = parameters[path]?.takeIf { it.isNotEmpty() } ?: return
        val graph = (context.applicationContext as BobbeeApp).graph
        val liked = graph.history.meta.value[path]?.liked == true
        graph.history.setLiked(path, !liked)
    }

    companion object {
        val path = ActionParameters.Key<String>("path")
    }
}
