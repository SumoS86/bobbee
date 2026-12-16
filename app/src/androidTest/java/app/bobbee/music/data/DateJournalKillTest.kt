package app.bobbee.music.data

import android.content.Context
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Run by hand, to stop the app for real between a tag write's two date steps: it saves with "keep the file's date",
 * then waits where the old date would go back, saying KILL-TEST READY in the log. Kill the app then
 * (`am force-stop app.bobbee.music`), start it, and the file has its old date (1 January 2020) again.
 * Only runs with `-e killTest 1`, as it never finishes by itself; the wait is here, not in the app.
 */
@RunWith(AndroidJUnit4::class)
class DateJournalKillTest {
    @Test fun waitsToBeStopped() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("killTest") == "1")
        val context = ApplicationProvider.getApplicationContext<Context>()
        val f = File(context.getExternalFilesDir(null), "kill-test.mp3")
        InstrumentationRegistry.getInstrumentation().context.assets.open("tags/tiny.mp3").use { i -> f.outputStream().use { i.copyTo(it) } }
        f.setLastModified(1_577_836_800_000L)
        TagWriter.beforeDatesBack = {
            Log.i("KillTest", "KILL-TEST READY ${f.path}")
            awaitCancellation()
        }
        TagWriter.write(context, f.path, TagFields(title = "Killed"), keepFileDate = true)
    }
}
