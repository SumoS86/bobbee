package app.bobbee.music.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ArrowDownward
import app.bobbee.music.ui.theme.LocalPop
import app.bobbee.music.ui.theme.accentFill
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.Normalizer

/** Where a letter starts in a sorted list: its [label] ("A", "#") and the index of its first item. */
data class ScrollSection(val label: String, val index: Int)

/**
 * The letter sections of a list already sorted by [key] (as the library sorts: accents ignored, numbers first).
 * Each item's letter is the first character of its key with accents removed. Digits and symbols are "#", and letters
 * from scripts other than Latin share "•", so a large CJK library doesn't turn the rail into hundreds of marks.
 */
fun <T> letterSections(items: List<T>, key: (T) -> String): List<ScrollSection> {
    val out = ArrayList<ScrollSection>()
    items.forEachIndexed { i, item ->
        val label = letterOf(key(item))
        if (out.lastOrNull()?.label != label) out += ScrollSection(label, i)
    }
    return out
}

private val marks = Regex("\\p{Mn}+")

internal fun letterOf(text: String): String {
    val c = text.trimStart().firstOrNull() ?: return "#"
    // Plain ASCII needs no normalising, and it's most titles: this runs for every item of a 20,000-song list.
    if (c < '\u0080') return if (c.isLetter()) c.uppercaseChar().toString() else "#"
    val base = Normalizer.normalize(c.toString(), Normalizer.Form.NFD).replace(marks, "").uppercase().firstOrNull() ?: return "#"
    return when {
        base in 'A'..'Z' -> base.toString()
        base.isLetter() -> "•"
        else -> "#"
    }
}

/**
 * A letter rail along the right edge of a long list. It shows while the list scrolls and fades out a moment after.
 * While it shows, dragging along it (or tapping it) jumps the list letter by letter. A lit bubble beside the finger
 * shows the letter, and each new letter gives a light tick. Hidden for short lists.
 *
 * [firstVisible] and [isScrolling] are read only in layout and in a derived state, so scrolling the list doesn't
 * recompose the rail.
 */
@Composable
fun FastScroller(
    sections: List<ScrollSection>,
    itemCount: Int,
    firstVisible: () -> Int,
    isScrolling: () -> Boolean,
    onJump: suspend (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (itemCount < MIN_ITEMS || sections.size < 3) return
    val cs = MaterialTheme.colorScheme
    val pop = LocalPop.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val jump by rememberUpdatedState(onJump)

    var dragging by remember { mutableStateOf(false) }
    var dragY by remember { mutableFloatStateOf(0f) }
    var current by remember { mutableIntStateOf(-1) }
    val scrolling by remember { derivedStateOf { isScrolling() } }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(scrolling, dragging) {
        if (scrolling || dragging) shown = true
        else {
            delay(1400)
            shown = false
        }
    }
    val alpha by animateFloatAsState(if (shown) 1f else 0f, label = "rail")
    val thumbWidth by animateDpAsState(if (dragging) 8.dp else 5.dp, label = "thumb")

    BoxWithConstraints(modifier.fillMaxHeight().width(RAIL_TOUCH).padding(vertical = 12.dp)) {
        val density = LocalDensity.current
        val railPx = with(density) { maxHeight.toPx() }
        val thumbPx = with(density) { THUMB_HEIGHT.toPx() }

        fun pick(y: Float) {
            val f = (y / railPx).coerceIn(0f, 0.9999f)
            val i = (f * sections.size).toInt()
            dragY = y.coerceIn(0f, railPx)
            if (i != current) {
                current = i
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                scope.launch { jump(sections[i].index) }
            }
        }

        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer { this.alpha = alpha }
                .semantics { contentDescription = "Letters: drag to jump" }
                .then(
                    if (!shown) Modifier
                    else Modifier.pointerInput(sections) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            dragging = true
                            current = -1
                            pick(down.position.y)
                            do {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (change.positionChange().y != 0f) pick(change.position.y)
                                change.consume()
                            } while (change.pressed)
                            dragging = false
                        }
                    },
                ),
        ) {
            // The track and the thumb, on the rail's right edge.
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 6.dp)
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(cs.onSurface.copy(alpha = 0.08f), CircleShape),
            )
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 5.dp)
                    .offset {
                        val y = if (dragging) dragY - thumbPx / 2f
                        else firstVisible().toFloat() / itemCount.coerceAtLeast(1) * (railPx - thumbPx)
                        IntOffset(0, y.coerceIn(0f, railPx - thumbPx).toInt())
                    }
                    .size(width = thumbWidth, height = THUMB_HEIGHT)
                    .background(if (dragging) pop.container else cs.onSurfaceVariant.copy(alpha = 0.7f), CircleShape),
            )
        }

        // The letter bubble, beside the finger while dragging.
        if (dragging && current in sections.indices) {
            val bubblePx = with(density) { BUBBLE.toPx() }
            Box(
                Modifier
                    .offset {
                        // requiredSize centres the bubble over the narrow rail; this moves it to sit just left of it.
                        IntOffset(
                            -(with(density) { (BUBBLE - 8.dp).roundToPx() }),
                            (dragY - bubblePx / 2f).coerceIn(0f, railPx - bubblePx).toInt(),
                        )
                    }
                    .requiredSize(BUBBLE)
                    .accentFill(pop.container, RoundedCornerShape(topStart = 32.dp, bottomStart = 32.dp, topEnd = 32.dp, bottomEnd = 8.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(sections[current].label, style = MaterialTheme.typography.headlineMedium, color = pop.content)
            }
        }
    }
}

