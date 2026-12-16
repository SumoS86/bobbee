package app.bobbee.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AudioHeaderTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    // The first bytes of files made with ffmpeg.
    private val flac24 = bytes(102, 76, 97, 67, 0, 0, 0, 34, 4, 0, 4, 0, 0, 1, 59, 0, 1, 126, 23, 112, 1, 112, 0, 1, 119, 0, 57, 70, 95, -68, -80, -38, -28, -43, -32, 16, 74, 75, 113, 17, 87, -56)
    private val flac16 = bytes(102, 76, 97, 67, 0, 0, 0, 34, 4, 0, 4, 0, 0, 0, 85, 0, 1, -121, 10, -60, 64, -16, 0, 0, -84, 68, -92, -124, -74, 96, -39, -32, 51, -80, -101, -19, -98, 104)
    private val wav24 = bytes(82, 73, 70, 70, 42, 5, 2, 0, 87, 65, 86, 69, 102, 109, 116, 32, 40, 0, 0, 0, -2, -1, 1, 0, 68, -84, 0, 0, -52, 4, 2, 0, 3, 0, 24, 0, 22, 0, 24, 0)

    @Test fun `flac streaminfo gives the bit depth`() {
        assertEquals(24, AudioHeader.bitsPerSample(flac24))
        assertEquals(16, AudioHeader.bitsPerSample(flac16))
    }

    @Test fun `a flac with an id3 tag in front still reads`() {
        val id3 = bytes('I'.code, 'D'.code, '3'.code, 3, 0, 0, 0, 0, 0, 20) + ByteArray(20)
        assertEquals(24, AudioHeader.bitsPerSample(id3 + flac24))
    }

    @Test fun `wav fmt chunk gives the bit depth`() {
        assertEquals(24, AudioHeader.bitsPerSample(wav24))
    }

    @Test fun `other files and short reads give nothing`() {
        assertNull(AudioHeader.bitsPerSample(bytes(0x49, 0x44, 0x33))) // an MP3's ID3 start, cut short
        assertNull(AudioHeader.bitsPerSample(ByteArray(64)))
        assertNull(AudioHeader.bitsPerSample(flac24.copyOf(20)))
    }
}
