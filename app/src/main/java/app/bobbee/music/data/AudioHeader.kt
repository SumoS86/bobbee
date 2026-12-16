package app.bobbee.music.data

/**
 * Bits per sample from the start of a FLAC or WAV file, which TagLib (as Bobbee uses it) doesn't report: for "24-bit"
 * on the quality tag. Pure, so it's tested on bytes.
 */
object AudioHeader {
    /** The first bytes to read: enough for a FLAC's STREAMINFO after an ID3 tag of a few kB, or a WAV's fmt chunk. */
    const val READ = 64 * 1024

    fun bitsPerSample(head: ByteArray): Int? = flac(head) ?: wav(head)

    private fun u8(b: ByteArray, i: Int) = b[i].toInt() and 0xFF

    private fun flac(b: ByteArray): Int? {
        var at = 0
        // Some FLAC files start with an ID3v2 tag: its size is four 7-bit bytes.
        if (b.size >= 10 && b[0] == 'I'.code.toByte() && b[1] == 'D'.code.toByte() && b[2] == '3'.code.toByte()) {
            at = 10 + ((u8(b, 6) shl 21) or (u8(b, 7) shl 14) or (u8(b, 8) shl 7) or u8(b, 9))
        }
        if (b.size < at + 8 + 18) return null
        if (String(b, at, 4, Charsets.US_ASCII) != "fLaC") return null
        // The first metadata block is always STREAMINFO (type 0): bits per sample minus one is 5 bits across bytes 12 and 13.
        if (u8(b, at + 4) and 0x7F != 0) return null
        val info = at + 8
        return (((u8(b, info + 12) and 0x01) shl 4) or (u8(b, info + 13) shr 4)) + 1
    }

    private fun wav(b: ByteArray): Int? {
        if (b.size < 12 || String(b, 0, 4, Charsets.US_ASCII) != "RIFF" || String(b, 8, 4, Charsets.US_ASCII) != "WAVE") return null
        var at = 12
        while (at + 8 <= b.size) {
            val id = String(b, at, 4, Charsets.US_ASCII)
            val size = u8(b, at + 4) or (u8(b, at + 5) shl 8) or (u8(b, at + 6) shl 16) or (u8(b, at + 7) shl 24)
            if (id == "fmt ") return if (at + 8 + 16 <= b.size) u8(b, at + 22) or (u8(b, at + 23) shl 8) else null
            if (size < 0) return null
            at += 8 + size + (size and 1)
        }
        return null
    }
}
