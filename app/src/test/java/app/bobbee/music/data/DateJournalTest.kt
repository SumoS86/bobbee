package app.bobbee.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

/**
 * The note of files whose dates an edit changed: held by the writes that made it until their dates are back, and
 * replayed after a stop in between, but only onto a file that is still as the write left it.
 */
class DateJournalTest {
    private val old = 1_577_836_800_000L // 1 January 2020
    private val today = 1_764_000_000_000L

    private fun withDir(block: (File) -> Unit) {
        val dir = createTempDirectory().toFile()
        try { block(dir) } finally { dir.deleteRecursively() }
    }

    private fun song(dir: File, name: String, text: String = name) = File(dir, name).apply { parentFile.mkdirs(); writeText(text); setLastModified(old) }

    /** What a tag write does to a file: new contents, and that moment's date. */
    private fun write(f: File, text: String, at: Long) {
        f.writeText(text)
        f.setLastModified(at)
    }

    /** A write that keeps the date: noted, done and stamped, and then the app stopped before the date went back. */
    private fun stoppedWrite(journal: File, f: File, text: String = f.readText() + " edited", at: Long = today) {
        DateJournal.hold(journal, f.path)
        write(f, text, at)
        DateJournal.stamp(journal, f.path)
    }

    @Test fun aStoppedWritesDateGoesBackAtTheNextStart() = withDir { dir ->
        val a = song(dir, "a.mp3")
        stoppedWrite(dir, a)
        assertEquals(mapOf(a.path to old), DateJournal.entries(dir))
        // In the same run it's left to the write that holds it.
        assertTrue(DateJournal.replay(dir).isEmpty())
        assertEquals(today, a.lastModified())
        DateJournal.newRun()
        assertEquals(listOf(a.path), DateJournal.replay(dir))
        assertEquals(old, a.lastModified())
        assertTrue("cleared after replaying", DateJournal.entries(dir).isEmpty())
    }

    /** The note is written just before the copy takes the song's place: the app can be stopped on either side of that. */
    @Test fun aWriteStoppedRightAroundTheSwapEndsWithTheOldDate() = withDir { dir ->
        for (swapped in listOf(false, true)) for (sameSize in listOf(false, true)) {
            val f = song(dir, "a.mp3", "song a")
            val copy = File(dir, "copy").apply { write(this, if (sameSize) "SONG A" else "song a edited", today) }
            DateJournal.hold(dir, f.path)
            DateJournal.stamp(dir, f.path, copy)
            if (swapped) java.nio.file.Files.move(copy.toPath(), f.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE)
            val text = f.readText()
            DateJournal.newRun()
            assertEquals(if (swapped) listOf(f.path) else emptyList(), DateJournal.replay(dir))
            assertEquals(old, f.lastModified())
            assertEquals(text, f.readText())
            assertTrue(DateJournal.entries(dir).isEmpty())
        }
    }

    /** A save that isn't settled yet, then one that fails because another app got to the song first. */
    @Test fun aFailedWriteLeavesTheEarlierOnesNote() = withDir { dir ->
        val f = song(dir, "a.mp3", "song a")
        stoppedWrite(dir, f)
        val note = DateJournal.notes(dir).getValue(f.path)
        assertEquals(old, DateJournal.hold(dir, f.path))
        val copy = File(dir, "copy").apply { write(this, "song a edited twice", today + 1000) }
        DateJournal.restamp(dir, f.path, DateJournal.stamp(dir, f.path, copy)!!)
        DateJournal.release(dir, listOf(f.path))
        assertEquals(note, DateJournal.notes(dir).getValue(f.path))
        // The other app's file isn't ours to date.
        write(f, "another app's", today + 2000)
        DateJournal.newRun()
        assertTrue(DateJournal.replay(dir).isEmpty())
        assertEquals(today + 2000, f.lastModified())
    }

    /** A file replaced after the stop keeps its own date, and so does one edited since. */
    @Test fun aFileReplacedOrChangedSinceIsLeftAlone() = withDir { dir ->
        val replaced = song(dir, "08.mp3", "song eight")
        val sameSize = song(dir, "09.mp3", "song nine")
        val kept = song(dir, "10.mp3", "song ten")
        for (f in listOf(replaced, sameSize, kept)) stoppedWrite(dir, f)
        write(replaced, "a different song altogether", today + 5_000)
        // The same size as the write left, but written again since: another date.
        write(sameSize, "SONG NINE edited", today + 7_000)
        DateJournal.newRun()
        assertEquals(listOf(kept.path), DateJournal.replay(dir))
        assertEquals(today + 5_000, replaced.lastModified())
        assertEquals(today + 7_000, sameSize.lastModified())
        assertEquals(old, kept.lastModified())
        assertTrue("the mismatches are dropped", DateJournal.entries(dir).isEmpty())
    }

