package io.github.lighttable.exif

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * RAW に埋め込まれたプレビュー JPEG の場所を探す（CLAUDE.md 方針 6：現像はしない）。Android に依存しない。
 *
 * - TIFF 系（DNG、CR2、NEF、ARW、PEF、SRW、ERF、3FR など）：IFD と SubIFD をたどり、
 *   JPEG のプレビューのうち最も大きいものを選ぶ。RAW 本体（ロスレス JPEG＝SOF3）は除く。
 * - RW2（Panasonic）：タグ 0x002E に埋め込まれた JPEG。
 * - RAF（FUJIFILM）：ヘッダーの 84 バイト目にある JPEG の位置と長さ。
 * - メーカーノートの中のプレビュー（2026-11-23。raw.pixls.us の実ファイルで確かめた）
 *   - 古い NEF（D100・D2H など）：IFD には 160×120 の非圧縮しかなく、Nikon のメーカーノートの 0x11 の IFD に 570×375。
 *   - ORF：Olympus のメーカーノートの 0x2020 の IFD に、新しい機種は 3200×2400 など、E-1 は 1280×960。
 *   - Leica M (Typ 240・246・262) の DNG：IFD には 160×120 しかなく、Leica のメーカーノートの 0x0300 に 1472×976。
 *     端末の読み込み（ImageDecoder）で RAW そのものを読めるので、leica = true のときだけ探す（一覧のサムネイルとウィジェット用）。
 * - CR3 などは未対応（null）。呼ぶ側で Exif のサムネイルや端末の読み込みに切り替える。
 */
object RawPreviewExtractor {

    /** ファイルの一部を読む口（実機では FileChannel、テストではバイト配列） */
    interface Source {
        val size: Long
        fun read(offset: Long, length: Int): ByteArray
    }

    class ArraySource(private val bytes: ByteArray) : Source {
        override val size: Long get() = bytes.size.toLong()
        override fun read(offset: Long, length: Int): ByteArray {
            if (offset < 0 || offset >= bytes.size) return ByteArray(0)
            val end = minOf(bytes.size.toLong(), offset + length).toInt()
            return bytes.copyOfRange(offset.toInt(), end)
        }
    }

    class ChannelSource(private val channel: FileChannel) : Source {
        override val size: Long get() = channel.size()
        override fun read(offset: Long, length: Int): ByteArray {
            if (offset < 0 || offset >= size) return ByteArray(0)
            val buf = ByteBuffer.allocate(minOf(length.toLong(), size - offset).toInt())
            var pos = offset
            while (buf.hasRemaining()) {
                val n = channel.read(buf, pos)
                if (n <= 0) break
                pos += n
            }
            return buf.array().copyOf(buf.position())
        }
    }

    data class Preview(val offset: Long, val length: Int)

    /** 大きすぎるプレビューは扱わない（壊れたファイルで巨大な確保をしない） */
    private const val MAX_PREVIEW = 64 * 1024 * 1024
    private const val MAX_IFDS = 64

    /** 42：TIFF、0x55：RW2、0x4F52 / 0x5352：ORF */
    private val TIFF_MAGICS = setOf(42, 0x55, 0x4F52, 0x5352)

    /**
     * leica：Leica のメーカーノートの中のプレビューも探すか。ビューアは、プレビューが 1024px 以上あれば RAW を読まずに
     * それを使うので、ビューアでは探さない（M262 は今までどおり RAW そのものを読む）
     */
    fun find(src: Source, leica: Boolean = false): Preview? {
        val head = src.read(0, 100)
        if (head.size < 8) return null
        return when {
            head.startsWith("FUJIFILMCCD-RAW".toByteArray()) -> raf(src, head)
            Tiff.byteOrder(head[0], head[1]) != null -> tiff(src, leica)
            else -> null
        }
    }

    fun extract(src: Source, leica: Boolean = false): ByteArray? = find(src, leica)?.let { src.read(it.offset, it.length) }

    /**
     * TIFF 系の RAW（DNG・NEF・CR2・ARW など）の先頭の IFD（IFD0）にある向き（Orientation）を、回す角度（0・90・180・270）で返す。
     * androidx の ExifInterface は、DNG で IFD0 を縮小画像として扱い、ここの向きを読まないことがある
     * （Leica M (Typ 262) の DNG。端末の MediaStore も向きを持たない。2026-11-10）。TIFF でない・向きがないなら null。
     * 反転を含む向きは回す角度だけ（[ExifOrientation]）
     */
    fun orientation(src: Source): Int? = runCatching {
        val (order, ifd0) = Tiff.header(src, TIFF_MAGICS) ?: return null
        val e = Tiff.readIfd(src, order, ifd0)?.get(0x0112)?.takeIf { it.type == Tiff.TYPE_SHORT } ?: return null
        ExifOrientation.degrees(e.num(order).toInt())
    }.getOrNull()

