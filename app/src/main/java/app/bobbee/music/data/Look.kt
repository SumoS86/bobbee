package app.bobbee.music.data

/** The velvet texture on surfaces: none, the soft sheen only, or sheen and the fine pile grain. */
enum class VelvetFinish(val label: String) { Off("Off"), Sheen("Sheen"), Full("Full") }

/** How things move: Reduced is quick and plain, Standard settles without bounce, Expressive springs. */
enum class MotionStyle(val label: String) { Reduced("Reduced"), Standard("Standard"), Expressive("Expressive") }

/**
 * The effects the app draws. Each costs a little battery; all on is how Bobbee has always looked ([LookPresets.Pretty]).
 * Only these flags are stored; the mode shown in Settings is worked out from them ([LookPresets.modeOf]).
 */
data class Look(
    val velvet: VelvetFinish = VelvetFinish.Full,
    val motion: MotionStyle = MotionStyle.Expressive,
    /** The mini player's warp while swiping (Android 13+); without it, the card stretches and fades instead. */
    val warpShader: Boolean = true,
    /** The seekbar's wave drifting along while playing; without it, the wave holds still. */
    val waveAnimation: Boolean = true,
    /** The bouncing bars on the playing song in lists. */
    val playingBars: Boolean = true,
    /** The artwork morphing into a circle on pause and turning slowly while playing. */
    val artworkMotion: Boolean = true,
    /** Rows and cards fading and lifting in, one after another, when a screen opens. */
    val entrances: Boolean = true,
) {
    /** Each flag no higher than [cap]'s, so limiting never switches on something that's off. */
    fun limitedTo(cap: Look) = Look(
        velvet = minOf(velvet, cap.velvet),
        motion = minOf(motion, cap.motion),
        warpShader = warpShader && cap.warpShader,
        waveAnimation = waveAnimation && cap.waveAnimation,
        playingBars = playingBars && cap.playingBars,
        artworkMotion = artworkMotion && cap.artworkMotion,
        entrances = entrances && cap.entrances,
    )

    /** How many of the effects are on (the velvet finish and motion style count when above their lowest setting). */
    val effectsOn: Int
        get() = listOf(velvet != VelvetFinish.Off, motion != MotionStyle.Reduced, warpShader, waveAnimation, playingBars, artworkMotion, entrances)
            .count { it }

    companion object {
        const val EFFECTS = 7
    }
}

enum class LookMode(val label: String) { Performance("Performance"), Balanced("Balanced"), Pretty("Pretty"), Custom("Custom") }

object LookPresets {
    /** Everything on: how Bobbee has always looked. */
    val Pretty = Look()

    /** The springy motion stays; the grain and the warp go. */
    val Balanced = Look(velvet = VelvetFinish.Sheen, warpShader = false)

    /** Nothing that redraws every frame or overdraws surfaces. */
    val Performance = Look(
        velvet = VelvetFinish.Off,
        motion = MotionStyle.Reduced,
        warpShader = false,
        waveAnimation = false,
        playingBars = false,
        artworkMotion = false,
        entrances = false,
    )

    val all: Map<LookMode, Look> = linkedMapOf(LookMode.Performance to Performance, LookMode.Balanced to Balanced, LookMode.Pretty to Pretty)

    /** The preset [look] matches, or Custom. */
    fun modeOf(look: Look): LookMode = all.entries.firstOrNull { it.value == look }?.key ?: LookMode.Custom
}

/** What the phone asks for right now. */
data class DeviceLimits(
    val powerSave: Boolean = false,
    /** Running hot (thermal status moderate or worse). */
    val hot: Boolean = false,
    /** Android's "Remove animations" is on (animator duration scale 0). */
    val animationsOff: Boolean = false,
)

/**
 * The look actually used: the chosen one, limited to Performance while Battery Saver is on or the phone is hot (if
 * [auto] allows), and always without motion when Android's "Remove animations" is on. That last one is accessibility,
 * so it wins over any choice.
 */
fun effectiveLook(chosen: Look, auto: Boolean, device: DeviceLimits): Look {
    var look = chosen
    if (auto && (device.powerSave || device.hot)) look = look.limitedTo(LookPresets.Performance)
    if (device.animationsOff) {
        look = look.copy(
            motion = MotionStyle.Reduced,
            warpShader = false,
            waveAnimation = false,
            playingBars = false,
            artworkMotion = false,
            entrances = false,
        )
    }
    return look
}

/** The chosen effects, from the settings. */
val Settings.look: Look
    get() = Look(lookVelvet, lookMotion, lookWarp, lookWave, lookBars, lookArtworkMotion, lookEntrances)

/** These settings with [look]'s effects chosen. */
fun Settings.withLook(look: Look) = copy(
    lookVelvet = look.velvet,
    lookMotion = look.motion,
    lookWarp = look.warpShader,
    lookWave = look.waveAnimation,
    lookBars = look.playingBars,
    lookArtworkMotion = look.artworkMotion,
    lookEntrances = look.entrances,
)