    /** Stopped during the write itself: what the file is now can't be told, so its date is left alone. */
    @Test fun aWriteThatDidntFinishIsntPutBack() = withDir { dir ->
        val a = song(dir, "a.mp3")
        DateJournal.hold(dir, a.path)
        write(a, "half written", today)
        DateJournal.newRun()
        assertTrue(DateJournal.replay(dir).isEmpty())
        assertEquals(today, a.lastModified())
        assertTrue(DateJournal.entries(dir).isEmpty())
    }

    /** A card that's out: the note waits for it (up to 30 days); with the card in and the file gone, it's dropped. */
    @Test fun aMissingFilesNoteIsKeptWhileItsVolumeIsAway() = withDir { dir ->
        val onCard = song(dir, "card/a.mp3")
        stoppedWrite(dir, onCard)
        val left = onCard.readText()
        onCard.delete()
        DateJournal.newRun()
        assertTrue(DateJournal.replay(dir, now = today, volumeThere = { false }).isEmpty())
        assertEquals(mapOf(onCard.path to old), DateJournal.entries(dir))
        // The card back in, with the file as the write left it: the date goes back.
        write(onCard, left, today)
        DateJournal.newRun()
        assertEquals(listOf(onCard.path), DateJournal.replay(dir, now = today + 60_000))
        assertEquals(old, onCard.lastModified())

        val gone = song(dir, "card/b.mp3")
        stoppedWrite(dir, gone)
        gone.delete()
        DateJournal.newRun()
        DateJournal.replay(dir, now = today, volumeThere = { false })
        assertEquals(setOf(gone.path), DateJournal.entries(dir).keys)
        // The card in and the file not on it: given up.
        DateJournal.newRun()
        DateJournal.replay(dir, now = today, volumeThere = { true })
        assertTrue(DateJournal.entries(dir).isEmpty())

        val away = song(dir, "card/c.mp3")
        stoppedWrite(dir, away)
        away.delete()
        val noted = DateJournal.notes(dir).getValue(away.path).since
        DateJournal.newRun()
        DateJournal.replay(dir, now = noted + DateJournal.KEEP_MISSING_MS - 1, volumeThere = { false })
        assertEquals(setOf(away.path), DateJournal.entries(dir).keys)
        // Still away after 30 days: given up.
        DateJournal.newRun()
        DateJournal.replay(dir, now = noted + DateJournal.KEEP_MISSING_MS, volumeThere = { false })
        assertTrue(DateJournal.entries(dir).isEmpty())
    }

    /** At most [DateJournal.MAX_KEPT] notes wait for missing files: the newest. A write's own note isn't one of them. */
    @Test fun theWaitingNotesAreBounded() = withDir { dir ->
        val n = DateJournal.MAX_KEPT + 5
        File(dir, "file-dates.journal").writeText(
            (0 until n).joinToString("\n") { i -> "$old\t10\t$today\t0\t${today + i}\t1\t/storage/0000-0000/gone$i.mp3" },
        )
        DateJournal.newRun()
        // A write in this run, older than all of them, still under way.
        val a = song(dir, "a.mp3")
        DateJournal.hold(dir, a.path, now = today - 1)
        DateJournal.replay(dir, now = today + n, volumeThere = { false })
        val left = DateJournal.notes(dir)
        assertEquals(DateJournal.MAX_KEPT + 1, left.size)
        assertTrue("the write's note stays", a.path in left)
        assertTrue("the oldest went", "/storage/0000-0000/gone0.mp3" !in left && "/storage/0000-0000/gone${n - 1}.mp3" in left)
    }

    /**
     * A second write while a batch save hasn't settled (a vibe, a rating, lyrics): the file has the save's date, today's,
     * but the date it keeps is the one noted, the original. Even once the date has gone back for one of them.
     */
    @Test fun aSecondWriteKeepsTheNotedDate() = withDir { dir ->
        val a = song(dir, "a.mp3")
        assertEquals(old, DateJournal.hold(dir, a.path))
        write(a, "saved", today)
        DateJournal.stamp(dir, a.path)
        // A vibe written meanwhile.
        assertEquals(old, DateJournal.hold(dir, a.path))
        write(a, "saved, with a vibe", today + 1_000)
        DateJournal.stamp(dir, a.path)
        a.setLastModified(old)
        DateJournal.release(dir, listOf(a.path))
        // Lyrics written after that, with the date already back: still the original.
        assertEquals(old, DateJournal.hold(dir, a.path))
        assertEquals(2, DateJournal.notes(dir).getValue(a.path).holders)
    }

