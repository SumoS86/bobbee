@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.bobbee.music.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PersonOff
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bobbee.music.data.ColorSource
import app.bobbee.music.data.ThemeMode
import app.bobbee.music.ui.components.AccentButton
import app.bobbee.music.ui.components.BobbeeMark
import app.bobbee.music.ui.components.EqBars
import app.bobbee.music.ui.components.ConnectedChoice
import app.bobbee.music.ui.components.MorphShape
import app.bobbee.music.ui.screens.settings.PresetSwatches
import app.bobbee.music.ui.screens.settings.label
import app.bobbee.music.ui.theme.LocalAppGraph
import app.bobbee.music.ui.theme.LocalIsDark
import app.bobbee.music.ui.theme.LocalPop
import app.bobbee.music.ui.theme.accentFill
import kotlinx.coroutines.launch

private enum class WelcomeStep { Hello, Music, Look }

/**
 * The first-run welcome: hello (what Bobbee is and its privacy promise), music access, and a look to start with.
 * With [onlyPermission] (the welcome was finished before, but music access has since been taken away) it's just the
 * music step. The look step changes the real settings, so the whole screen recolours as choices are made.
 */
@Composable
fun WelcomeScreen(
    hasPermission: Boolean,
    permissionDenials: Int,
    onAskPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onDone: () -> Unit,
    onlyPermission: Boolean = false,
) {
    val steps = remember(onlyPermission) {
        if (onlyPermission) listOf(WelcomeStep.Music)
        else listOfNotNull(WelcomeStep.Hello, WelcomeStep.Music.takeIf { !hasPermission }, WelcomeStep.Look)
    }
    var index by remember { mutableIntStateOf(0) }
    val step = steps[index.coerceIn(steps.indices)]
    fun next() = if (index < steps.lastIndex) index++ else onDone()

    BackHandler(enabled = index > 0) { index-- }
    // Granting access moves on by itself, whether from the dialog or from the app's system settings.
    LaunchedEffect(hasPermission) { if (hasPermission && step == WelcomeStep.Music) next() }

    val cs = MaterialTheme.colorScheme
    Surface(color = Color.Transparent, contentColor = cs.onSurface, modifier = Modifier.fillMaxSize()) {
        app.bobbee.music.ui.theme.VelvetBackdrop(glowStrength = 1.5f)
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp)) {
            Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
                if (steps.size > 1) StepDots(steps.size, index)
            }
            AnimatedContent(
                targetState = index,
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    (slideInHorizontally(tween(420)) { it / 4 * dir } + fadeIn(tween(320, delayMillis = 60)))
                        .togetherWith(slideOutHorizontally(tween(420)) { -it / 4 * dir } + fadeOut(tween(200)))
                },
                modifier = Modifier.weight(1f),
                label = "welcome",
            ) { i ->
                when (steps[i.coerceIn(steps.indices)]) {
                    WelcomeStep.Hello -> HelloStep(onNext = ::next)
                    WelcomeStep.Music -> MusicStep(permissionDenials, onAskPermission, onOpenAppSettings)
                    WelcomeStep.Look -> LookStep(onDone = onDone)
                }
            }
        }
    }
}

/** The step dots: the current one a wide pill, the rest small dots. */
@Composable
private fun StepDots(count: Int, current: Int) {
    val cs = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            val w by animateDpAsState(if (i == current) 24.dp else 8.dp, label = "dot")
            Box(Modifier.size(width = w, height = 8.dp).clip(CircleShape).background(if (i == current) cs.primary else cs.outlineVariant))
        }
    }
}

/** A step's layout: its content centred (scrolling on small screens), with its buttons kept at the bottom. */
@Composable
private fun StepLayout(buttons: @Composable () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) { content() }
        Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) { buttons() }
    }
}

