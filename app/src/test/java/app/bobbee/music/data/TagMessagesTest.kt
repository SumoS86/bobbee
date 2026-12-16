package app.bobbee.music.data

import org.jaudiotagger.tag.FieldKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

class TagMessagesTest {
    private val other = IOException("no space left")
    private val twelve = TagRefused(FieldKey.TRACK, "3/12")
    private val unsafe = TagsUnsafe("two tag boxes")
    private val locked = NotWritable(other)

    @Test fun `a save says what it saved`() {
        assertEquals("Tags saved", TagMessages.saved(1, emptyList()))
        assertEquals("Tags saved to 4 files", TagMessages.saved(4, emptyList()))
    }

    @Test fun `a save that failed says so, and why where that's known`() {
        assertEquals("Couldn't save the tags", TagMessages.saved(1, listOf(other)))
        assertEquals("Not saved. This file can't have “3/12” as the track number", TagMessages.saved(1, listOf(twelve)))
        assertEquals("Not saved. This file can't be changed safely, so it was left alone", TagMessages.saved(1, listOf(unsafe)))
        assertEquals("Not saved. This file can't be changed: Android doesn't let apps write there", TagMessages.saved(1, listOf(locked)))
        assertEquals("Not saved. These files can't be changed safely, so they were left alone", TagMessages.saved(2, listOf(unsafe, unsafe)))
        assertEquals("Couldn't save the tags", TagMessages.saved(2, listOf(unsafe, other)))
    }

    @Test fun `a save of some files says what became of the others`() {
        assertEquals("Saved 3 of 4 files. The other one can't be changed safely, so it was left alone", TagMessages.saved(4, listOf(unsafe)))
        assertEquals("Saved 3 of 5 files. The other 2 can't have “3/12” as the track number", TagMessages.saved(5, listOf(twelve, twelve)))
        assertEquals("Saved 3 of 5 files. The other 2 couldn't be changed", TagMessages.saved(5, listOf(twelve, other)))
        assertEquals("Saved 1 of 2 files. The other one couldn't be changed", TagMessages.saved(2, listOf(other)))
    }

    @Test fun `an undo that didn't work says so`() {
        assertNull(TagMessages.undone(3, 0, 0))
        assertEquals("Couldn't undo it. The tags are as you saved them", TagMessages.undone(1, 0, 1))
        assertEquals("Not undone: the file has changed since", TagMessages.undone(1, 1, 0))
        assertEquals("Undone, except 1 file changed since", TagMessages.undone(4, 1, 0))
        assertEquals("Undone, except 2 files that couldn't be changed back", TagMessages.undone(4, 0, 2))
        assertEquals("Undone, except 1 file changed since and 1 file that couldn't be changed back", TagMessages.undone(4, 1, 1))
    }

    @Test fun `lyrics and vibes that couldn't be saved`() {
        assertEquals("Couldn't save into the tags", TagMessages.lyrics(other))
        assertEquals("Couldn't save into the tags. This file can't be changed safely, so it was left alone", TagMessages.lyrics(unsafe))
        assertEquals("Couldn't save vibes into the file. They're kept in the app", TagMessages.vibes(listOf(java.io.IOException())))
        assertEquals("Couldn't save vibes into 3 files. They're kept in the app", TagMessages.vibes(List(3) { if (it == 0) NoRoom() else java.io.IOException() }))
    }

    @Test fun `a long value is cut short`() {
        assertEquals("Not saved. This file can't have “first second third four…” as the BPM", TagMessages.saved(1, listOf(TagRefused(FieldKey.BPM, "first second third fourth fifth"))))
    }
}
