package app.bobbee.music.lyrics

import java.lang.Character.UnicodeScript

/**
 * Romanised readings under lyric lines written in other scripts, worked out on the phone with Android's own ICU (no
 * download, nothing online), using the familiar system for each script:
 * - Russian and other Cyrillic: BGN ("Ya tebya lyublyu");
 * - Greek: BGN;
 * - Korean: Hangul-Latin;
 * - Chinese: pinyin with tones;
 * - kana: Hepburn-like.
 * Thai, Hebrew and Arabic are left alone, because ICU's readings of them are hard to read or incomplete.
 *
 * In a Japanese song (one with any kana), lines with kanji are left alone: ICU reads kanji as Mandarin, which would
 * be wrong. Lines that already have a second line (a translation in the file) keep it.
 */
object Romanise {
    private val leave = setOf(UnicodeScript.LATIN, UnicodeScript.COMMON, UnicodeScript.INHERITED, UnicodeScript.UNKNOWN)
    private val kana = setOf(UnicodeScript.HIRAGANA, UnicodeScript.KATAKANA)

    private fun scripts(text: String): Set<UnicodeScript> {
        val out = HashSet<UnicodeScript>()
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (Character.isLetter(cp)) out += UnicodeScript.of(cp)
            i += Character.charCount(cp)
        }
        return out
    }

    /** Whether [text] has letters in a script other than Latin. */
    fun needs(text: String): Boolean = scripts(text).any { it !in leave }

    /** The scripts of [text]'s letters, other than Latin: empty for "Rentaro Taki", katakana for "レンタロー・タキ". */
    fun otherScripts(text: String): Set<UnicodeScript> = scripts(text) - leave

    fun apply(lyrics: Lyrics.Synced, transliterate: (String) -> String): Lyrics.Synced {
        val japanese = lyrics.lines.any { line -> scripts(line.text).any { it in kana } }
        var changed = false
        val lines = lyrics.lines.map { line ->
            if (line.sub != null) return@map line
            val s = scripts(line.text)
            if (s.none { it !in leave }) return@map line
            if (japanese && UnicodeScript.HAN in s) return@map line
            val reading = runCatching { transliterate(line.text) }.getOrNull()?.trim()
            if (reading.isNullOrEmpty() || reading == line.text) line else line.copy(sub = reading).also { changed = true }
        }
        return if (changed) lyrics.copy(lines = lines) else lyrics
    }

    private val skipped = setOf(UnicodeScript.THAI, UnicodeScript.HEBREW, UnicodeScript.ARABIC, UnicodeScript.SYRIAC, UnicodeScript.THAANA)

    /** The ICU transliterator for a line, by the scripts in it, or null to leave the line as it is. */
    fun transliteratorFor(text: String): String? {
        val s = scripts(text) - leave
        return when {
            s.isEmpty() || s.any { it in skipped } -> null
            UnicodeScript.HANGUL in s -> "Hangul-Latin"
            UnicodeScript.HIRAGANA in s || UnicodeScript.KATAKANA in s -> "Any-Latin"
            UnicodeScript.HAN in s -> "Han-Latin"
            UnicodeScript.CYRILLIC in s -> "Russian-Latin/BGN"
            UnicodeScript.GREEK in s -> "Greek-Latin/BGN"
            else -> "Any-Latin/BGN"
        }
    }

    /**
     * A word written with only its first letter in capitals keeps that in the reading: BGN writes "Я" as "YA", which
     * reads as shouting at the start of a line.
     */
    fun keepCase(source: String, reading: String): String {
        val from = source.split(' ')
        val to = reading.split(' ')
        if (from.size != to.size) return reading
        return to.indices.joinToString(" ") { i ->
            val w = from[i]
            val r = to[i]
            val titled = w.firstOrNull()?.isUpperCase() == true && w.drop(1).none { it.isUpperCase() }
            if (titled && r.length > 1 && r.drop(1).any { it.isUpperCase() }) r.take(1) + r.drop(1).lowercase() else r
        }
    }

    private val made = HashMap<String, android.icu.text.Transliterator>()

    /** Android's ICU transliteration to Latin letters. Building each one is slow the first time, so call this off the main thread. */
    fun icu(text: String): String = keepCase(text, latin(text))

    /**
     * [text] in Latin letters by the same transliterator as the lyrics' readings ([transliteratorFor]), as it comes, or
     * [text] itself when it's left alone. Off the main thread, as [icu].
     */
    fun latin(text: String): String {
        val id = transliteratorFor(text) ?: return text
        return synchronized(this) { made.getOrPut(id) { android.icu.text.Transliterator.getInstance(id) }.transliterate(text) }
    }
}
