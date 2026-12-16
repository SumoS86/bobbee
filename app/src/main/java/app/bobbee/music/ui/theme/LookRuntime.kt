package app.bobbee.music.ui.theme

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import app.bobbee.music.data.DeviceLimits
import app.bobbee.music.data.Look

/** The effects in use right now (the chosen look, limited by the phone; see [app.bobbee.music.data.effectiveLook]). */
val LocalLook = staticCompositionLocalOf { Look() }

/**
 * The same look, for code that isn't composable (animation specs, the warp's graphics layer). The theme root keeps it
 * up to date; it only decides how new animations run, so nothing needs to recompose when it changes.
 */
object LookNow {
    @Volatile var look: Look = Look()
}

/**
 * Battery Saver, heat and Android's "Remove animations", followed live while the UI is showing: a registered receiver
 * for Battery Saver, a thermal listener, and an observer on the animator duration scale.
 */
@Composable
fun rememberDeviceLimits(): State<DeviceLimits> {
    val context = LocalContext.current.applicationContext
    val state = remember { mutableStateOf(readLimits(context)) }
    DisposableEffect(context) {
        val pm = context.getSystemService(PowerManager::class.java)
        fun refresh() {
            state.value = readLimits(context)
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) = refresh()
        }
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        val thermal = PowerManager.OnThermalStatusChangedListener { refresh() }
        runCatching { pm?.addThermalStatusListener(ContextCompat.getMainExecutor(context), thermal) }
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = refresh()
        }
        runCatching {
            context.contentResolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        }
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
            runCatching { pm?.removeThermalStatusListener(thermal) }
            runCatching { context.contentResolver.unregisterContentObserver(observer) }
        }
    }
    return state
}

private fun readLimits(context: Context): DeviceLimits {
    val pm = context.getSystemService(PowerManager::class.java)
    // The key can be missing on some phones: treat that as animations on.
    val scale = runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f)
    return DeviceLimits(
        powerSave = pm?.isPowerSaveMode == true,
        hot = (pm?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE) >= PowerManager.THERMAL_STATUS_MODERATE,
        animationsOff = scale == 0f,
    )
}
