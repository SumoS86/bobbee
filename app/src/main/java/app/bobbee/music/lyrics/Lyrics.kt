package app.bobbee.music.lyrics

import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

data class LyricWord(val timeMs: Long, val text: String)
/**
 * One timed line. [sub] is an optional second line shown smaller underneath: a romanisation or a translation.
 */
data class LyricLine(val timeMs: Long, val text: String, val words: List<LyricWord> = emptyList(), val sub: String? = null)

sealed interface Lyrics {
    /** Where they came from, shown under the title ("Embedded in file", "LRCLIB", "File · song.lrc"…). */
    val source: String

    data class Synced(
        val lines: List<LyricLine>,
        val fileOffsetMs: Long,
        override val source: String,
        /** The LRC text they were read from, for editing. */
        val raw: String = "",
        /** Who made the timings, from an `[by:]` tag. */
        val by: String? = null,
    ) : Lyrics {
        /** Index of the line playing at [positionMs] (offset already applied by the caller), or -1 before the first line. */
        fun indexAt(positionMs: Long): Int {
            var lo = 0
            var hi = lines.lastIndex
            var ans = -1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                if (lines[mid].timeMs <= positionMs) { ans = mid; lo = mid + 1 } else hi = mid - 1
            }
            return ans
        }
    }

    data class Plain(val text: String, override val source: String) : Lyrics

    /** The track has no words (a lyrics source said so). */
    data class Instrumental(override val source: String) : Lyrics
}

/** The text to edit for [lyrics]: the LRC for synced lyrics, the words for plain ones. */
fun Lyrics.rawText(): String = when (this) {
    is Lyrics.Synced -> raw.ifBlank { Lrc.format(this) }
    is Lyrics.Plain -> text
    is Lyrics.Instrumental -> ""
}

object Lrc {
    private val timeTag = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val wordTag = Regex("""<(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?>""")
    private val offsetTag = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)
    private val byTag = Regex("""\[by:\s*([^\]]*)]""", RegexOption.IGNORE_CASE)

    private fun ms(m: String, s: String, frac: String?): Long {
        val f = when (frac?.length) {
            null, 0 -> 0L
            1 -> frac.toLong() * 100
            2 -> frac.toLong() * 10
            else -> frac.take(3).toLong()
        }
        return m.toLong() * 60_000 + s.toLong() * 1000 + f
    }

    /** Parses LRC text (line times, word times, `[offset:]`, `[by:]`). Falls back to plain lyrics when there are no time tags. */
    fun parse(text: String, source: String): Lyrics? {
        val clean = text.removePrefix("\uFEFF")
        if (clean.isBlank()) return null
        val offset = offsetTag.find(clean)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val by = byTag.find(clean)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
        val lines = ArrayList<LyricLine>()
        for (raw in clean.lineSequence()) {
            val tags = timeTag.findAll(raw).toList()
            if (tags.isEmpty()) continue
            val body = raw.substring(tags.last().range.last + 1)
            val words = wordTag.findAll(body).toList().let { found ->
                found.mapIndexed { i, m ->
                    val end = if (i + 1 < found.size) found[i + 1].range.first else body.length
                    LyricWord(ms(m.groupValues[1], m.groupValues[2], m.groupValues[3]), body.substring(m.range.last + 1, end))
                }.filter { it.text.isNotEmpty() }
            }
            val lineText = body.replace(wordTag, "").trim()
            for (t in tags) {
                lines += LyricLine(ms(t.groupValues[1], t.groupValues[2], t.groupValues[3]), lineText, words)
            }
        }
        if (lines.isEmpty()) return Lyrics.Plain(clean.trim(), source)
        lines.sortBy { it.timeMs }
        return Lyrics.Synced(pairTranslations(lines), offset, source, raw = clean, by = by)
    }

    /**
     * A second line with the same time as the one before it is the usual way LRC files carry a translation: it
     * becomes that line's [LyricLine.sub] instead of a line of its own. An exact repeat is dropped, and a blank line
     * gives way to the one with words.
     */
    internal fun pairTranslations(lines: List<LyricLine>): List<LyricLine> {
        val out = ArrayList<LyricLine>(lines.size)
        for (line in lines) {
            val prev = out.lastOrNull()
            if (prev == null || prev.timeMs != line.timeMs) {
                out += line
                continue
            }
            when {
                line.text.isBlank() || line.text == prev.text -> Unit
                prev.text.isBlank() -> out[out.lastIndex] = line
                prev.sub == null -> out[out.lastIndex] = prev.copy(sub = line.text)
                else -> out += line
            }
        }
        return out
    }

    /** Synced lyrics back to LRC text (for lyrics that didn't come from LRC, like SYLT tags). */
    fun format(lyrics: Lyrics.Synced): String = buildString {
        fun stamp(ms: Long) = "%02d:%02d.%02d".format(ms / 60_000, ms / 1000 % 60, ms % 1000 / 10)
        if (lyrics.fileOffsetMs != 0L) append("[offset:").append(lyrics.fileOffsetMs).append("]\n")
        lyrics.lines.forEach { l ->
            append('[').append(stamp(l.timeMs)).append(']')
            if (l.words.isEmpty()) append(l.text) else l.words.forEach { w -> append('<').append(stamp(w.timeMs)).append('>').append(w.text) }
            append('\n')
        }
    }
}

/** Reading lyric text files in whatever encoding they were saved in. */
object LyricsText {
    /**
     * Decodes a text file's bytes: UTF-8 (with or without a byte-order mark), UTF-16 with a byte-order mark, or,
     * when the bytes aren't valid UTF-8, the older Windows Latin encoding many lyric files were saved in.
     */
    fun decode(bytes: ByteArray): String {
        if (bytes.size >= 2) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            if (b0 == 0xFF && b1 == 0xFE) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            if (b0 == 0xFE && b1 == 0xFF) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        val start = if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) 3 else 0
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes, start, bytes.size - start))
                .toString()
        } catch (_: CharacterCodingException) {
            String(bytes, start, bytes.size - start, runCatching { Charset.forName("windows-1252") }.getOrDefault(Charsets.ISO_8859_1))
        }
    }

    fun read(file: File): String = decode(file.readBytes())
}

/** Lyric files next to a song: "song.lrc", or "Artist - Title.lrc" in the same folder, and "song.txt". */
object Sidecar {
    data class Files(val lrc: File?, val txt: File?)

    fun find(track: app.bobbee.music.data.Track): Files = find(track.path, (listOf(track.artist) + track.artists).distinct(), track.title)

    fun find(path: String, artists: List<String>, title: String): Files {
        val base = path.substringBeforeLast('.')
        val dir = File(path).parentFile
        val named = if (dir != null && title.isNotBlank()) artists.filter { it.isNotBlank() }.map { File(dir, "$it - $title.lrc") } else emptyList()
        val lrc = (listOf(File("$base.lrc"), File("$base.LRC")) + named).firstOrNull { it.canRead() }
        val txt = listOf(File("$base.txt"), File("$base.TXT")).firstOrNull { it.canRead() }
        return Files(lrc, txt)
    }

    fun load(file: File): Lyrics? = runCatching { Lrc.parse(LyricsText.read(file), "File · ${file.name}") }.getOrNull()
}
