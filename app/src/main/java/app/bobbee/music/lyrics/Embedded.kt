@file:androidx.annotation.OptIn(markerClass = [UnstableApi::class])

package app.bobbee.music.lyrics

import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.BinaryFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import java.nio.charset.Charset

/** Lyrics found in a file's own tags: timed ones (SYLT, or LRC text in a lyrics tag) and/or plain text. */
data class EmbeddedLyrics(val synced: Lyrics.Synced?, val plain: Lyrics.Plain?) {
    val isEmpty get() = synced == null && plain == null
}

/** Reads lyrics from the tags Media3 hands over with a track: ID3 USLT/SYLT/TXXX and Vorbis comments. */
object Embedded {
    private const val SOURCE = "Embedded in file"
    private val lyricKeys = setOf("LYRICS", "UNSYNCEDLYRICS", "SYNCEDLYRICS", "UNSYNCED LYRICS")

    fun from(tracks: Tracks): EmbeddedLyrics {
        var synced: Lyrics.Synced? = null
        var plain: Lyrics.Plain? = null
        fun offer(text: String?) {
            val parsed = text?.takeIf { it.isNotBlank() }?.let { Lrc.parse(it, SOURCE) } ?: return
            when (parsed) {
                is Lyrics.Synced -> if (synced == null) synced = parsed
                is Lyrics.Plain -> if (plain == null) plain = parsed
                is Lyrics.Instrumental -> {}
            }
        }
        for (group in tracks.groups) {
            for (i in 0 until group.length) {
                val md = group.getTrackFormat(i).metadata ?: continue
                for (j in 0 until md.length()) {
                    when (val e = md.get(j)) {
                        is VorbisComment -> if (e.key.uppercase() in lyricKeys) offer(e.value)
                        is BinaryFrame -> when (e.id) {
                            "USLT" -> offer(uslt(e.data))
                            "SYLT" -> if (synced == null) synced = sylt(e.data)
                        }
                        is TextInformationFrame ->
                            if (e.id == "USLT" || (e.id == "TXXX" && e.description?.uppercase() in lyricKeys)) offer(e.values.joinToString("\n"))
                    }
                }
            }
        }
        return EmbeddedLyrics(synced, plain)
    }

    private fun charset(enc: Int): Charset = when (enc) {
        0 -> Charsets.ISO_8859_1
        1 -> Charsets.UTF_16
        2 -> Charsets.UTF_16BE
        else -> Charsets.UTF_8
    }

    /** End of a null-terminated string starting at [from] (the index of its terminator), in the frame's encoding. */
    private fun end(d: ByteArray, from: Int, enc: Int): Int {
        var p = from
        if (enc == 1 || enc == 2) {
            while (p + 1 < d.size && !(d[p] == 0.toByte() && d[p + 1] == 0.toByte())) p += 2
        } else {
            while (p < d.size && d[p] != 0.toByte()) p++
        }
        return p
    }

    private fun terminatorSize(enc: Int) = if (enc == 1 || enc == 2) 2 else 1

    /** USLT: encoding, 3-byte language, a description, then the text. */
    fun uslt(d: ByteArray): String? {
        if (d.size < 5) return null
        val enc = d[0].toInt()
        val p = end(d, 4, enc) + terminatorSize(enc)
        if (p >= d.size) return null
        return String(d, p, d.size - p, charset(enc)).trim('\u0000', ' ', '\n').takeIf { it.isNotBlank() }
    }

    /**
     * SYLT: encoding, 3-byte language, timestamp format (2 = milliseconds), content type, a description, then
     * repeated text + 4-byte time. Text starting with a line break begins a new line; other pieces are words
     * (syllables) of the current line. Only millisecond timing is supported.
     */
    fun sylt(d: ByteArray): Lyrics.Synced? {
        if (d.size < 7) return null
        val enc = d[0].toInt()
        if (d[4].toInt() != 2) return null
        val ts = terminatorSize(enc)
        var p = end(d, 6, enc) + ts
        class Building(val time: Long, val words: MutableList<LyricWord> = ArrayList())
        val lines = ArrayList<Building>()
        while (p < d.size) {
            val stop = end(d, p, enc)
            if (stop + ts + 4 > d.size) break
            var text = String(d, p, stop - p, charset(enc))
            val at = stop + ts
            val time = ((d[at].toLong() and 0xFF) shl 24) or ((d[at + 1].toLong() and 0xFF) shl 16) or
                ((d[at + 2].toLong() and 0xFF) shl 8) or (d[at + 3].toLong() and 0xFF)
            p = at + 4
            val newLine = text.startsWith("\n") || text.startsWith("\r") || lines.isEmpty()
            text = text.trimStart('\n', '\r')
            if (newLine) lines += Building(time)
            lines.last().words += LyricWord(time, text)
        }
        if (lines.isEmpty()) return null
        val out = lines.map { b ->
            val text = b.words.joinToString("") { it.text }.trim()
            LyricLine(b.time, text, if (b.words.size > 1) b.words.filter { it.text.isNotEmpty() } else emptyList())
        }.sortedBy { it.timeMs }
        return Lyrics.Synced(out, 0, SOURCE).let { it.copy(raw = Lrc.format(it)) }
    }
}
