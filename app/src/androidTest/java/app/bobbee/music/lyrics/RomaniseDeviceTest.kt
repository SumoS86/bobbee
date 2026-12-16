package app.bobbee.music.lyrics

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Android's own ICU, which the JVM tests can't run: each script comes back as Latin letters. */
@RunWith(AndroidJUnit4::class)
class RomaniseDeviceTest {
    private fun latin(s: String) = s.none { Character.isLetter(it) && Character.UnicodeScript.of(it.code) != Character.UnicodeScript.LATIN }

    @Test fun scriptsBecomeLatin() {
        assertEquals("Ya tebya lyublyu", Romanise.icu("Я тебя люблю"))
        assertEquals("ขอบคุณ", Romanise.icu("ขอบคุณ")) // left alone
        for (line in listOf("사랑해요", "Я тебя люблю", "我爱你", "ありがとう", "Σ' αγαπώ")) {
            val out = Romanise.icu(line)
            Log.i("RomaniseDeviceTest", "$line → $out")
            assertTrue("$line → $out", out.isNotBlank() && latin(out))
        }
    }

    @Test fun aJapaneseSongKeepsItsKanjiLines() {
        val song = Lyrics.Synced(listOf(LyricLine(0, "ありがとう"), LyricLine(1000, "東京の夜")), 0, "test")
        val out = Romanise.apply(song, Romanise::icu)
        assertTrue(out.lines[0].sub!!.isNotBlank())
        assertEquals(null, out.lines[1].sub)
    }
}
