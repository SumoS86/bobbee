package app.bobbee.music.data

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

// Songs built and taken apart byte by byte for tests, without any of the app's own code.

/** ID3v2 tags. */
internal object Frames {
    class Frame(val id: String, val body: ByteArray, val flags: Int = 0) {
        /** Without the zeros that keep it from looking like sound (2.4). */
        val plain: ByteArray get() = if (flags and 2 != 0) unstuff(body) else body
        val text: String get() = when (body[0].toInt()) { 0 -> String(body, 1, body.size - 1, Charsets.ISO_8859_1); 1 -> String(body, 1, body.size - 1, Charsets.UTF_16); else -> String(body, 1, body.size - 1) }.trimEnd('\u0000')
        override fun toString() = "$id $flags ${body.toList()}"
    }

    private fun seven(n: Int) = byteArrayOf((n shr 21 and 127).toByte(), (n shr 14 and 127).toByte(), (n shr 7 and 127).toByte(), (n and 127).toByte())
    private fun seven(b: ByteArray, at: Int) = (b[at].toInt() shl 21) or (b[at + 1].toInt() shl 14) or (b[at + 2].toInt() shl 7) or b[at + 3].toInt()
    private fun stuff(b: ByteArray) = ByteArrayOutputStream().also { o -> b.forEachIndexed { i, x -> o.write(x.toInt()); if (x == (-1).toByte() && (i == b.lastIndex || b[i + 1] == 0.toByte() || b[i + 1].toInt() and 0xE0 == 0xE0)) o.write(0) } }.toByteArray()
    private fun unstuff(b: ByteArray) = b.filterIndexed { i, x -> !(x == 0.toByte() && i > 0 && b[i - 1] == (-1).toByte()) }.toByteArray()

    fun build(version: Int, frames: List<Frame>, flags: Int = 0, extra: ByteArray = ByteArray(0), padding: Int = 10, otherSizes: Boolean = false): ByteArray {
        val o = ByteArrayOutputStream()
        for (f in frames) {
            val body = if (version == 4 && flags and 0x80 != 0) stuff(f.body) else f.body
            o.write(f.id.toByteArray())
            if (version == 2) o.write(byteArrayOf((body.size shr 16).toByte(), (body.size shr 8).toByte(), body.size.toByte()))
            else {
                o.write(if ((version == 4) != otherSizes) seven(body.size) else ByteBuffer.allocate(4).putInt(body.size).array())
                o.write(byteArrayOf(0, (f.flags or if (version == 4 && flags and 0x80 != 0) 2 else 0).toByte()))
            }
            o.write(body)
        }
        var all = extra + o.toByteArray()
        if (version < 4 && flags and 0x80 != 0) all = stuff(all)
        all += ByteArray(padding)
        return "ID3".toByteArray() + byteArrayOf(version.toByte(), 0, flags.toByte()) + seven(all.size) + all
    }

    fun size(b: ByteArray): Int = if (b.size < 10 || String(b, 0, 3) != "ID3") 0 else 10 + seven(b, 6) + if (b[5].toInt() and 0x10 != 0) 10 else 0

    /** Only as this app writes them and [build] does with the usual sizes. */
    fun read(b: ByteArray): List<Frame> {
        val version = b[3].toInt()
        val flags = b[5].toInt() and 0xFF
        var all = b.copyOfRange(10, 10 + seven(b, 6))
        if (version < 4 && flags and 0x80 != 0) all = unstuff(all)
        var at = if (flags and 0x40 == 0) 0 else if (version == 4) seven(all, 0) else 4 + ByteBuffer.wrap(all).int
        val out = ArrayList<Frame>()
        val idSize = if (version == 2) 3 else 4
        val head = if (version == 2) 6 else 10
        while (at + head <= all.size && all[at] != 0.toByte()) {
            val id = String(all, at, idSize, Charsets.ISO_8859_1)
            val plain = if (version == 2) ByteBuffer.wrap(all, at + 2, 4).int and 0xFFFFFF else ByteBuffer.wrap(all, at + 4, 4).int
            var size = if (version == 4) seven(all, at + 4) else plain
            fun ends(n: Int) = at + head + n == all.size || (at + head + n in 0 until all.size && (all[at + head + n] == 0.toByte() || all[at + head + n] in 65..90))
            if (version > 2 && !ends(size)) size = if (version == 4) plain else seven(all, at + 4)
            out += Frame(id, all.copyOfRange(at + head, at + head + size), if (version == 2) 0 else all[at + 9].toInt() and if (version == 4) 0xFF else 0xFF)
            at += head + size
        }
        return out
    }
}

