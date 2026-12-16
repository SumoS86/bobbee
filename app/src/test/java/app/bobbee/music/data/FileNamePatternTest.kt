package app.bobbee.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FileNamePatternTest {
    @Test fun `artist and title`() {
        assertEquals(mapOf("artist" to "Scott Joplin", "title" to "Maple Leaf Rag"), FileNamePattern.parse("Scott Joplin - Maple Leaf Rag.mp3", "%artist% - %title%"))
    }

    @Test fun `track numbers lose leading zeros, titles may contain the separator`() {
        val f = FileNamePattern.apply(TagFields(), "03 - Night Bus - Live.flac", "%track% - %title%")!!
        assertEquals("3", f.track)
        assertEquals("Night Bus - Live", f.title)
    }

    @Test fun `a name that doesn't fit gives nothing`() {
        assertNull(FileNamePattern.parse("just a name.mp3", "%artist% - %title%"))
        assertNull(FileNamePattern.parse("x.mp3", "no fields here"))
    }

    @Test fun `other fields are kept`() {
        val f = FileNamePattern.apply(TagFields(album = "Kept", genre = "Folk"), "A - B.mp3", "%artist% - %title%")!!
        assertEquals("Kept", f.album)
        assertEquals("A", f.artist)
    }
}
