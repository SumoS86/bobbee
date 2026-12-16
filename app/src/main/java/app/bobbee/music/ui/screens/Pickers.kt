package app.bobbee.music.ui.screens

/** Opens a system file or photo picker, or says so if this phone has none (instead of crashing). */
internal fun pickFile(actions: app.bobbee.music.ui.UiActions, launch: () -> Unit) {
    try {
        launch()
    } catch (_: android.content.ActivityNotFoundException) {
        actions.snack("This phone has no file picker for that")
    }
}
