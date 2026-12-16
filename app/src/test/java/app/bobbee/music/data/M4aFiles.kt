package app.bobbee.music.data

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import kotlin.random.Random

/**
 * Builds and reads M4A files for the tests, sharing no code with the app, so a mistake in how the app reads them can't
 * hide itself. The sound is tiny.m4a's (a sine, made with ffmpeg).
 */
internal object M4aFiles {
    val tiny: ByteArray = File("src/androidTest/assets/tags/tiny.m4a").readBytes()

    class Box(val type: String, val bytes: ByteArray, val body: Int) {
        val content: ByteArray get() = bytes.copyOfRange(body, bytes.size)
    }

    fun cat(vararg parts: ByteArray): ByteArray = parts.fold(ByteArray(0)) { a, b -> a + b }

    fun box(type: String, vararg content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).run { writeInt(8 + content.sumOf { it.size }); write(type.toByteArray(Charsets.ISO_8859_1)); content.forEach { write(it) } }
        return out.toByteArray()
    }

    fun wideBox(type: String, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).run { writeInt(1); write(type.toByteArray(Charsets.ISO_8859_1)); writeLong(16L + content.size); write(content) }
        return out.toByteArray()
    }

    fun ints(vararg n: Int): ByteArray = ByteBuffer.allocate(4 * n.size).apply { n.forEach { putInt(it) } }.array()

    fun data(value: ByteArray, type: Int = 1, language: Int = 0) = box("data", ints(type, language), value)

    fun item(id: String, vararg values: String): ByteArray = box(id, *values.map { data(it.toByteArray()) }.toTypedArray())

    fun named(name: String, vararg values: String, mean: String = "com.apple.iTunes"): ByteArray =
        box("----", box("mean", ints(0), mean.toByteArray()), box("name", ints(0), name.toByteArray()), *values.map { data(it.toByteArray()) }.toTypedArray())

    /** The boxes in [b], which must fill it. Trailing zeros are left out. */
    fun boxes(b: ByteArray): List<Box> {
        val out = ArrayList<Box>()
        var at = 0
        while (at < b.size) {
            if (b.drop(at).take(64).all { it == 0.toByte() } && (at until b.size).all { b[it] == 0.toByte() }) break
            val h = ByteBuffer.wrap(b, at, b.size - at)
            var size = h.int.toLong() and 0xffffffffL
            val type = String(ByteArray(4).also { h.get(it) }, Charsets.ISO_8859_1)
            val body = if (size == 1L) { size = h.long; 16 } else 8
            if (size == 0L) size = (b.size - at).toLong()
            require(size >= body && at + size <= b.size) { "bad box $type of $size at $at" }
            out += Box(type, b.copyOfRange(at, (at + size).toInt()), body)
            at += size.toInt()
        }
        return out
    }

    fun find(b: ByteArray, vararg path: String): ByteArray? {
        var here = b
        for (p in path) here = boxes(here).firstOrNull { it.type == p }?.let { if (p == "meta" && path.contains("udta")) it.content.copyOfRange(4, it.content.size) else it.content } ?: return null
        return here
    }

    /** The tag items' bytes, in order, by name ("©ART", "----:com.apple.iTunes:ARTISTS"). */
    fun items(file: ByteArray): List<Pair<String, ByteArray>> =
        find(file, "moov", "udta", "meta", "ilst")?.let(::boxes).orEmpty().map { i ->
            // A damaged one may have no name that can be read.
            val name = if (i.type != "----") i.type else runCatching {
                val parts = boxes(i.content)
                fun s(t: String) = parts.single { it.type == t }.content.let { String(it, 4, it.size - 4) }
                "----:" + s("mean") + ":" + s("name")
            }.getOrDefault("----")
            name to i.bytes
        }

    /** The text values of every item called [id], in order. */
    fun values(file: ByteArray, id: String): List<String> =
        items(file).filter { it.first == id }.flatMap { (_, b) -> boxes(b.copyOfRange(8, b.size)).filter { it.type == "data" }.map { d -> String(d.content, 8, d.content.size - 8) } }

    fun audio(file: ByteArray): List<ByteArray> = boxes(file).filter { it.type == "mdat" }.map { it.content }

    private fun tables(file: ByteArray): List<Box> = boxes(find(file, "moov")!!).filter { it.type == "trak" }
        .flatMap { t -> boxes(find(t.content, "mdia", "minf", "stbl")!!).filter { it.type == "stco" || it.type == "co64" } }

    fun offsets(file: ByteArray): List<Long> = tables(file).flatMap { t ->
        val b = ByteBuffer.wrap(t.content).apply { int }
        List(b.int) { if (t.type == "co64") b.long else b.int.toLong() and 0xffffffffL }
    }

    /** What the first bytes of each chunk are, by the file's own list of where the chunks are. */
    fun chunks(file: ByteArray): List<List<Byte>> = offsets(file).map { o -> file.copyOfRange(o.toInt(), minOf(file.size, o.toInt() + 16)).toList() }

    /** Everything that's neither tags, audio, offsets nor padding, flattened for comparing. */
    fun rest(file: ByteArray): List<String> {
        val out = ArrayList<String>()
        fun walk(b: ByteArray, path: String) {
            for (x in boxes(b)) when {
                x.type in setOf("free", "skip", "wide", "udta", "mdat") && x.type != "udta" -> {}
                x.type in setOf("moov", "trak", "mdia", "minf", "stbl") -> { out += "$path/${x.type}"; walk(x.content, "$path/${x.type}") }
                x.type == "udta" && path == "/moov" -> walk(x.content, "$path/udta")
                x.type == "meta" && path == "/moov/udta" -> {}
                x.type in setOf("stco", "co64") -> out += "$path/${x.type} ${x.content.take(8)}"
                else -> out += "$path/${x.type} ${x.content.contentHashCode()} ${x.content.size}"
            }
        }
        walk(file, "")
        return out
    }

    /** How a file is put together, for [build]. */
    class Plan(
        val items: List<ByteArray>? = emptyList(),
        val indexFirst: Boolean = false,
        val wideOffsets: Boolean = false,
        val wideAudio: Boolean = false,
        val audioParts: Int = 1,
        val tracks: Int = 1,
        val room: Int = 0,
        val gap: Int = 0,
        val topFree: Boolean = true,
        val zeros: Int = 0,
        val userData: List<ByteArray> = emptyList(),
        val inIndex: List<ByteArray> = emptyList(),
        val metaBefore: Boolean = false,
        val fragments: Boolean = false,
    )

    fun build(p: Plan): ByteArray {
        val top = boxes(tiny)
        val sound = top.first { it.type == "mdat" }.content
        val index = boxes(top.first { it.type == "moov" }.content)
        val ftyp = top.first { it.type == "ftyp" }.bytes
        if (p.fragments) return fragmented(p, ftyp, sound, index)
        val size = sound.size / p.audioParts
        val parts = List(p.audioParts) { i -> sound.copyOfRange(i * size, if (i == p.audioParts - 1) sound.size else (i + 1) * size) }
        val audio = parts.map { if (p.wideAudio) wideBox("mdat", it) else box("mdat", it) }
        val head = if (p.wideAudio) 16 else 8

        fun trak(starts: List<Int>): ByteArray {
            fun rebuild(b: Box): ByteArray = when (b.type) {
                "trak", "mdia", "minf", "stbl" -> box(b.type, *boxes(b.content).map(::rebuild).toTypedArray())
                // A few chunks in each part of the audio.
                "stco" -> starts.flatMap { s -> listOf(s, s + size / 3, s + size / 2) }.let { o ->
                    if (p.wideOffsets) box("co64", ints(0, o.size), ByteBuffer.allocate(8 * o.size).apply { o.forEach { putLong(it.toLong()) } }.array())
                    else box("stco", ints(0, o.size), ints(*o.toIntArray()))
                }
                else -> b.bytes
            }
            return rebuild(index.first { it.type == "trak" })
        }

        fun moov(starts: List<Int>): ByteArray =
            box("moov", index.first { it.type == "mvhd" }.bytes, *p.inIndex.toTypedArray(), *Array(p.tracks) { trak(starts) }, userData(p))

        val gap = if (p.gap > 0) box("free", ByteArray(p.gap)) else ByteArray(0)
        val lead = if (p.topFree) box("free") else ByteArray(0)
        fun starts(from: Int): List<Int> { var at = from; return audio.map { a -> (at + head).also { at += a.size } } }
        val length = moov(starts(0)).size
        val file = if (p.indexFirst) cat(ftyp, moov(starts(ftyp.size + length + gap.size)), gap, *audio.toTypedArray())
        else cat(ftyp, lead, *audio.toTypedArray(), moov(starts(ftyp.size + lead.size)), gap)
        return file + ByteArray(p.zeros)
    }

    private fun userData(p: Plan): ByteArray {
        val tags = p.items?.let { i ->
            val hdlr = box("hdlr", ints(0, 0), "mdirappl".toByteArray(), ByteArray(9))
            listOf(box("meta", ints(0), hdlr, box("ilst", *i.toTypedArray()), if (p.room > 0) box("free", ByteArray(p.room)) else ByteArray(0)))
        }.orEmpty()
        val inside = if (p.metaBefore) tags + p.userData else p.userData + tags
        return if (inside.isEmpty()) ByteArray(0) else box("udta", *inside.toTypedArray())
    }

    /** One of a fragmented file's pieces: its own index, then its sound. [at] is where the piece is, if it's to say so. */
    fun fragment(number: Int, sound: ByteArray, at: Long? = null, more: ByteArray = ByteArray(0)): ByteArray {
        fun moof(size: Int): ByteArray {
            val tfhd = if (at == null) box("tfhd", ints(0x020000, 1)) else box("tfhd", ints(1, 1), ByteBuffer.allocate(8).putLong(at).array())
            val trun = box("trun", ints(0x201, 2, size + 8, sound.size / 2, sound.size - sound.size / 2))
            return box("moof", box("mfhd", ints(0, number)), box("traf", tfhd, box("tfdt", ints(0, number * 1024)), trun, more))
        }
        return moof(moof(0).size) + box("mdat", sound)
    }

    /** As YouTube sends them: an index with no chunks of its own, a list of the fragments, then the fragments. */
    private fun fragmented(p: Plan, ftyp: ByteArray, sound: ByteArray, index: List<Box>): ByteArray {
        fun rebuild(b: Box): ByteArray = when (b.type) {
            "trak", "mdia", "minf", "stbl" -> box(b.type, *boxes(b.content).map(::rebuild).toTypedArray())
            "stco" -> box("stco", ints(0, 0))
            else -> b.bytes
        }
        val parts = List(3) { i -> fragment(i + 1, sound.copyOfRange(i * sound.size / 3, (i + 1) * sound.size / 3)) }
        val mvex = box("mvex", box("trex", ints(0, 1, 1, 1024, 0, 0)))
        val trak = rebuild(index.first { it.type == "trak" })
        val mvhd = index.first { it.type == "mvhd" }.bytes
        val moov = if (p.indexFirst) box("moov", userData(p), mvhd, *p.inIndex.toTypedArray(), mvex, trak) else box("moov", mvhd, *p.inIndex.toTypedArray(), mvex, trak, userData(p))
        val sidx = box("sidx", ints(0, 1, 44100, 0, 0, parts.size), *parts.map { ints(it.size, 1024, 0) }.toTypedArray())
        val gap = if (p.gap > 0) box("free", ByteArray(p.gap)) else ByteArray(0)
        return cat(ftyp, moov, gap, sidx, *parts.toTypedArray())
    }

    /** Android's own MP4 writer puts this before the tracks: a meta box in QuickTime's form, without the four bytes of version. */
    val androidVersion: ByteArray = box(
        "meta", box("hdlr", ints(0, 0), "mdta".toByteArray(), ByteArray(13)), box("keys", ints(0, 1), box("mdta", "com.android.version".toByteArray())),
        box("ilst", box("\u0000\u0000\u0000\u0001", data("17".toByteArray()))),
    )

    fun random(r: Random): Plan {
        fun <T> some(chance: Double, make: () -> T): T? = if (r.nextDouble() < chance) make() else null
        fun word() = List(r.nextInt(1, 12)) { "abcdefghij éü滝ü".random(r) }.joinToString("").trim().ifEmpty { "x" }
        fun words(most: Int) = Array(r.nextInt(1, most + 1)) { word() }
        val items = buildList {
            for (id in listOf("©nam", "©ART", "aART", "©alb", "©gen", "©wrt", "©day", "©cmt", "©lyr", "sonm", "soar", "©too"))
                some(0.5) { add(item(id, *words(if (id == "©nam" || id == "©day") 1 else 3))) }
            some(0.2) { add(item("©ART", word())) }
            for (n in listOf("ARTISTS", "MusicBrainz Artist Id", "MOOD", "LABEL")) some(0.4) { add(named(n, *words(4))) }
            some(0.2) { add(named("odd", word(), mean = "org.example")) }
            some(0.5) { add(box("trkn", data(byteArrayOf(0, 0, 0, r.nextInt(1, 30).toByte(), 0, r.nextInt(0, 30).toByte(), 0, 0), type = 0))) }
            some(0.3) { add(box("disk", data(byteArrayOf(0, 0, 0, 1, 0, 2), type = 0))) }
            some(0.3) { add(box("tmpo", data(byteArrayOf(0, r.nextInt(60, 127).toByte()), type = 21))) }
            some(0.3) { add(box("cpil", data(byteArrayOf(1), type = 21))) }
            some(0.2) { add(box("gnre", data(byteArrayOf(0, 3), type = 0))) }
            some(0.4) { add(box("covr", *Array(r.nextInt(1, 4)) { data(r.nextBytes(r.nextInt(20, 3000)), type = if (r.nextBoolean()) 13 else 14) })) }
            some(0.2) { add(box("xyz1", data(r.nextBytes(r.nextInt(0, 40)), type = r.nextInt(0, 30), language = r.nextInt()))) }
            some(0.1) { add(box("AAPR", r.nextBytes(12))) }
        }
        return Plan(
            items = if (r.nextInt(8) == 0) null else items.shuffled(r),
            indexFirst = r.nextBoolean(), wideOffsets = r.nextInt(4) == 0, wideAudio = r.nextInt(8) == 0,
            audioParts = if (r.nextInt(4) == 0) 2 else 1, tracks = if (r.nextInt(6) == 0) 2 else 1,
            room = if (r.nextBoolean()) r.nextInt(1, 3000) else 0, gap = if (r.nextBoolean()) r.nextInt(1, 3000) else 0,
            topFree = r.nextBoolean(), zeros = if (r.nextInt(8) == 0) r.nextInt(8, 300) else 0,
            userData = listOfNotNull(some(0.2) { box("chpl", r.nextBytes(30)) }, some(0.2) { box("name", r.nextBytes(9)) }),
            inIndex = listOfNotNull(some(0.3) { androidVersion }), metaBefore = r.nextBoolean(), fragments = r.nextInt(4) == 0,
        )
    }
}
