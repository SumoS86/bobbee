package app.bobbee.music

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.TimeUnit

/**
 * A note of the last time Bobbee closed unexpectedly, to copy into a bug report. Nothing is sent anywhere: it stays
 * on the phone until it's copied or dismissed. Bobbee's own crashes are written down as they happen; crashes inside
 * Android's audio code and "isn't responding" closes come from Android's record of how the app last exited.
 */
object CrashLog {
    private const val FILE = "last-crash.txt"
    private const val PREFS = "crash_log"
    private const val SEEN = "seen_exit_at"

    /** Writes down any crash before the app closes. Call first thing when the app starts. */
    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                File(app.filesDir, FILE).writeText(header(app, System.currentTimeMillis()) + "Thread: ${thread.name}\n\n" + error.stackTraceToString())
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** The details of an unexpected close that hasn't been shown yet, or null. */
    suspend fun pending(context: Context): String? = withContext(Dispatchers.IO) {
        val own = File(context.filesDir, FILE).takeIf { it.exists() }?.let { f -> runCatching { f.readText() }.getOrNull() }
        if (own != null) return@withContext own
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return@withContext null
        latestExit(context)?.let { e -> header(context, e.timestamp) + describe(e) }
    }

    /** Forgets the close just shown, so it isn't shown again. */
    fun clear(context: Context) {
        File(context.filesDir, FILE).delete()
        prefs(context).edit().putLong(SEEN, System.currentTimeMillis()).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Android's record of the latest crash, audio-engine crash or "isn't responding" close since the last one shown. */
    @RequiresApi(Build.VERSION_CODES.R)
    private fun latestExit(context: Context): ApplicationExitInfo? {
        val seen = prefs(context).getLong(SEEN, System.currentTimeMillis() - TimeUnit.DAYS.toMillis(7))
        val am = context.getSystemService(ActivityManager::class.java) ?: return null
        return runCatching { am.getHistoricalProcessExitReasons(context.packageName, 0, 10) }.getOrNull()
            ?.filter { it.timestamp > seen && it.reason in setOf(ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR) }
            ?.maxByOrNull { it.timestamp }
    }

    private fun describe(e: ApplicationExitInfo): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return ""
        val kind = when (e.reason) {
            ApplicationExitInfo.REASON_CRASH -> "Crash"
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "Crash in native code"
            ApplicationExitInfo.REASON_ANR -> "Not responding"
            else -> "Closed (${e.reason})"
        }
        val sb = StringBuilder("Android's record: $kind\n")
        e.description?.takeIf { it.isNotBlank() }?.let { sb.append("Description: ").append(it).append('\n') }
        // "Not responding" comes with a text dump of every thread; the start of it shows what the app was stuck on.
        if (e.reason == ApplicationExitInfo.REASON_ANR) {
            runCatching {
                e.traceInputStream?.bufferedReader()?.useLines { lines -> sb.append('\n').append(lines.take(150).joinToString("\n")) }
            }
        }
        return sb.toString()
    }

    private fun header(context: Context, at: Long): String {
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
        val time = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(at))
        return "Bobbee $version · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}\nWhen: $time\n"
    }
}
