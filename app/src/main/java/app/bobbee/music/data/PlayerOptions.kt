package app.bobbee.music.data

/** How the seekbar is drawn. Wavy is Bobbee's own; whether its wave drifts is a Look effect. */
enum class SeekbarStyle(val label: String) { Wavy("Wavy"), Straight("Straight"), Thick("Thick") }

/**
 * What's behind the Immersive player. Artwork (the song's artwork, blurred, under a scrim of the page colour) is the
 * default since 0.8.0; Full-bleed has its own background.
 */
enum class PlayerBackground(val label: String) { Artwork("Artwork"), Velvet("Velvet"), Accent("Accent"), Gradient("Gradient") }

/** How the full player is laid out. */
enum class PlayerLayout(val label: String) { Immersive("Immersive"), FullBleed("Full-bleed") }

/** The mini player's artwork: round with its colours glowing behind the title, or the artwork shape turning. */
enum class MiniArtwork(val label: String) { Glow("Glow"), Spinning("Spinning") }

/** The mini player's progress: a ring around play, or a wavy seek bar in its own pill above it. */
enum class MiniSeekbar(val label: String) { Ring("Ring"), Wave("Wave") }

/** The two extra buttons in the media notification and on the lock screen, beside previous, play and next. */
enum class NotificationButtons(val label: String, val like: Boolean, val shuffle: Boolean, val repeat: Boolean) {
    LikeShuffle("Favourite, shuffle", true, true, false),
    LikeRepeat("Favourite, repeat", true, false, true),
    ShuffleRepeat("Shuffle, repeat", false, true, true),
    None("None", false, false, false),
}

/** The buttons in the row under the play button. */
enum class PlayerButton(val label: String) {
    Lyrics("Lyrics"), Queue("Queue"), Shuffle("Shuffle"), Repeat("Repeat"), Sound("Sound");

    companion object {
        /** The buttons that can go in the row. Queue isn't one any more: the queue opens from the Up next pill. */
        val choices = entries.filter { it != Queue }

        /** The row as it comes. */
        val defaults = listOf(Lyrics, Shuffle, Repeat, Sound)

        /**
         * Stored as names in order; unknown names (from a newer version) are skipped, and so is Queue, which older
         * versions saved but the row no longer shows. So is Like, a button until 0.13.0: the heart is by the title now.
         */
        fun parse(s: String): List<PlayerButton> =
            s.split(',').mapNotNull { n -> entries.firstOrNull { it.name == n.trim() } }.filter { it != Queue }.distinct()

        fun format(buttons: List<PlayerButton>): String = buttons.joinToString(",") { it.name }
    }
}

/** How tall song rows are in lists. */
enum class TrackRowSize(val label: String) { Comfortable("Comfortable"), Compact("Compact") }

/** What swiping a song does, one way (Settings › Gestures). */
enum class SwipeChoice(val label: String) {
    PlayNext("Play next"),
    AddToQueue("Add to queue"),
    AddToPlaylist("Add to a playlist…"),
    Like("Favourite"),
    Nothing("Nothing"),
}

/** Swiping a song in a playlist (or a vibe's list): both ways take it out, or only left does and right does as elsewhere. */
enum class PlaylistSwipe(val label: String) {
    BothRemove("Both ways remove"),
    LeftRemoves("Left removes, right as above"),
}

/** An extra line under a song's title and artist in lists. */
enum class TrackExtraLine(val label: String) { None("None"), Album("Album"), Format("Format"), Folder("Folder") }

/** How round corners are across the app: cards, rows, artwork and panels. Pills and circles stay as they are. */
enum class Roundness(val label: String, val scale: Float) { Sharper("Sharper", 0.5f), Default("Default", 1f), Rounder("Rounder", 1.4f) }
