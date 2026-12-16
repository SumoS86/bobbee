package app.bobbee.music.lyrics

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class SidecarTest {
    private val dir = File(System.getProperty("java.io.tmpdir"), "lyrics-${System.nanoTime()}").apply { mkdirs() }

    @After fun tidy() { dir.deleteRecursively() }

    @Test fun `a lyrics file named after any of the artists is found`() {
        val song = File(dir, "07.m4a").path
        val artists = listOf("Clara Schumann, Nellie Melba", "Clara Schumann", "Nellie Melba")
        fun found() = Sidecar.find(song, artists, "Flower Duet").lrc?.name
        assertNull(found())
        File(dir, "Nellie Melba - Flower Duet.lrc").writeText("[00:01.00]La")
        assertEquals("Nellie Melba - Flower Duet.lrc", found())
        File(dir, "Clara Schumann, Nellie Melba - Flower Duet.lrc").writeText("[00:01.00]La")
        assertEquals("Clara Schumann, Nellie Melba - Flower Duet.lrc", found())
        // The song's own name comes first.
        File(dir, "07.lrc").writeText("[00:01.00]La")
        assertEquals("07.lrc", found())
    }
}