private const val MIN_ITEMS = 40
private val RAIL_TOUCH = 36.dp
private val THUMB_HEIGHT = 44.dp
private val BUBBLE = 64.dp

/**
 * "Now playing": a pill that appears when the playing song is in this list but scrolled out of view, pointing the way
 * to it. Tapping it scrolls back. [indexOf] maps a song's path to its index in the list (or -1).
 * [visibleItems] is read only inside a derived state, so scrolling recomposes this only when it appears or hides.
 */
@Composable
fun JumpToPlaying(
    indexOf: (String) -> Int,
    visibleItems: () -> IntRange,
    onJump: suspend (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val mark = LocalNowPlaying.current
    val scope = rememberCoroutineScope()
    val target by remember(mark) {
        derivedStateOf {
            val path = mark.value.path ?: return@derivedStateOf null
            val i = indexOf(path)
            val range = visibleItems()
            when {
                i < 0 || range.isEmpty() -> null
                i < range.first -> i to true   // above: the arrow points up
                i > range.last -> i to false
                else -> null
            }
        }
    }
    val cs = MaterialTheme.colorScheme
    androidx.compose.animation.AnimatedVisibility(
        visible = target != null,
        modifier = modifier,
        enter = androidx.compose.animation.scaleIn(initialScale = 0.8f) + androidx.compose.animation.fadeIn(),
        exit = androidx.compose.animation.scaleOut(targetScale = 0.8f) + androidx.compose.animation.fadeOut(),
    ) {
        var last by remember { mutableStateOf(0 to false) }
        target?.let { last = it }
        androidx.compose.material3.Surface(
            onClick = { scope.launch { onJump(last.first) } },
            shape = CircleShape,
            color = cs.secondaryContainer,
            contentColor = cs.onSecondaryContainer,
            shadowElevation = 3.dp,
        ) {
            androidx.compose.foundation.layout.Row(
                Modifier.padding(start = 14.dp, end = 16.dp, top = 9.dp, bottom = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
            ) {
                EqBars(cs.onSecondaryContainer, playing = mark.value.isPlaying)
                Text("Now playing", style = MaterialTheme.typography.labelLarge)
                androidx.compose.material3.Icon(
                    if (last.second) androidx.compose.material.icons.Icons.Rounded.ArrowUpward else androidx.compose.material.icons.Icons.Rounded.ArrowDownward,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
