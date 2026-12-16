@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.bobbee.music.ui.screens

import app.bobbee.music.ui.components.AccentButton

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bobbee.music.data.ArtLoader
import app.bobbee.music.data.ArtworkChange
import app.bobbee.music.data.ArtworkData
import app.bobbee.music.data.FileNamePattern
import app.bobbee.music.data.TagFields
import app.bobbee.music.data.ArtCache
import app.bobbee.music.data.TagMessages
import app.bobbee.music.data.TagWriter
import app.bobbee.music.ui.LocalActions
import app.bobbee.music.ui.components.Artwork
import app.bobbee.music.ui.components.EmptyState
import app.bobbee.music.ui.components.GroupRow
import app.bobbee.music.ui.theme.LocalAppGraph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jaudiotagger.tag.FieldKey
import java.io.ByteArrayOutputStream

/** One editable tag: how to show it, and whether it makes sense for several files at once. */
private class FieldDef(
    val label: String,
    val key: FieldKey,
    val get: (TagFields) -> String,
    val set: (TagFields, String) -> TagFields,
    val numeric: Boolean = false,
    val perSong: Boolean = false,
    val more: Boolean = false,
    val long: Boolean = false,
)

private val fieldDefs = listOf(
    FieldDef("Title", FieldKey.TITLE, { it.title }, { f, v -> f.copy(title = v) }, perSong = true),
    FieldDef("Artist", FieldKey.ARTIST, { it.artist }, { f, v -> f.copy(artist = v) }),
    FieldDef("Album", FieldKey.ALBUM, { it.album }, { f, v -> f.copy(album = v) }),
    FieldDef("Album artist", FieldKey.ALBUM_ARTIST, { it.albumArtist }, { f, v -> f.copy(albumArtist = v) }),
    FieldDef("Genre", FieldKey.GENRE, { it.genre }, { f, v -> f.copy(genre = v) }),
    FieldDef("Year", FieldKey.YEAR, { it.year }, { f, v -> f.copy(year = v) }, numeric = true),
    FieldDef("Track", FieldKey.TRACK, { it.track }, { f, v -> f.copy(track = v) }, numeric = true, perSong = true),
    FieldDef("Tracks", FieldKey.TRACK_TOTAL, { it.trackTotal }, { f, v -> f.copy(trackTotal = v) }, numeric = true),
    FieldDef("Disc", FieldKey.DISC_NO, { it.disc }, { f, v -> f.copy(disc = v) }, numeric = true),
    FieldDef("Discs", FieldKey.DISC_TOTAL, { it.discTotal }, { f, v -> f.copy(discTotal = v) }, numeric = true),
    FieldDef("Composer", FieldKey.COMPOSER, { it.composer }, { f, v -> f.copy(composer = v) }),
    FieldDef("BPM", FieldKey.BPM, { it.bpm }, { f, v -> f.copy(bpm = v) }, numeric = true),
    FieldDef("Comment", FieldKey.COMMENT, { it.comment }, { f, v -> f.copy(comment = v) }, more = true, long = true),
    FieldDef("Sort title as", FieldKey.TITLE_SORT, { it.titleSort }, { f, v -> f.copy(titleSort = v) }, perSong = true, more = true),
    FieldDef("Sort artist as", FieldKey.ARTIST_SORT, { it.artistSort }, { f, v -> f.copy(artistSort = v) }, more = true),
    FieldDef("Sort album as", FieldKey.ALBUM_SORT, { it.albumSort }, { f, v -> f.copy(albumSort = v) }, more = true),
    FieldDef("Sort album artist as", FieldKey.ALBUM_ARTIST_SORT, { it.albumArtistSort }, { f, v -> f.copy(albumArtistSort = v) }, more = true),
    FieldDef("Lyrics (plain or LRC)", FieldKey.LYRICS, { it.lyrics }, { f, v -> f.copy(lyrics = v) }, perSong = true, more = true, long = true),
)

/**
 * Edits the tags of one file, or of several at once (picked with a long-press). With several, a field that differs
 * between them shows "Multiple values", and only fields you change are written. Includes artwork, filling tags in
 * from file names, and undo from the message after saving.
 */
