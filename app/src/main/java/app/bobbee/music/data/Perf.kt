package app.bobbee.music.data

import android.os.SystemClock
import android.util.Log

/** Timings of the library's work (load, scan, tags, build), in logcat under "BobbeePerf", for measuring big libraries. */
internal object Perf {
    fun log(what: String, startedAt: Long, detail: String = "") {
        Log.i("BobbeePerf", "$what ${SystemClock.elapsedRealtime() - startedAt} ms $detail".trimEnd())
    }
}