    private fun raf(src: Source, head: ByteArray): Preview? {
        if (head.size < 92) return null
        val b = ByteBuffer.wrap(head).order(ByteOrder.BIG_ENDIAN)
        val offset = b.getInt(84).toLong() and 0xFFFFFFFFL
        val length = b.getInt(88).toLong() and 0xFFFFFFFFL
        return candidate(src, offset, length)
    }

    private fun tiff(src: Source, leica: Boolean): Preview? {
        // 42：TIFF、0x55：RW2、0x4F52 / 0x5352：ORF（ORF はメーカーノートにあるので、ここでは IFD だけ見る）
        val (order, ifd0) = Tiff.header(src, TIFF_MAGICS) ?: return null
        val found = ArrayList<Preview>()
        val queue = ArrayDeque<Long>().apply { add(ifd0) }
        val visited = HashSet<Long>()
        while (queue.isNotEmpty() && visited.size < MAX_IFDS) {
            val at = queue.removeFirst()
            if (at <= 0 || at >= src.size || !visited.add(at)) continue
            val ifd = Tiff.readIfd(src, order, at) ?: continue
            readIfd(src, order, ifd, found, queue, leica)
        }
        return found.maxByOrNull { it.length }
    }

    private fun readIfd(
        src: Source,
        order: ByteOrder,
        ifd: Tiff.Ifd,
        found: MutableList<Preview>,
        queue: ArrayDeque<Long>,
        leica: Boolean,
    ) {
        if (ifd.entries.isEmpty()) return
        val entries = ifd.entries.associateBy { it.tag }

        fun values(tag: Int): List<Long> {
            val e = entries[tag] ?: return emptyList()
            val unit = when (e.type) { 3 -> 2; 4, 13 -> 4; else -> return emptyList() }
            if (e.count <= 0 || e.count > 4096) return emptyList()
            val bytes = if (e.count * unit <= 4) e.raw else {
                val off = ByteBuffer.wrap(e.raw).order(order).getInt().toLong() and 0xFFFFFFFFL
                src.read(off, (e.count * unit).toInt())
            }
            val b = ByteBuffer.wrap(bytes).order(order)
            return (0 until minOf(e.count.toInt(), bytes.size / unit)).map {
                if (unit == 2) (b.getShort(it * 2).toLong() and 0xFFFF) else (b.getInt(it * 4).toLong() and 0xFFFFFFFFL)
            }
        }

        // JPEGInterchangeFormat / Length（IFD1 のサムネイル、ARW・NEF・PEF のプレビュー）
        val jOff = values(0x0201).firstOrNull()
        val jLen = values(0x0202).firstOrNull()
        if (jOff != null && jLen != null) candidate(src, jOff, jLen)?.let(found::add)

        // 1 本のストリップに入った JPEG（DNG・CR2 のプレビュー）。CFA や LinearRaw の本体は除く
        val compression = values(0x0103).firstOrNull()
        val photometric = values(0x0106).firstOrNull()
        val strips = values(0x0111)
        val stripCounts = values(0x0117)
        if ((compression == 6L || compression == 7L) && photometric != 32803L && photometric != 34892L &&
            strips.size == 1 && stripCounts.size == 1
        ) {
            candidate(src, strips[0], stripCounts[0])?.let(found::add)
        }

        // RW2 の埋め込み JPEG（型は UNDEFINED、count がバイト数）
        entries[0x002E]?.let { e ->
            if (e.type == 7 && e.count > 4) {
                val off = ByteBuffer.wrap(e.raw).order(order).getInt().toLong() and 0xFFFFFFFFL
                candidate(src, off, e.count)?.let(found::add)
            }
        }

        // Exif IFD の中のメーカーノート
        // 壊れたメーカーノートで、見つけていた候補まで捨てないように（E-10）
        values(0x8769).firstOrNull()?.let { runCatching { makerNotePreview(src, order, it, leica) }.getOrNull() }?.let(found::add)

        values(0x014A).forEach(queue::add) // SubIFDs
        if (ifd.next != 0L) queue.add(ifd.next)
    }

