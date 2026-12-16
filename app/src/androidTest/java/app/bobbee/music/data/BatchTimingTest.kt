package app.bobbee.music.data

import android.content.Context
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Run by hand (`-e timing 1`) on the 50 files in Music/Batch50: how long a 50-file tag save takes file by file (each
 * scanned twice before the next, as 0.12.5 did, the write lock held throughout) and as a batch (writes under the lock,
 * then two scans of all 50 outside it). Prints the times to the log, tagged BatchTiming.
 */
@RunWith(AndroidJUnit4::class)
class BatchTimingTest {
    @Test fun timesFiftyFiles() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("timing") == "1")
        val context = ApplicationProvider.getApplicationContext<Context>()
        val files = File("/sdcard/Music/Batch50").listFiles()!!.filter { it.name.endsWith(".mp3") }.sortedBy { it.name }.map { it.path }
        // File by file, each settled before the next: the lock was held for all of it before.
        var t = System.nanoTime()
        for (p in files) TagWriter.write(context, p, TagWriter.read(p)!!.copy(genre = "OneByOne"), keepFileDate = true).getOrThrow()
        val oneByOne = (System.nanoTime() - t) / 1_000_000
        // As the editor does now: the writes under the lock, then the scans for all of them at once.
        t = System.nanoTime()
        val written = files.map { p -> p to TagWriter.writeForUndo(context, p, TagWriter.read(p)!!.copy(genre = "Batch"), keepFileDate = true).getOrThrow().date }
        val writes = (System.nanoTime() - t) / 1_000_000
        TagWriter.settle(context, written)
        val batch = (System.nanoTime() - t) / 1_000_000
        Log.i("BatchTiming", "${files.size} files: one by one ${oneByOne} ms (lock held throughout); batch ${batch} ms, of which the lock was held ${writes} ms")
    }
}