/** A FLAC's blocks (kind and contents), what comes before them, and its sound. */
internal class Blocks(private val b: ByteArray) {
    private val start = Frames.size(b)
    val before: ByteArray = b.copyOf(start)
    val blocks = ArrayList<Pair<Int, ByteArray>>()
    val sound: ByteArray

    init {
        check(String(b, start, 4) == "fLaC")
        var at = start + 4
        do {
            val head = ByteBuffer.wrap(b, at, 4).int
            blocks += (head ushr 24 and 127) to b.copyOfRange(at + 4, at + 4 + (head and 0xFFFFFF))
            at += 4 + (head and 0xFFFFFF)
        } while (head > 0)
        sound = b.copyOfRange(at, b.size)
    }

    fun with(blocks: List<Pair<Int, ByteArray>>): ByteArray = blocks.foldIndexed("fLaC".toByteArray()) { i, all, (kind, c) ->
        all + ByteBuffer.allocate(4).putInt((if (i == blocks.lastIndex) 1 shl 31 else 0) or (kind shl 24) or c.size).array() + c
    } + sound
}

/** Ogg pages. */
internal object Pages {
    class Page(val raw: ByteArray, val at: Int) {
        private val b = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        val flags = raw[5].toInt()
        val place = b.getLong(6)
        val serial = b.getInt(14)
        val number = b.getInt(18)
        val laces = List(raw[26].toInt() and 255) { raw[27 + it].toInt() and 255 }
        val body: ByteArray = raw.copyOfRange(27 + laces.size, raw.size)
        val good = b.getInt(22) == sum(raw.copyOf().also { ByteBuffer.wrap(it).putInt(22, 0) })
    }

    /** One bit at a time, as the Ogg page describes it. */
    private fun sum(b: ByteArray): Int {
        var r = 0
        for (x in b) { r = r xor (x.toInt() shl 24); repeat(8) { r = if (r < 0) (r shl 1) xor 0x04C11DB7 else r shl 1 } }
        return r
    }

    /** The whole pages from the start on; anything after them is left out. */
    fun read(b: ByteArray): List<Page> {
        val out = ArrayList<Page>()
        var at = 0
        while (at + 27 <= b.size && String(b, at, 4, Charsets.ISO_8859_1) == "OggS") {
            val n = b[at + 26].toInt() and 255
            if (at + 27 + n > b.size) break
            val end = at + 27 + n + (0 until n).sumOf { b[at + 27 + it].toInt() and 255 }
            if (end > b.size) break
            out += Page(b.copyOfRange(at, end), at)
            at = end
        }
        return out
    }

    fun packets(pages: List<Page>): List<ByteArray> {
        val out = ArrayList<ByteArray>()
        val now = ByteArrayOutputStream()
        for (p in pages) {
            var at = 0
            for (l in p.laces) { now.write(p.body, at, l); at += l; if (l < 255) { out += now.toByteArray(); now.reset() } }
        }
        return out
    }

    fun cut(packets: List<ByteArray>): List<Int> = packets.flatMap { p -> List(p.size / 255) { 255 } + p.size % 255 }

    fun page(serial: Int, number: Int, flags: Int, place: Long, laces: List<Int>, body: ByteArray): ByteArray {
        val b = ByteBuffer.allocate(27 + laces.size + body.size).order(ByteOrder.LITTLE_ENDIAN).put("OggS".toByteArray()).put(0).put(flags.toByte()).putLong(place).putInt(serial).putInt(number).putInt(0).put(laces.size.toByte())
        laces.forEach { b.put(it.toByte()) }
        b.put(body)
        return b.array().also { b.putInt(22, sum(it)) }
    }
}