@Composable
private fun HelloStep(onNext: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    StepLayout(
        buttons = {
            AccentButton(onClick = onNext, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text("Get started") }
        },
    ) {
        Spacer(Modifier.height(24.dp))
        BobbeeMark(Modifier.size(168.dp))
        Spacer(Modifier.height(28.dp))
        Text("Bobbee", style = MaterialTheme.typography.displayLarge)
        Spacer(Modifier.height(8.dp))
        Text(
            "A music player for the songs on your phone.",
            style = MaterialTheme.typography.titleMedium,
            color = cs.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(32.dp))
        Surface(color = cs.surfaceContainer.copy(alpha = 0.85f), shape = RoundedCornerShape(28.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(vertical = 8.dp)) {
                Promise(Icons.Rounded.PersonOff, "No account, no ads")
                Promise(Icons.Rounded.PhoneAndroid, "What you listen to stays on this phone")
                Promise(Icons.Rounded.CloudOff, "Nothing goes online unless you turn it on")
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Promise(icon: ImageVector, text: String) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(cs.secondaryContainer), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = cs.onSecondaryContainer, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(16.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun MusicStep(denials: Int, onAsk: () -> Unit, onOpenSettings: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    // After two refusals Android stops showing the dialog, so send people to the app's settings instead.
    val blocked = denials >= 2
    val morph = remember { Morph(MaterialShapes.Cookie9Sided, MaterialShapes.Flower) }
    val t = rememberInfiniteTransition(label = "music")
    val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2600), RepeatMode.Reverse), label = "p")
    val r by t.animateFloat(0f, 360f, infiniteRepeatable(tween(24000, easing = androidx.compose.animation.core.LinearEasing)), label = "r")
    StepLayout(
        buttons = {
            AccentButton(onClick = if (blocked) onOpenSettings else onAsk, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                Text(if (blocked) "Open app settings" else if (denials > 0) "Try again" else "Allow access to music")
            }
        },
    ) {
        Box(
            Modifier
                .size(176.dp)
                .graphicsLayer {
                    shape = MorphShape(morph, p, r)
                    clip = true
                }
                .background(cs.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.LibraryMusic, null, tint = cs.onPrimaryContainer, modifier = Modifier.size(64.dp))
        }
        Spacer(Modifier.height(32.dp))
        Text("Find your music", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Text(
            "Bobbee plays the songs stored on this phone. It reads them where they are, and never uploads them." +
                if (android.os.Build.VERSION.SDK_INT >= 33) " It also asks to show a notification while music plays." else "",
            style = MaterialTheme.typography.bodyLarge,
            color = cs.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (denials > 0) {
            Spacer(Modifier.height(20.dp))
            Surface(color = cs.errorContainer, contentColor = cs.onErrorContainer, shape = RoundedCornerShape(20.dp)) {
                Text(
                    if (blocked) "Android won't ask again. Turn on Music and audio in the app's Permissions, then come back."
                    else "Without access to your music there's nothing to play.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    textAlign = TextAlign.Center,
                )
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(
            "You can choose which folders to scan later, in Settings\u00A0›\u00A0Library.",
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun LookStep(onDone: () -> Unit) {
    val graph = LocalAppGraph.current
    val s by graph.settings.settings.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var restored by remember { mutableStateOf<String?>(null) }
    fun edit(block: (app.bobbee.music.data.Settings) -> app.bobbee.music.data.Settings) = graph.settings.update(block)
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            restored = graph.keeping.restore(uri).fold(
                onSuccess = { r -> "Restored ${r.listens} listens and ${r.playlists} playlists" },
                onFailure = { "That file isn't a Bobbee backup" },
            )
        }
    }
    StepLayout(
        buttons = {
            AccentButton(onClick = onDone, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text("Start listening") }
            TextButton(onClick = { restore.launch(arrayOf("application/json", "*/*")) }) {
                Text("Have a backup? Restore it")
            }
        },
    ) {
        Text("Make it yours", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            "You can change any of this later, in Settings\u00A0›\u00A0Appearance.",
            style = MaterialTheme.typography.bodyLarge,
            color = cs.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        LookPreview()
        Spacer(Modifier.height(24.dp))
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Theme", style = MaterialTheme.typography.titleMedium)
            ConnectedChoice(ThemeMode.entries.toList(), s.themeMode, { it.name }, { m -> edit { it.copy(themeMode = m) } }, Modifier.fillMaxWidth())
            if (LocalIsDark.current) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Pure black", style = MaterialTheme.typography.bodyLarge)
                        Text("Black backgrounds, for OLED screens", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                    }
                    Switch(s.pureBlack, { on -> edit { it.copy(pureBlack = on) } })
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("Colours from", style = MaterialTheme.typography.titleMedium)
            ConnectedChoice(ColorSource.entries.toList(), s.colorSource, { it.label }, { c -> edit { it.copy(colorSource = c) } }, Modifier.fillMaxWidth())
            Text(
                when (s.colorSource) {
                    ColorSource.Artwork -> "Bobbee recolours to match what's playing, and uses this colour the rest of the time:"
                    ColorSource.Wallpaper -> "Bobbee follows your wallpaper, and falls back to this colour:"
                    ColorSource.Preset -> "Bobbee always uses this colour:"
                },
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
            )
            PresetSwatches(s.preset, { p -> edit { it.copy(preset = p) } })
        }
        restored?.let {
            Spacer(Modifier.height(16.dp))
            Surface(color = cs.secondaryContainer, contentColor = cs.onSecondaryContainer, shape = RoundedCornerShape(20.dp)) {
                Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** A small "now playing" card in the chosen colours: the play button and the playing bars. */
@Composable
private fun LookPreview() {
    val cs = MaterialTheme.colorScheme
    val pop = LocalPop.current
    Surface(color = cs.surfaceContainerHigh, shape = CircleShape, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(52.dp).accentFill(pop.container, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.PlayArrow, null, tint = pop.content, modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Your favourite song", style = MaterialTheme.typography.titleMedium)
                Text("Sounds like this", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            }
            EqBars(cs.primary, Modifier.padding(end = 16.dp))
        }
    }
}