    /**
     * Exif IFD のメーカーノート（0x927C）の中のプレビュー JPEG。頭の印でメーカーを見分ける（名前は exiftool のもの）。
     * - Leica6 "LEICA\0\u0002\u00FF"：IFD の 0x0300（UNDEFINED、count がバイト数）。位置はファイルの先頭から。バイト順はファイルと同じ
     * - Nikon3 "Nikon\0\u0002"：10 バイト目から TIFF の頭（バイト順と IFD の位置）。0x11 の IFD の 0x0201・0x0202。位置はその TIFF の頭から
     * - Olympus "OLYMPUS\0" とバイト順：12 バイト目から IFD。0x2020 の IFD の 0x0101・0x0102。位置はメーカーノートの先頭から
     * - Olympus（古い形）"OLYMP\0"：8 バイト目から IFD。バイト順と位置の数え方はファイル（ORF）と同じ
     */
    private fun makerNotePreview(src: Source, order: ByteOrder, exifIfd: Long, leica: Boolean): Preview? {
        val mn = tagValue(src, order, exifIfd, 0x927C) ?: return null
        if (mn.type != 7 || mn.count < 12) return null
        val at = mn.num(order)
        val head = src.read(at, 12)
        if (head.size < 12) return null
        return when {
            head.startsWith(LEICA6) -> {
                if (!leica) return null
                val e = tagValue(src, order, at + 8, 0x0300)?.takeIf { it.type == 7 } ?: return null
                candidate(src, e.num(order), e.count)
            }
            head.startsWith(NIKON3) -> {
                val base = at + 10
                val o = Tiff.byteOrder(head[10], head[11]) ?: return null
                val ifd = base + (Tiff.u32At(src, o, base + 4) ?: return null)
                val preview = base + (tagValue(src, o, ifd, 0x0011)?.num(o) ?: return null)
                jpegAt(src, o, preview, 0x0201, 0x0202, base)
            }
            head.startsWith(OLYMPUS) -> {
                val o = Tiff.byteOrder(head[8], head[9]) ?: return null
                val settings = at + (tagValue(src, o, at + 12, 0x2020)?.num(o) ?: return null)
                jpegAt(src, o, settings, 0x0101, 0x0102, at)
            }
            head.startsWith(OLYMP_OLD) -> {
                val settings = tagValue(src, order, at + 8, 0x2020)?.num(order) ?: return null
                jpegAt(src, order, settings, 0x0101, 0x0102, 0)
            }
            else -> null
        }
    }

    /** IFD の offsetTag・lengthTag が指す JPEG。位置は base から数える */
    private fun jpegAt(src: Source, order: ByteOrder, ifd: Long, offsetTag: Int, lengthTag: Int, base: Long): Preview? {
        val off = tagValue(src, order, ifd, offsetTag)?.num(order) ?: return null
        val len = tagValue(src, order, ifd, lengthTag)?.num(order) ?: return null
        return candidate(src, base + off, len)
    }

    /** IFD の中から 1 つのタグを探す */
    private fun tagValue(src: Source, order: ByteOrder, ifd: Long, tag: Int): Tiff.Entry? =
        if (ifd <= 0) null else Tiff.readIfd(src, order, ifd)?.get(tag)

    private val LEICA6 = byteArrayOf(0x4C, 0x45, 0x49, 0x43, 0x41, 0x00, 0x02, 0xFF.toByte())
    private val NIKON3 = "Nikon\u0000\u0002".toByteArray()
    private val OLYMPUS = "OLYMPUS\u0000".toByteArray()
    private val OLYMP_OLD = "OLYMP\u0000".toByteArray()

    /** 範囲が正しく、表示できる JPEG（ベースラインかプログレッシブ）なら候補にする */
    private fun candidate(src: Source, offset: Long, length: Long): Preview? {
        if (offset <= 0 || length < 100 || length > MAX_PREVIEW || offset + length > src.size) return null
        return Preview(offset, length.toInt()).takeIf { isDisplayableJpeg(src, offset) }
    }

    /** JPEG の先頭からマーカーをたどり、SOF0〜2 なら表示できる（SOF3 はロスレスで Android では描けない） */
    internal fun isDisplayableJpeg(src: Source, offset: Long): Boolean {
        val head = src.read(offset, 2)
        if (head.size < 2 || head[0] != 0xFF.toByte() || head[1] != 0xD8.toByte()) return false
        var pos = offset + 2
        repeat(64) {
            val m = src.read(pos, 4)
            if (m.size < 4 || m[0] != 0xFF.toByte()) return false
            val marker = m[1].toInt() and 0xFF
            when (marker) {
                0xC0, 0xC1, 0xC2 -> return true
                in 0xC3..0xCF -> if (marker != 0xC4 && marker != 0xC8 && marker != 0xCC) return false
                0xD9, 0xDA -> return false
            }
            val len = ((m[2].toInt() and 0xFF) shl 8) or (m[3].toInt() and 0xFF)
            if (len < 2) return false
            pos += 2 + len
        }
        return false
    }

    private fun ByteArray.startsWith(prefix: ByteArray): Boolean =
        size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }
}
