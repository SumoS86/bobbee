package app.bobbee.music.ui.screens.settings

import app.bobbee.music.data.SettingsPage
import androidx.activity.compose.BackHandler
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import app.bobbee.music.data.NameSplitter
import app.bobbee.music.ui.LocalActions
import app.bobbee.music.ui.components.RoundedField
import app.bobbee.music.ui.theme.LocalAppGraph

/**
 * How combined artist and genre tags are split: separators (words like "feat." only split between whole words)
 * and names kept whole, one per line. The library rebuilds as soon as it's saved; no rescan needed.
 */
@Composable
fun NamesSettings() {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val s = graph.settings.settings.value
    val d = NameSplitter
    fun text(list: List<String>?, default: List<String>) = (list ?: default).joinToString("\n")
    val saved = listOf(
        text(s.artistSeparators, d.DEFAULT_ARTIST_SEPARATORS),
        text(s.artistExceptions, d.DEFAULT_ARTIST_EXCEPTIONS),
        text(s.genreSeparators, d.DEFAULT_GENRE_SEPARATORS),
        text(s.genreExceptions, d.DEFAULT_GENRE_EXCEPTIONS),
    )
    var artistSeps by rememberSaveable { mutableStateOf(saved[0]) }
    var artistKeep by rememberSaveable { mutableStateOf(saved[1]) }
    var genreSeps by rememberSaveable { mutableStateOf(saved[2]) }
    var genreKeep by rememberSaveable { mutableStateOf(saved[3]) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    fun lines(t: String) = t.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
    val dirty = listOf(artistSeps, artistKeep, genreSeps, genreKeep).map(::lines) != saved.map(::lines)
    // Lists left as the built-in ones are saved as "built-in", so they follow future improvements to those lists.
    fun keep(t: String, default: List<String>) = lines(t).takeIf { it != default }
    fun save() {
        graph.settings.update {
            it.copy(
                artistSeparators = keep(artistSeps, d.DEFAULT_ARTIST_SEPARATORS),
                artistExceptions = keep(artistKeep, d.DEFAULT_ARTIST_EXCEPTIONS),
                genreSeparators = keep(genreSeps, d.DEFAULT_GENRE_SEPARATORS),
                genreExceptions = keep(genreKeep, d.DEFAULT_GENRE_EXCEPTIONS),
            )
        }
        actions.snack("Saved. The library is updating")
        actions.back()
    }

    // Leaving with unsaved changes asks first, so nothing typed is lost by accident.
    BackHandler(enabled = dirty) { leaving = true }

    SettingsScaffold(
        SettingsPage.Names.title,
        onBack = { if (dirty) leaving = true else actions.back() },
        actions = { TextButton(onClick = ::save, enabled = dirty, modifier = Modifier.padding(end = 8.dp)) { Text("Save") } },
    ) {
        SettingsGroup("Artists", first = true)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            RoundedField(artistSeps, { artistSeps = it }, label = "Split artists at", singleLine = false, minLines = 3)
            RoundedField(artistKeep, { artistKeep = it }, label = "Keep these artists together", singleLine = false, minLines = 3)
        }
        SettingsGroup("Genres")
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            RoundedField(genreSeps, { genreSeps = it }, label = "Split genres at", singleLine = false, minLines = 2)
            RoundedField(genreKeep, { genreKeep = it }, label = "Keep these genres together", singleLine = false, minLines = 2)
        }
        SettingsFooter(
            "Tags naming several artists or genres are split at these, one per line. Words like feat. only split between whole words. " +
                "Saving rebuilds the library straight away; no rescan needed.",
        )
        TextButton(onClick = {
            artistSeps = d.DEFAULT_ARTIST_SEPARATORS.joinToString("\n")
            artistKeep = d.DEFAULT_ARTIST_EXCEPTIONS.joinToString("\n")
            genreSeps = d.DEFAULT_GENRE_SEPARATORS.joinToString("\n")
            genreKeep = d.DEFAULT_GENRE_EXCEPTIONS.joinToString("\n")
        }) { Text("Reset to defaults") }
    }

    if (leaving) {
        AlertDialog(
            onDismissRequest = { leaving = false },
            title = { Text("Save your changes?") },
            text = { Text("The new splitting rules haven't been saved yet.") },
            confirmButton = { TextButton(onClick = { leaving = false; save() }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { leaving = false; actions.back() }) { Text("Discard") } },
        )
    }
}