    /** A note goes only when every write that held it has let go: one write's settling doesn't clear another's. */
    @Test fun aNoteGoesOnlyWithItsOwnHolds() = withDir { dir ->
        val a = song(dir, "a.mp3")
        val b = song(dir, "b.mp3")
        val c = song(dir, "c.mp3")
        // Two writes, each done before the next (they take the write lock), neither settled yet.
        stoppedWrite(dir, a, "first", today)
        stoppedWrite(dir, a, "second", today + 1_000)
        DateJournal.release(dir, listOf(a.path))
        assertEquals(mapOf(a.path to old), DateJournal.entries(dir))
        DateJournal.release(dir, listOf(a.path))
        assertTrue(DateJournal.entries(dir).isEmpty())
        // A batch lets go of all its files at once.
        for (f in listOf(a, b, c)) DateJournal.hold(dir, f.path)
        DateJournal.release(dir, listOf(a.path, b.path, c.path))
        assertTrue(DateJournal.entries(dir).isEmpty())
    }

    /**
     * Bobbee and Bobbee+ each keep their own notes. Bobbee+ is stopped before a file's date goes back; Bobbee then
     * edits the file. At Bobbee+'s next start its note no longer matches the file, so it doesn't stamp Bobbee's edit.
     */
    @Test fun oneAppsNotesDontStampTheOthersEdits() = withDir { root ->
        val bobbee = File(root, "bobbee").apply { mkdirs() }
        val plus = File(root, "plus").apply { mkdirs() }

        // Bobbee's edit keeps the date (today's, from Bobbee+'s write) and changes the size.
        val resized = song(root, "resized.mp3")
        stoppedWrite(plus, resized, "edited in Bobbee+", today)
        val keep = DateJournal.hold(bobbee, resized.path)
        write(resized, "edited in Bobbee+, then in Bobbee", today + 60_000)
        DateJournal.stamp(bobbee, resized.path)
        resized.setLastModified(keep)
        DateJournal.release(bobbee, listOf(resized.path))

        // Bobbee's edit, the same size, doesn't keep the date.
        val redated = song(root, "redated.mp3")
        stoppedWrite(plus, redated, "edited in Bobbee+", today)
        write(redated, "EDITED IN BOBBEE!", today + 90_000)

        DateJournal.newRun()
        assertTrue(DateJournal.replay(plus).isEmpty())
        assertEquals(today, resized.lastModified())
        assertEquals(today + 90_000, redated.lastModified())
        assertTrue(DateJournal.replay(bobbee).isEmpty())
    }

    /** A note written before sizes were kept (0.12.6) can't be checked, so it isn't put back. */
    @Test fun anOldNoteIsntPutBack() = withDir { dir ->
        val a = song(dir, "a.mp3")
        a.setLastModified(today)
        File(dir, "file-dates.journal").writeText("$old\t${a.path}")
        DateJournal.newRun()
        assertTrue(DateJournal.replay(dir).isEmpty())
        assertEquals(today, a.lastModified())
        assertTrue(DateJournal.entries(dir).isEmpty())
    }


    /**
     * Before the dates go back, the files due are listed with their dates untouched, so MediaStore can read the new
     * tags while the date still tells it they changed. Only those [replay] would put back.
     */
    @Test fun theFilesDueAreListedFirstWithTheirDatesAsTheWriteLeftThem() = withDir { dir ->
        val due = song(dir, "a.mp3")
        val changed = song(dir, "b.mp3")
        for (f in listOf(due, changed)) stoppedWrite(dir, f)
        write(changed, "written again since", today + 9_000)
        // This run's notes belong to the writes holding them.
        assertTrue(DateJournal.due(dir).isEmpty())
        DateJournal.newRun()
        assertEquals(listOf(due.path), DateJournal.due(dir))
        assertEquals("nothing put back yet", today, due.lastModified())
        assertEquals(2, DateJournal.entries(dir).size)
        assertEquals(listOf(due.path), DateJournal.replay(dir))
        assertEquals(old, due.lastModified())
        assertTrue(DateJournal.due(dir).isEmpty())
    }
}
