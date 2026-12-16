package app.bobbee.music.ui.components

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType

/**
 * The app's vibrations, at the strength chosen in Settings ([strength], 0 is off and 1 is strongest). Provided as
 * Compose's haptic feedback, so every press, toggle and gesture threshold in the app follows the setting.
 * Uses the phone's crisp click effects where it has them, and a short buzz of matching strength where it doesn't.
 * Vibrations count as touch feedback, so turning touch feedback off in Android's own settings silences them too.
 */
class BobbeeHaptics(context: Context, private val strength: () -> Float) : HapticFeedback {
    private val vibrator: Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        }

    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
        play(hapticFeedbackType, strength())
    }

    /** Plays one press at [strength], for trying the setting out. */
    fun preview(strength: Float) = play(HapticFeedbackType.Confirm, strength)

    private fun play(type: HapticFeedbackType, strength: Float) {
        if (strength <= 0f) return
        val v = vibrator?.takeIf { it.hasVibrator() } ?: return
        // How firm each kind of feedback is, before the strength setting.
        val (primitive, weight) = when (type) {
            HapticFeedbackType.Confirm, HapticFeedbackType.LongPress, HapticFeedbackType.ToggleOn -> VibrationEffect.Composition.PRIMITIVE_CLICK to 1f
            HapticFeedbackType.ToggleOff, HapticFeedbackType.VirtualKey, HapticFeedbackType.ContextClick -> VibrationEffect.Composition.PRIMITIVE_CLICK to 0.75f
            HapticFeedbackType.GestureThresholdActivate -> VibrationEffect.Composition.PRIMITIVE_TICK to 1f
            HapticFeedbackType.SegmentTick, HapticFeedbackType.SegmentFrequentTick, HapticFeedbackType.TextHandleMove -> VibrationEffect.Composition.PRIMITIVE_TICK to 0.6f
            else -> VibrationEffect.Composition.PRIMITIVE_CLICK to 0.75f
        }
        val scale = (weight * strength).coerceIn(0.05f, 1f)
        val effect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && v.areAllPrimitivesSupported(primitive)) {
            VibrationEffect.startComposition().addPrimitive(primitive, scale).compose()
        } else if (v.hasAmplitudeControl()) {
            VibrationEffect.createOneShot(if (primitive == VibrationEffect.Composition.PRIMITIVE_TICK) 10 else 16, (255 * scale).toInt().coerceIn(1, 255))
        } else {
            VibrationEffect.createOneShot((6 + 22 * scale).toLong(), VibrationEffect.DEFAULT_AMPLITUDE)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(effect)
        }
    }
}