@Composable
fun TagEditorScreen(paths: List<String>) {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val library by graph.library.library.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    val batch = paths.size > 1
    // This editor's own place in the back stack (a second batch editor is another), for going back from it after a save.
    val entryId = (androidx.lifecycle.compose.LocalLifecycleOwner.current as? androidx.navigation.NavBackStackEntry)?.id
    val first = paths.firstOrNull()?.let { library.byPath[it] }

    val access = app.bobbee.music.ui.screens.settings.rememberFileAccess()
    var loaded by remember { mutableStateOf<Map<String, TagFields>?>(null) }
    var fields by remember { mutableStateOf(TagFields()) }
    var mixed by remember { mutableStateOf(emptySet<String>()) }
    // The tags that hold several values in every one of these files, where a semicolon goes between them.
    var several by remember { mutableStateOf(emptySet<FieldKey>()) }
    // Those some file has something in that can't be shown, and why some can't be changed.
    var unseen by remember { mutableStateOf(emptySet<FieldKey>()) }
    var locked by remember { mutableStateOf(emptyList<Throwable>()) }
    var changed by remember { mutableStateOf(emptySet<String>()) }
    var artwork by remember { mutableStateOf<ArtworkChange>(ArtworkChange.Keep) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var pattern by remember { mutableStateOf("%artist% - %title%") }
    var fillFromNames by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
    var keepDate by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    // Bumped by Undo, to show the files as they are again.
    var reads by remember { androidx.compose.runtime.mutableIntStateOf(0) }

    LaunchedEffect(paths, access, reads) {
        if (!access || paths.isEmpty()) return@LaunchedEffect
        val read = paths.associateWith { TagWriter.show(it) }
        if (read.values.any { it == null }) {
            failed = true
            return@LaunchedEffect
        }
        val all = read.mapValues { it.value!!.fields }
        val values = all.values.toList()
        var merged = TagFields()
        val differ = HashSet<String>()
        for (d in fieldDefs) {
            val distinct = values.map(d.get).distinct()
            if (distinct.size == 1) merged = d.set(merged, distinct[0]) else differ += d.label
        }
        loaded = all
        fields = merged
        mixed = differ
        several = read.values.map { it!!.several }.reduce(Set<FieldKey>::intersect)
        unseen = read.values.flatMapTo(HashSet()) { it!!.unseen }
        locked = read.values.mapNotNull { it!!.locked }
    }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val art = withContext(Dispatchers.IO) { loadImage(context, uri) }
            if (art == null) {
                actions.snack("Couldn't read that image")
            } else {
                artwork = ArtworkChange.Set(art)
                preview = BitmapFactory.decodeByteArray(art.bytes, 0, art.bytes.size)
            }
        }
    }

    val dirty = loaded != null && (changed.isNotEmpty() || artwork != ArtworkChange.Keep || fillFromNames)
    val radius by animateDpAsState(if (dirty) 14.dp else 24.dp, MaterialTheme.motionScheme.fastSpatialSpec(), label = "save")

    fun save() {
        val base = loaded ?: return
        saving = true
        // The app's scope: leaving the editor (a batch edit closes it as soon as it's done) mustn't stop it halfway.
        val context = context.applicationContext
        graph.scope.launch {
            // What takes each file's save back.
            val undos = ArrayList<TagWriter.Saved>()
            // Each file's date to put back, for telling MediaStore about them all at once afterwards (outside the write lock).
            val written = ArrayList<Pair<String, Long>>()
            val errors = ArrayList<Throwable>()
            for (path in paths) {
                var result = base.getValue(path)
                for (d in fieldDefs) if (d.label in changed) result = d.set(result, d.get(fields))
                if (fillFromNames) {
                    val name = library.byPath[path]?.fileName ?: path.substringAfterLast('/')
                    result = FileNamePattern.apply(result, name, pattern) ?: result
                }
                TagWriter.writeForUndo(context, path, result, keepDate, artwork).onFailure { errors += it }.onSuccess { saved ->
                    if (saved.canUndo) undos += saved
                    written += path to saved.date
                }
            }
            TagWriter.settle(context, written)
            saving = false
            paths.mapNotNull { library.byPath[it]?.albumId }.distinct().let { ids ->
                app.bobbee.music.data.ArtCache.forget(context, ids)
                graph.nowPlayingArt.forget(ids)
            }
            graph.library.retagged(paths)
            graph.player.reloadLyrics()
            val n = paths.size
            val msg = TagMessages.saved(n, errors)
            // Undo runs in the app's scope with the app's context: the editor closes after a batch edit (and may be left,
            // or the phone turned), which would cancel its own scope and leave the snackbar's Undo doing nothing.
            val app = context
            // Said once: this storage won't set files' dates, so "Keep the file's date" can't work on it.
            val said = if (keepDate && TagWriter.takeDatesNotice()) "$msg (this storage can't keep files' dates)" else msg
            actions.snack(said, if (undos.isNotEmpty()) "Undo" else null, long = true) {
                graph.scope.launch {
                    // A file where what this save wrote was changed again since (another edit) is left as it is now.
                    var changedSince = 0
                    var notUndone = 0
                    val putBack = ArrayList<Pair<String, Long>>()
                    for (saved in undos) {
                        TagWriter.undo(app, saved, keepDate)
                            .onSuccess { date -> if (date != null) putBack += saved.path to date else changedSince++ }
                            .onFailure { notUndone++ }
                    }
                    TagWriter.settle(app, putBack)
                    paths.mapNotNull { library.byPath[it]?.albumId }.distinct().let { ids ->
                        ArtCache.forget(context, ids)
                        graph.nowPlayingArt.forget(ids)
                    }
                    graph.library.retagged(undos.map { it.path })
                    graph.player.reloadLyrics()
                    // Still in the editor: it shows the tags and cover as they are now.
                    changed = emptySet()
                    preview = null
                    reads++
                    TagMessages.undone(undos.size, changedSince, notUndone)?.let { actions.snack(it) }
                }
            }
            if (errors.size < n) {
                val now = paths.associateWith { TagWriter.show(it) }
                loaded = now.mapValues { (path, shown) -> shown?.fields ?: base.getValue(path) }
                several = now.values.map { it?.several.orEmpty() }.reduce(Set<FieldKey>::intersect)
                unseen = now.values.flatMapTo(HashSet()) { it?.unseen.orEmpty() }
                changed = emptySet()
                artwork = ArtworkChange.Keep
                fillFromNames = false
                // Only from the editor: if it's been left meanwhile, going back would leave whatever's showing now.
                if (batch) actions.backFrom(entryId)
            }
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 4.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = actions::back, enabled = !saving) { Icon(Icons.Rounded.Close, contentDescription = "Close without saving") }
            Text(if (batch) "Edit ${paths.size} files" else "Edit tags", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).semantics { heading() })
            AccentButton(enabled = dirty && !saving, shape = RoundedCornerShape(radius), onClick = ::save) { Text(if (saving) "Saving…" else "Save") }
        }

        if (first == null) {
            EmptyState("Track not found", "It may have been moved or deleted.")
            return@Column
        }

        if (!access) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Editing tags changes the file itself, so Bobbee needs ${TagWriter.accessName}. Your music isn't uploaded anywhere.",
                    style = MaterialTheme.typography.bodyLarge,
                )
                AccentButton(onClick = app.bobbee.music.ui.screens.settings.rememberAskFileAccess()) { Text("Allow ${TagWriter.accessName}") }
            }
            return@Column
        }

        if (loaded == null) {
            Column(Modifier.fillMaxWidth().padding(48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (failed) Text("These tags can't be read.", style = MaterialTheme.typography.bodyLarge) else LoadingIndicator(Modifier.size(64.dp))
            }
            return@Column
        }

        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Artwork and what's being edited.
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                val shape = app.bobbee.music.ui.theme.corners(28.dp)
                val shown = preview
                when {
                    shown != null -> Image(shown.asImageBitmap(), null, Modifier.size(104.dp).clip(shape), contentScale = ContentScale.Crop)
                    artwork == ArtworkChange.Remove -> Artwork(null, Modifier.size(104.dp), shape)
                    else -> Artwork(first, Modifier.size(104.dp), shape)
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(if (batch) "${paths.size} files" else first.fileName, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (!batch) Text(first.formatLabel + " · %.1f MB".format(first.sizeBytes / 1_048_576f), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        AccentButton(onClick = { pickFile(actions) { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } }) {
                            Text("Artwork")
                        }
                        TextButton(onClick = { artwork = ArtworkChange.Remove; preview = null }) { Text("Remove") }
                    }
                }
            }

            TagMessages.locked(paths.size, locked)?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            }

            // Fill from file name.
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    app.bobbee.music.ui.components.RoundedField(pattern, { pattern = it; fillFromNames = false }, Modifier.weight(1f), label = "Fill from file name")
                    AccentButton(onClick = {
                        if (batch) {
                            fillFromNames = true
                        } else {
                            val filled = FileNamePattern.apply(fields, first.fileName, pattern)
                            if (filled == null) {
                                actions.snack("The file name doesn't match that pattern")
                            } else {
                                changed = changed + fieldDefs.filter { it.get(filled) != it.get(fields) }.map { it.label }
                                fields = filled
                            }
                        }
                    }) { Text("Fill") }
                }
                val example = FileNamePattern.parse(first.fileName, pattern)
                Text(
                    when {
                        fillFromNames -> "Each file's tags will be filled from its own name when you save."
                        example == null -> "Use %artist%, %title%, %album%, %track%, %year%, %genre%, %disc%. \"${first.fileName}\" doesn't match yet."
                        else -> example.entries.joinToString(" · ") { (k, v) -> "$k: $v" }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            }

            // The fields.
            val shownDefs = fieldDefs.filter { (!batch || !it.perSong) && (!it.more || showMore) }
            for (d in shownDefs) {
                Field(
                    label = d.label,
                    value = d.get(fields),
                    placeholder = if (d.label in mixed && d.label !in changed) "Multiple values" else null,
                    numeric = d.numeric,
                    singleLine = !d.long,
                    mono = d.label.startsWith("Lyrics"),
                ) { v ->
                    fields = d.set(fields, v)
                    changed = changed + d.label
                }
                if (d.key in several) {
                    Note("Several values, separated by semicolons")
                }
                if (d.key in unseen) Note(TagMessages.unseen(paths.size))
            }
            TextButton(onClick = { showMore = !showMore }) { Text(if (showMore) "Fewer fields" else "More fields") }
            GroupRow(
                index = 0, count = 1, title = "Keep file modified date",
                subtitle = "Sorting by date added stays the same",
                trailing = { Switch(checked = keepDate, onCheckedChange = null) },
                role = androidx.compose.ui.semantics.Role.Switch,
                onClick = { keepDate = !keepDate },
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** A line under a field. */
@Composable
private fun Note(text: String) =
    Text(text, Modifier.padding(start = 16.dp, bottom = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** An image from the gallery as artwork: JPEG, at most 1200 px across. */
private fun loadImage(context: android.content.Context, uri: Uri): ArtworkData? = runCatching {
    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val type = context.contentResolver.getType(uri)
    if (maxOf(bounds.outWidth, bounds.outHeight) <= 1200 && (type == "image/jpeg" || type == "image/png")) return ArtworkData(bytes, type)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1200) sample *= 2
    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
    val scale = 1200f / maxOf(decoded.width, decoded.height)
    val sized = if (scale < 1f) Bitmap.createScaledBitmap(decoded, (decoded.width * scale).toInt(), (decoded.height * scale).toInt(), true) else decoded
    val out = ByteArrayOutputStream()
    sized.compress(Bitmap.CompressFormat.JPEG, 90, out)
    ArtworkData(out.toByteArray(), "image/jpeg")
}.getOrNull()

@Composable
private fun Field(
    label: String,
    value: String,
    placeholder: String? = null,
    modifier: Modifier = Modifier.fillMaxWidth(),
    numeric: Boolean = false,
    singleLine: Boolean = true,
    mono: Boolean = false,
    onChange: (String) -> Unit,
) {
    app.bobbee.music.ui.components.RoundedField(
        value = value,
        onValueChange = onChange,
        modifier = modifier,
        label = label,
        placeholder = placeholder,
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 4,
        keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
        textStyle = if (mono) TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 20.sp) else MaterialTheme.typography.bodyLarge,
    )
}
