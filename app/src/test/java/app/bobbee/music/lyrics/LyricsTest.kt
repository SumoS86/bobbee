package app.bobbee.music.lyrics

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcTest {
    @Test fun `LRCLIB synced lyrics with word times parse into lines and words`() {
        // The shape LRCLIB returns, even when hasWordSync is false.
        val text = "[00:18.89] <00:18.89>We'll <00:19.25>go <00:19.60>wandering\n[00:22.10] <00:22.10>by <00:22.40>moonlight"
        val l = Lrc.parse(text, "LRCLIB") as Lyrics.Synced
        assertEquals(2, l.lines.size)
        assertEquals(18_890L, l.lines[0].timeMs)
        assertEquals("We'll go wandering", l.lines[0].text)
        assertEquals(listOf(18_890L, 19_250L, 19_600L), l.lines[0].words.map { it.timeMs })
    }

    @Test fun `byte-order mark, offset and by tags are read`() {
        val l = Lrc.parse("﻿[by:Someone]\n[offset:+250]\n[00:01.00]Hello", "f") as Lyrics.Synced
        assertEquals("Someone", l.by)
        assertEquals(250L, l.fileOffsetMs)
        assertEquals("Hello", l.lines.single().text)
    }

    @Test fun `a second line with the same time is the first line's translation`() {
        val l = Lrc.parse(
            "[00:01.00]星が降る夜\n[00:01.00]A night of falling stars\n[00:05.00]Hello\n[00:05.00]Hello\n[00:09.00]\n[00:09.00]Bye",
            "test",
        ) as Lyrics.Synced
        assertEquals(listOf("星が降る夜", "Hello", "Bye"), l.lines.map { it.text })
        assertEquals(listOf("A night of falling stars", null, null), l.lines.map { it.sub })
    }

    @Test fun `text without times is plain lyrics`() {
        assertTrue(Lrc.parse("just\nwords", "f") is Lyrics.Plain)
        assertNull(Lrc.parse("   ", "f"))
    }

    @Test fun `format writes lyrics back as LRC that parses the same`() {
        val l = Lrc.parse("[00:01.50]<00:01.50>a <00:02.00>b\n[01:02.03]c", "f") as Lyrics.Synced
        val again = Lrc.parse(Lrc.format(l), "f") as Lyrics.Synced
        assertEquals(l.lines.map { it.timeMs to it.text }, again.lines.map { it.timeMs to it.text })
    }
}

class LyricsTextTest {
    @Test fun `UTF-16 with a byte-order mark`() {
        val bytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "[00:01.00]héllo".toByteArray(Charsets.UTF_16LE)
        assertEquals("[00:01.00]héllo", LyricsText.decode(bytes))
    }

    @Test fun `UTF-8 with a byte-order mark`() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "ça va".toByteArray()
        assertEquals("ça va", LyricsText.decode(bytes))
    }

    @Test fun `old Windows Latin files fall back instead of showing broken characters`() {
        val bytes = byteArrayOf('c'.code.toByte(), 0xE9.toByte(), 'l'.code.toByte()) // "cél" in windows-1252, invalid UTF-8
        assertEquals("cél", LyricsText.decode(bytes))
    }
}

class EmbeddedTest {
    private fun be32(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())

    @Test fun `USLT text after the description`() {
        val d = byteArrayOf(3) + "eng".toByteArray() + "desc".toByteArray() + byteArrayOf(0) + "the words".toByteArray()
        assertEquals("the words", Embedded.uslt(d))
    }

    @Test fun `SYLT in milliseconds becomes lines, with syllables as words`() {
        // UTF-8, "eng", ms timestamps, lyrics content type, empty description.
        val head = byteArrayOf(3) + "eng".toByteArray() + byteArrayOf(2, 1, 0)
        fun piece(text: String, ms: Int) = text.toByteArray() + byteArrayOf(0) + be32(ms)
        val d = head + piece("Hel", 1000) + piece("lo", 1400) + piece("\nWorld", 3000)
        val l = Embedded.sylt(d)
        assertNotNull(l)
        assertEquals(listOf(1000L to "Hello", 3000L to "World"), l!!.lines.map { it.timeMs to it.text })
        assertEquals(listOf(1000L, 1400L), l.lines[0].words.map { it.timeMs })
    }

    @Test fun `SYLT with MPEG-frame timestamps is skipped`() {
        val d = byteArrayOf(3) + "eng".toByteArray() + byteArrayOf(1, 1, 0) + "x".toByteArray() + byteArrayOf(0) + be32(10)
        assertNull(Embedded.sylt(d))
    }
}

class LrclibTest {
    private val record = """
        {"id":1000001,"trackName":"Maple Leaf Rag","artistName":"Scott Joplin","albumName":"Piano Rags",
         "duration":214.0,"instrumental":false,"plainLyrics":"We'll go wandering","syncedLyrics":"[00:18.89] We'll go wandering"}
    """.trimIndent()

    @Test fun `a record is read, with missing lyrics as null`() {
        val r = LrclibJson.record(JSONObject(record))
        assertEquals(1000001L, r.id)
        assertTrue(r.hasSynced)
        val none = LrclibJson.record(JSONObject("""{"id":2,"trackName":"x","artistName":"y","albumName":"z","duration":10,"instrumental":true,"plainLyrics":null,"syncedLyrics":null}"""))
        assertTrue(none.instrumental)
        assertNull(none.plain)
        assertNull(none.synced)
    }

    @Test fun `search picks the same song, preferring timed lyrics within two seconds`() {
        val q = LyricsQuery("Maple Leaf Rag (Official Video)", "Scott Joplin", null, 213)
        val results = LrclibJson.records(
            JSONArray(
                """[
                {"id":1,"trackName":"Maple Leaf Rag","artistName":"Scott Joplin","albumName":"a","duration":213,"instrumental":false,"plainLyrics":"p","syncedLyrics":null},
                {"id":2,"trackName":"Maple Leaf Rag","artistName":"Scott Joplin","albumName":"b","duration":214,"instrumental":false,"plainLyrics":"p","syncedLyrics":"[00:01.00]s"},
                {"id":3,"trackName":"Maple Leaf Rag","artistName":"Scott Joplin","albumName":"c","duration":260,"instrumental":false,"plainLyrics":"p","syncedLyrics":"[00:01.00]s"},
                {"id":4,"trackName":"The Entertainer","artistName":"Scott Joplin","albumName":"d","duration":213,"instrumental":false,"plainLyrics":"p","syncedLyrics":"[00:01.00]s"}
                ]""",
            ),
        )
        assertEquals(2L, LrclibMatch.best(q, results)?.id)
    }

    @Test fun `no close match gives nothing`() {
        val q = LyricsQuery("Song", "Artist", null, 100)
        val r = LrclibJson.records(JSONArray("""[{"id":1,"trackName":"Other","artistName":"Artist","albumName":"a","duration":100,"instrumental":false,"plainLyrics":"p","syncedLyrics":null}]"""))
        assertNull(LrclibMatch.best(q, r))
    }
}
